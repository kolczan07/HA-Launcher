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

    override fun onListenerConnected() {
        instance = this
        publish()
    }

    override fun onListenerDisconnected() = lost()

    override fun onDestroy() {
        lost()
        super.onDestroy()
    }

    /** Bez połączenia z systemem nie wiadomo, co jest odczytane, więc lepiej nie pokazywać nic niż stare ikony. */
    private fun lost() {
        // Nowsza, działająca usługa ma pierwszeństwo przed zamykaną starą
        if (instance != null && instance !== this) return
        instance = null
        set(emptyList())
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) = publish()

    override fun onNotificationRemoved(sbn: StatusBarNotification?) = publish()

    override fun onNotificationRankingUpdate(rankingMap: RankingMap?) = publish()

    private fun publish() {
        val active = runCatching { activeNotifications }
            .onFailure { AppLog.add("Powiadomienia: ${it.javaClass.simpleName}") }.getOrNull()
        if (active == null) {
            // System zerwał połączenie bez uprzedzenia; HyperOS robi tak przy oszczędzaniu baterii
            lost()
            rebind(this)
            return
        }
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

        private var instance: Notices? = null

        /** Pyta system o bieżący stan; o części zmian przy zgaszonym ekranie telefon potrafi nie powiadomić. */
        fun refresh(context: Context) {
            val service = instance
            if (service != null) service.publish() else rebind(context)
        }

        private fun rebind(context: Context) {
            if (!allowed(context)) return
            runCatching { requestRebind(component(context)) }
                .onFailure { AppLog.add("Powiadomienia: ${it.javaClass.simpleName}") }
        }

        /** Do dziennika: co system uważa za aktywne. Bez tytułów, treści i nazw rozmów. */
        fun report(context: Context): String {
            if (!allowed(context)) return "Powiadomienia: brak dostępu"
            val service = instance ?: return "Powiadomienia: usługa niepołączona"
            val active = runCatching { service.activeNotifications }.getOrNull() ?: return "Powiadomienia: brak odpowiedzi"
            val ranks = runCatching { service.currentRanking }.getOrNull()
            val now = System.currentTimeMillis()
            return active.filter { service.visible(it, ranks) }.joinToString("\n", "Powiadomienia na blokadzie:\n") {
                val rank = Ranking()
                val known = ranks?.getRanking(it.key, rank) == true
                "${it.packageName}, ważność ${if (known) rank.importance else "?"}, " +
                    "rodzaj ${it.notification.category ?: "brak"}, sprzed ${(now - it.postTime) / 60_000} min"
            }
        }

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
