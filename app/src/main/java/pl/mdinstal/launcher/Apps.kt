package pl.mdinstal.launcher

import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.provider.MediaStore
import android.provider.Telephony
import android.util.DisplayMetrics
import android.telecom.TelecomManager
import android.view.View
import java.text.Collator
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

class AppItem(
    val key: String,
    val label: String,
    val icon: Drawable,
    val component: ComponentName,
    val user: UserHandle,
)

/** Zainstalowane aplikacje, także z profilu służbowego. Lista odświeża się sama. */
class Apps(private val context: Context, private val prefs: Prefs) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val users = context.getSystemService(UserManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    /** Odinstalowana aplikacja: pakiet i numer profilu. */
    var onRemoved: (String, Long) -> Unit = { _, _ -> }

    var all: List<AppItem> = emptyList()
        private set
    private var byKey: Map<String, AppItem> = emptyMap()

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) {
            onRemoved(packageName, users.getSerialNumberForUser(user))
            reload()
        }
        override fun onPackageAdded(packageName: String, user: UserHandle) = reload()
        override fun onPackageChanged(packageName: String, user: UserHandle) = reload()
        override fun onPackagesAvailable(names: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
        override fun onPackagesUnavailable(names: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
    }

    fun start() {
        launcherApps.registerCallback(callback, main)
        reload()
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    /** Po aktualizacji aplikacja może mieć inną aktywność startową; wtedy szukamy po pakiecie. */
    operator fun get(key: String): AppItem? = byKey[key] ?: all.firstOrNull {
        it.key.substringBefore('/') == key.substringBefore('/') &&
            it.key.substringAfterLast('#') == key.substringAfterLast('#')
    }

    fun search(query: String): List<AppItem> {
        if (query.isBlank()) return all
        return all.mapNotNull { app -> Search.rank(app.label, query)?.let { it to app } }
            .sortedBy { it.first }
            .map { it.second }
    }

    fun reload() {
        worker.execute {
            val list = runCatching { load() }
                .onFailure { AppLog.add("Aplikacje: ${it.message}") }
                .getOrNull() ?: return@execute
            main.post {
                all = list
                byKey = list.associateBy { it.key }
                listeners.forEach { it() }
            }
        }
    }

    private fun load(): List<AppItem> {
        val collator = Collator.getInstance(Locale("pl"))
        val pack = prefs.iconPack.takeIf { it.isNotEmpty() }?.let { IconPack.load(context, it) }
        val shape = IconShape.of(prefs)
        val tonal = prefs.pixel && prefs.tonalIcons
        val size = Ui.dp(context, 60)
        return launcherApps.profiles.flatMap { user ->
            val serial = users.getSerialNumberForUser(user)
            // Zablokowany profil może odmówić listy; reszta ma działać dalej
            runCatching { launcherApps.getActivityList(null, user) }.getOrDefault(emptyList()).map { info ->
                AppItem(
                    key = "${info.componentName.flattenToString()}#$serial",
                    label = info.label.toString(),
                    icon = pack?.icon(info.componentName)?.let { context.packageManager.getUserBadgedIcon(it, user) }
                        ?: context.packageManager.getUserBadgedIcon(
                            (if (tonal) shape.tonal(context.resources, icon(info, shape), size)
                            else shape.apply(context.resources, icon(info, shape), size)), user
                        ),
                    component = info.componentName,
                    user = user,
                )
            }
        }.filter { it.component.packageName != context.packageName }
            .sortedWith { a, b -> collator.compare(a.label, b.label) }
    }

    /**
     * Ikona wprost z plików aplikacji. System oddaje na Xiaomi ikonę z motywu telefonu, więc każda zmiana
     * motywu zmieniałaby też wygląd launchera; bierzemy ją tylko przy kształcie „Jak w telefonie”.
     */
    private fun icon(info: LauncherActivityInfo, shape: IconShape): Drawable {
        val own = if (shape == IconShape.SYSTEM) null else runCatching {
            val manager = context.packageManager
            val id = manager.getActivityInfo(info.componentName, 0).iconResource
            manager.getResourcesForApplication(info.applicationInfo)
                .getDrawableForDensity(id, DisplayMetrics.DENSITY_XXXHIGH, null)
        }.getOrNull()
        return own ?: info.getIcon(0) ?: info.getBadgedIcon(0)
    }

    /** Okno aplikacji wyrasta z ikony [from]; przy uruchomieniu gestem animację dobiera system. */
    fun open(app: AppItem, from: View? = null) {
        val icon = from?.findViewById<View>(R.id.app_icon) ?: from
        val options = icon?.takeIf { it.isAttachedToWindow && it.width > 0 }?.let {
            ActivityOptions.makeClipRevealAnimation(it, 0, 0, it.width, it.height).toBundle()
        }
        val bounds = icon?.let { view ->
            val at = IntArray(2).also(view::getLocationOnScreen)
            Rect(at[0], at[1], at[0] + view.width, at[1] + view.height)
        }
        launcherApps.startMainActivity(app.component, app.user, bounds, options)
    }

    fun info(app: AppItem) = launcherApps.startAppDetailsActivity(app.component, app.user, null, null)

    fun uninstall(from: Context, app: AppItem) {
        from.startActivity(
            Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.component.packageName}"))
                .putExtra(Intent.EXTRA_USER, app.user)
        )
    }

    /** Dok na start: telefon, SMS, przeglądarka i aparat, o ile telefon je wskazuje. */
    fun defaultDock(): List<String> {
        val manager = context.packageManager
        fun handler(intent: Intent) = intent.resolveActivity(manager)?.packageName
        val packages = listOf(
            context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage,
            Telephony.Sms.getDefaultSmsPackage(context),
            handler(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))),
            handler(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)),
        )
        return packages.filterNotNull().mapNotNull { name ->
            all.firstOrNull { it.component.packageName == name && it.user == Process.myUserHandle() }?.key
        }.distinct()
    }
}
