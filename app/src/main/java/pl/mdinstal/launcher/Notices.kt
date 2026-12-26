package pl.mdinstal.launcher

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.UserHandle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Liczba powiadomień każdej aplikacji na ekran blokady. Usługa celowo nie zapamiętuje tytułów ani treści,
 * tylko nazwę pakietu i liczbę.
 */
class Notices : NotificationListenerService() {
    data class Notice(val pack: String, val user: UserHandle, val count: Int)

    override fun onListenerConnected() = publish()

    override fun onListenerDisconnected() = set(emptyList())

    override fun onNotificationPosted(sbn: StatusBarNotification?) = publish()

    override fun onNotificationRemoved(sbn: StatusBarNotification?) = publish()

    override fun onNotificationRankingUpdate(rankingMap: RankingMap?) = publish()

    private fun publish() {
        val active = runCatching { activeNotifications }.getOrNull() ?: return
        val ranks = runCatching { currentRanking }.getOrNull()
        // Najnowsze aplikacje na początku
        val shown = active.filter { visible(it, ranks) }.sortedByDescending { it.postTime }
        set(shown.groupBy { it.packageName to it.user }.map { (key, list) -> Notice(key.first, key.second, list.size) })
    }

    private fun visible(sbn: StatusBarNotification, ranks: RankingMap?): Boolean {
        val note = sbn.notification
        // Stałe powiadomienia, muzyka i nagłówki grup nie są nową wiadomością
        if (!sbn.isClearable || sbn.packageName == packageName) return false
        if (note.flags and Notification.FLAG_GROUP_SUMMARY != 0 || note.category == Notification.CATEGORY_TRANSPORT) return false
        if (note.visibility == Notification.VISIBILITY_SECRET) return false
        val rank = Ranking()
        if (ranks?.getRanking(sbn.key, rank) != true) return true
        // Ukrycie na blokadzie wybrane w ustawieniach telefonu obowiązuje też tutaj
        return rank.importance > NotificationManager.IMPORTANCE_MIN && !rank.isSuspended &&
            rank.lockscreenVisibilityOverride != Notification.VISIBILITY_SECRET
    }

    companion object {
        var list: List<Notice> = emptyList()
            private set

        /** Ustawia widoczny ekran blokady; wywoływane na wątku głównym. */
        var onChange: (() -> Unit)? = null

        private fun set(next: List<Notice>) {
            if (next == list) return
            list = next
            onChange?.invoke()
        }

        private fun component(context: Context) = ComponentName(context, Notices::class.java)

        fun allowed(context: Context): Boolean =
            context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(component(context))

        fun openPermission(context: Context) {
            val all = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            val own = if (Build.VERSION.SDK_INT < 30) all else Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(context).flattenToString())
            runCatching { context.startActivity(own) }.onFailure { runCatching { context.startActivity(all) } }
        }
    }
}
