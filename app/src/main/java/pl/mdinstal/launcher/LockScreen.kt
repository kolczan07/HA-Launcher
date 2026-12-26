package pl.mdinstal.launcher

import android.app.AppOpsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.Uri
import android.os.Process
import android.provider.Settings

/** Pokazuje [LockActivity] po zgaszeniu ekranu. Launcher może to zrobić z tła, bo jest ekranem głównym. */
object LockScreen {
    // Numery zgód dodanych przez Xiaomi
    private const val OP_LOCKED = 10020
    private const val OP_BACKGROUND = 10021

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val app = context.applicationContext as App
            if (!app.prefs.ownLock) return
            // Podczas rozmowy ekran gaśnie od zbliżenia do ucha
            if (context.getSystemService(AudioManager::class.java).mode != AudioManager.MODE_NORMAL) return
            runCatching { context.startActivity(LockActivity.intent(context)) }
                .onFailure { AppLog.add("Blokada: $it") }
        }
    }

    fun register(app: App) {
        app.registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_OFF))
    }

    /** Na HyperOS dwie osobne zgody; null: nie da się sprawdzić. */
    fun allowed(context: Context): Boolean? {
        if (!Navigation.isXiaomi) return true
        return runCatching {
            val manager = context.getSystemService(AppOpsManager::class.java)
            val check = AppOpsManager::class.java.getMethod(
                "checkOpNoThrow", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, String::class.java,
            )
            listOf(OP_LOCKED, OP_BACKGROUND).all {
                check.invoke(manager, it, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
            }
        }.getOrNull()
    }

    fun openPermissions(context: Context) {
        val xiaomi = Intent("miui.intent.action.APP_PERM_EDITOR").putExtra("extra_pkgname", context.packageName)
        runCatching { context.startActivity(xiaomi) }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                )
            }
        }
    }
}
