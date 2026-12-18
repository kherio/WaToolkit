package com.wmods.wppenhacer.toolkit

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.preference.PreferenceManager
import com.wmods.wppenhacer.R
import org.json.JSONObject

/**
 * Warns the user, from the module app, when WhatsApp reports (through PrefsProvider) that some
 * features did not load on the installed WhatsApp version. The notification is replaced when the
 * set of affected features changes and removed once everything loads again.
 */
object CompatNotifier {
    private const val CHANNEL = "compat_problems"
    private const val NOTIF_ID = 0x57544B11
    private const val PREF_LAST = "compat_notified_key"
    private const val MAX_NAMES = 6

    /** Short list of affected features: the first [MAX_NAMES] names plus how many more there are. */
    internal fun summarize(problems: List<String>): Pair<String, Int> =
        problems.take(MAX_NAMES).joinToString(", ") to (problems.size - MAX_NAMES).coerceAtLeast(0)

    internal fun key(whatsapp: String, module: String, problems: List<String>) =
        "$whatsapp|$module|${problems.sorted().joinToString(",")}"

    fun onReport(context: Context, json: JSONObject) {
        try {
            val summary = DiagnosticsReport.format(json)
            val nm = context.getSystemService(NotificationManager::class.java)
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            if (summary.problems.isEmpty()) {
                if (prefs.getString(PREF_LAST, null) != null) {
                    nm.cancel(NOTIF_ID)
                    prefs.edit().remove(PREF_LAST).apply()
                }
                return
            }
            val key = key(summary.whatsapp, json.optString("module"), summary.problems)
            if (prefs.getString(PREF_LAST, null) == key) return
            prefs.edit().putString(PREF_LAST, key).apply()
            if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL, context.getString(R.string.compat_channel), NotificationManager.IMPORTANCE_DEFAULT)
                )
            }
            val (names, more) = summarize(summary.problems)
            val text = context.getString(R.string.compat_notif_text, names) +
                    if (more > 0) " " + context.getString(R.string.compat_notif_more, more) else ""
            val open = PendingIntent.getActivity(
                context, 0,
                context.packageManager.getLaunchIntentForPackage(context.packageName),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            nm.notify(
                NOTIF_ID,
                NotificationCompat.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_round_error_outline_24)
                    .setContentTitle(context.getString(R.string.compat_notif_title, summary.whatsapp))
                    .setContentText(text)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                    .setContentIntent(open)
                    .setOnlyAlertOnce(true)
                    .setAutoCancel(true)
                    .build()
            )
        } catch (_: Throwable) {
            // Best effort: never break the diagnostics channel.
        }
    }
}
