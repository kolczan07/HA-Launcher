package pl.mdinstal.launcher

/** Ostatnia znana pogoda; tapeta i blokada pokazują ją także bez połączenia z domem. */
class Sky(private val prefs: Prefs) {
    var condition = ""
        private set
    private var time = 0L

    init {
        val parts = prefs.sky.split('|')
        condition = parts[0]
        time = parts.getOrNull(1)?.toLongOrNull() ?: 0L
        // Wczorajszy deszcz nic nie mówi o dzisiejszym niebie
        if (System.currentTimeMillis() - time > FORGET) condition = ""
    }

    val old: Boolean get() = System.currentTimeMillis() - time > 30 * 60_000L

    fun update(entity: Entity?) {
        if (entity == null || !entity.available) return
        val now = System.currentTimeMillis()
        if (entity.state == condition && now - time < 5 * 60_000L) return
        condition = entity.state
        time = now
        prefs.sky = "$condition|$time"
    }

    private companion object {
        const val FORGET = 6 * 3_600_000L
    }
}
