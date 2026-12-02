@file:Suppress("UNCHECKED_CAST")

package com.wmods.wppenhacer.xposed.features.general

import android.annotation.SuppressLint
import android.content.SharedPreferences
import com.highcapable.kavaref.KavaRef.Companion.resolve
import com.wmods.wppenhacer.xposed.core.Feature
import com.wmods.wppenhacer.xposed.core.devkit.Unobfuscator
import com.wmods.wppenhacer.xposed.utils.ReflectionUtils
import java.util.Spliterator
import kotlin.math.abs
import java.lang.reflect.Array as ReflectArray

class PinnedLimit(
    loader: ClassLoader,
    preferences: SharedPreferences
) : Feature(loader, preferences) {

    @SuppressLint("DiscouragedApi")
    override fun doHook() {
        if (!xprefs.getBoolean(PINNED_LIMIT_PREF_KEY, false)) return

        val pinnedHashSetMethod = Unobfuscator.loadPinnedHashSetMethod(classLoader)
        logDebug("[Pinned Limit] hashSet", pinnedHashSetMethod)
        val pinnedInChatMethod = Unobfuscator.loadPinnedInChatMethod(classLoader)
        logDebug("[Pinned Limit] inChat", pinnedInChatMethod)
        pinnedInChatMethod.hook {
            replaceAny {
                logOnce("inChat")
                PINNED_LIMIT_ENABLED
            }
        }

        val setPinnedLimitMethod = Unobfuscator.loadSetPinnedLimitMethod(classLoader)
        logDebug("[Pinned Limit] setPinnedLimit", setPinnedLimitMethod)
        setPinnedLimitMethod.hook {
            before {
                logOnce("setPinnedLimit")
                if (ReflectionUtils.isCalledFromStrings(SYNC_RESPONSE_HANDLER_CLASS_NAME)) {
                    result = null
                }
            }
        }

        LinkedHashSet::class.java.resolve().firstConstructor {
            parameters(Int::class)
        }.hook {
            before {
                val initialCapacity = args[0] as Int
                if (initialCapacity < 0) {
                    args[0] = abs(initialCapacity)
                }
            }
        }

        ArrayList::class.java.resolve().firstConstructor {
            parameters(Int::class)
        }.hook {
            before {
                val initialCapacity = args[0] as Int
                if (initialCapacity < 0) {
                    args[0] = abs(initialCapacity)
                }
            }
        }
        pinnedHashSetMethod.hook {
            after {
                logOnce("hashSet")
                val map = result as Map<Any?, Any?>
                val thisObject = instanceOrNull ?: args[0]!!
                val pinnedMap = if (map is PinnedLinkedHashMap<*>) {
                    map as PinnedLinkedHashMap<Any?>
                } else {
                    PinnedLinkedHashMap<Any?>().apply {
                        putAll(map)
                        result = this
                    }
                }

                pinnedMap.limit = getPinnedLimit()

                val keySet = map.keys
                val setFields =
                    ReflectionUtils.getFieldsByType(thisObject.javaClass, Set::class.java)

                for (setField in setFields) {
                    val set = setField.get(thisObject)

                    if (set == keySet) {
                        val newKeySet = pinnedMap.keys as PinnedLinkedHashMap.PinnedKeySet<Any?>
                        newKeySet.setDisableInterator(false)
                        setField.set(thisObject, newKeySet)
                    }
                }
            }
        }

        // WhatsApp 2.26.39+: WhatsApp Plus notice when pinning more than 3 chats. The check is overridden
        // so the chat is pinned anyway. If it is not found, the rest of the feature stays active.
        try {
            val upsellCheckMethod = Unobfuscator.loadPinnedUpsellCheckMethod(classLoader)
            logDebug("[Pinned Limit] upsellCheck", upsellCheckMethod)
            upsellCheckMethod.hook {
                replaceAny {
                    logOnce("upsellCheck")
                    false
                }
            }
        } catch (t: Throwable) {
            logDebug(t)
        }

        // WhatsApp 2.26.39+: the maximum is a constant (3, or 20 with Plus) inside the routine that pins
        // the chats. While it runs, the "has Plus?" check answers yes, so
        // the maximum of 20 applies instead of 3.
        try {
            val pinHelper = Unobfuscator.loadPinHelperMethod(classLoader)
            logDebug("[Pinned Limit] pinHelper", pinHelper)
            val premiumChecks = Unobfuscator.loadPremiumCheckMethods(classLoader)
            premiumChecks.forEach { logDebug("[Pinned Limit] premiumCheck", it) }
            val inPinHelper = ThreadLocal<Boolean>()
            pinHelper.hook {
                before { inPinHelper.set(true) }
                after { inPinHelper.set(false) }
            }
            premiumChecks.forEach { check ->
                check.hook {
                    before {
                        if (inPinHelper.get() == true) {
                            logOnce("premiumCheck")
                            result = true
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            logDebug(t)
        }

        // WhatsApp 2.26.46+: the maximum comes from a small method returning 20 with Plus, or 3.
        try {
            val pinMax = Unobfuscator.loadPinMaxMethod(classLoader)
            logDebug("[Pinned Limit] pinMax", pinMax)
            pinMax.hook {
                replaceAny {
                    logOnce("pinMax")
                    PINNED_LIMIT_ENABLED
                }
            }
        } catch (t: Throwable) {
            logDebug(t)
        }

        val pinnedFilterMethod = Unobfuscator.loadPinnedFilterMethod(classLoader)
        logDebug("[Pinned Limit] filter", pinnedFilterMethod)
        pinnedFilterMethod.hook {
            after {
                logOnce("filter")
                if (args[0] !is PinnedLinkedHashMap.PinnedKeySet<*>) {
                    return@after
                }

                val set = result as Set<*>
                val pinnedMap = PinnedLinkedHashMap<Any?>().apply {
                    limit = getPinnedLimit()

                    for (item in set) {
                        put(item, item)
                    }
                }

                val newKeySet = pinnedMap.keys as PinnedLinkedHashMap.PinnedKeySet<Any?>
                newKeySet.setDisableInterator(false)
                result = pinnedMap.keys
            }
        }
    }

    override fun getPluginName(): String = "Pinned Limit"

    private val firedHooks = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** Logs once that a hook has fired (helps diagnose new WhatsApp versions). */
    private fun logOnce(name: String) {
        if (firedHooks.add(name)) logDebug("[Pinned Limit] hook fired: $name")
    }

    private fun getPinnedLimit(): Int {
        return if (xprefs.getBoolean(PINNED_LIMIT_PREF_KEY, false)) {
            PINNED_LIMIT_ENABLED
        } else {
            PINNED_LIMIT_DEFAULT
        }
    }

    private class PinnedLinkedHashMap<T> : LinkedHashMap<T, T>() {

        var limit: Int = PINNED_LIMIT_DEFAULT

        override val keys: MutableSet<T>
            get() = PinnedKeySet(this, super.keys)

        override val size: Int
            get() {
                val currentSize = super.size
                return if (currentSize >= limit) currentSize else -limit
            }

        class PinnedKeySet<T>(
            private val pinnedMap: PinnedLinkedHashMap<T>,
            private val set: MutableSet<T>
        ) : AbstractMutableSet<T>() {

            override val size: Int
                get() = pinnedMap.size

            override fun isEmpty(): Boolean = set.isEmpty()

            override fun contains(element: T): Boolean = set.contains(element)

            override fun containsAll(elements: Collection<T>): Boolean {
                return set.containsAll(elements)
            }

            override fun iterator(): MutableIterator<T> {
                if (disableInterator && pinnedMap.size < pinnedMap.limit) {
                    return EmptyMutableIterator()
                }

                return set.iterator()
            }

            override fun add(element: T): Boolean {
                val hadKey = pinnedMap.containsKey(element)
                pinnedMap[element] = element
                return !hadKey
            }

            override fun addAll(elements: Collection<T>): Boolean {
                var changed = false

                for (item in elements) {
                    changed = add(item) || changed
                }

                return changed
            }

            override fun remove(element: T): Boolean {
                val hadKey = pinnedMap.containsKey(element)

                if (hadKey) {
                    pinnedMap.remove(element)
                }

                return hadKey
            }

            override fun removeAll(elements: Collection<T>): Boolean {
                return set.removeAll(elements.toSet())
            }

            override fun retainAll(elements: Collection<T>): Boolean {
                return set.retainAll(elements.toSet())
            }

            override fun clear() {
                set.clear()
            }

            override fun spliterator(): Spliterator<T> {
                return set.spliterator()
            }

            override fun toArray(): Array<Any?> {
                val result = arrayOfNulls<Any?>(set.size)
                var index = 0

                for (item in set) {
                    result[index++] = item
                }

                return result
            }

            override fun <E> toArray(array: Array<E>): Array<E> {
                @Suppress("UNCHECKED_CAST")
                val result = if (array.size >= set.size) {
                    array
                } else {
                    ReflectArray.newInstance(array.javaClass.componentType!!, set.size) as Array<E>
                }

                var index = 0
                for (item in set) {
                    @Suppress("UNCHECKED_CAST")
                    result[index++] = item as E
                }

                if (result.size > set.size) {
                    @Suppress("UNCHECKED_CAST")
                    result[set.size] = null as E
                }

                return result
            }

            fun setDisableInterator(disabled: Boolean) {
                disableInterator = disabled
            }

            private class EmptyMutableIterator<T> : MutableIterator<T> {

                override fun hasNext(): Boolean = false

                override fun next(): T {
                    throw NoSuchElementException()
                }

                override fun remove() = Unit
            }

            companion object {
                private var disableInterator = true
            }
        }
    }

    private companion object {
        private const val PINNED_LIMIT_PREF_KEY = "pinnedlimit"
        private const val PINNED_LIMIT_ENABLED = 60
        private const val PINNED_LIMIT_DEFAULT = 3
        private const val SYNC_RESPONSE_HANDLER_CLASS_NAME = "SyncResponseHandler"
    }
}
