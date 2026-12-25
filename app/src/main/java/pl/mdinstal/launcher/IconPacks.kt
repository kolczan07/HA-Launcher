package pl.mdinstal.launcher

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.graphics.drawable.Drawable
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/** Paczki ikon w formacie ADW i Nova, czyli większość tych ze Sklepu Play. */
class IconPack private constructor(private val name: String, private val resources: Resources, private val icons: Map<String, String>) {
    @SuppressLint("DiscouragedApi")
    fun icon(component: ComponentName): Drawable? {
        val drawable = icons[component.flattenToString()] ?: return null
        val id = resources.getIdentifier(drawable, "drawable", name)
        return if (id == 0) null else runCatching { resources.getDrawable(id, null) }.getOrNull()
    }

    companion object {
        /** Zainstalowane paczki: pakiet i nazwa. */
        fun installed(context: Context): List<Pair<String, String>> {
            val manager = context.packageManager
            return listOf("org.adw.launcher.THEMES", "com.novalauncher.THEME")
                .flatMap { manager.queryIntentActivities(Intent(it), 0) + manager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(it), 0) }
                .map { it.activityInfo.packageName to it.activityInfo.applicationInfo.loadLabel(manager).toString() }
                .distinctBy { it.first }
                .sortedBy { it.second.lowercase() }
        }

        @SuppressLint("DiscouragedApi")
        fun load(context: Context, name: String): IconPack? = runCatching {
            val resources = context.packageManager.getResourcesForApplication(name)
            val id = resources.getIdentifier("appfilter", "xml", name)
            val icons = if (id != 0) {
                resources.getXml(id).use { parse(it) }
            } else {
                resources.assets.open("appfilter.xml").use { input ->
                    val parser = XmlPullParserFactory.newInstance().newPullParser()
                    parser.setInput(input, null)
                    parse(parser)
                }
            }
            IconPack(name, resources, icons)
        }.onFailure { AppLog.add("Paczka ikon: $it") }.getOrNull()

        private fun parse(parser: XmlPullParser): Map<String, String> {
            val icons = HashMap<String, String>()
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType != XmlPullParser.START_TAG || parser.name != "item") continue
                val key = parser.getAttributeValue(null, "component")?.let(::component) ?: continue
                val drawable = parser.getAttributeValue(null, "drawable") ?: continue
                icons.putIfAbsent(key, drawable)
            }
            return icons
        }

        /** „ComponentInfo{pakiet/.Klasa}” na „pakiet/pakiet.Klasa”. */
        fun component(text: String): String? {
            val inner = text.substringAfter('{', "").substringBefore('}')
            val name = inner.substringBefore('/', "")
            val type = inner.substringAfter('/', "")
            if (name.isEmpty() || type.isEmpty()) return null
            return "$name/${if (type.startsWith('.')) name + type else type}"
        }
    }
}
