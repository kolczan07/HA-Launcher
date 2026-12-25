package pl.mdinstal.launcher

import java.util.Locale

/** Miejsce na przyszłe tłumaczenia; na razie interfejs jest tylko po polsku. */
object Lang {
    fun tr(polish: String, vararg args: Any?): String =
        if (args.isEmpty()) polish else polish.format(Locale.ROOT, *args)
}
