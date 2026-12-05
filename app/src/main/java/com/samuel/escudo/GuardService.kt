package com.samuel.escudo

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout

/**
 * Servicio de accesibilidad de Escudo:
 * 1) cierra apps para adultos, 2) cierra las redes sociales en el horario elegido,
 * 3) revisa la dirección web de los navegadores y 4) durante el compromiso, cierra las pantallas
 * de Ajustes que servirían para quitar Escudo.
 * No guarda ni envía nada de lo que hay en la pantalla.
 */
class GuardService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var lastAction = 0L
    private var lastScan = 0L
    private var lastTick = 0L
    private var committed = false
    private var overlay: View? = null
    private val labelCache = HashMap<String, Boolean>()

    // Ajustes, el instalador de apps (pregunta "¿Desinstalar?") y el mantenimiento de Samsung.
    // No se incluyen la pantalla de inicio ni la barra de notificaciones para no molestar al usar el celular.
    private val settingsPackages = setOf(
        "com.android.settings", "com.samsung.android.settings",
        "com.google.android.packageinstaller", "com.android.packageinstaller",
        "com.samsung.android.packageinstaller",
        "com.samsung.android.lool", "com.samsung.android.sm.devicesecurity"
    )

    // Si en una pantalla de Ajustes aparece "Escudo" junto con alguna de estas palabras, se cierra.
    private val dangerWords = listOf(
        "desinstalar", "uninstall", "forzar", "force stop", "borrar datos", "clear data", "clear storage",
        "eliminar datos", "desactivar", "deactivate", "olvidar", "forget", "desconectar", "disconnect",
        "acceso directo", "shortcut", "accesibilidad", "accessibility", "vpn", "administrador", "admin"
    )

    // Pantallas de Ajustes que permitirían saltarse el filtro (se cierran durante el compromiso).
    private val dangerScreens = listOf(
        "dns privado", "private dns", "depuración inalámbrica", "wireless debugging",
        "depuración usb", "usb debugging", "restablecer datos de fábrica", "factory data reset",
        "restablecer valores de fábrica"
    )

    override fun onServiceConnected() {
        super.onServiceConnected()
        Prefs.setFlag(this, "guard_on", true)
        committed = Commit.isActive(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        val pkg = e.packageName?.toString() ?: return
        if (pkg == packageName) return
        val now = SystemClock.uptimeMillis()
        if (now - lastAction < 1500) return          // acaba de bloquear algo: esperar un momento

        if (now - lastTick > 20_000) {               // actualiza el contador del compromiso
            lastTick = now
            committed = Commit.isActive(this)
            if (committed && !PrivateDns.ok(this)) {
                Notify.alert(this, "El filtro de internet está apagado", "Abre Escudo y vuelve a poner el DNS privado.")
            }
        }

        // 1) Redes sociales en horario bloqueado
        if (pkg in Lists.SOCIAL_PACKAGES && Schedule.blockedNow(this)) {
            block("Redes sociales bloqueadas hasta las ${Schedule.hm(Schedule.endMin(this))}", home = true)
            return
        }

        // 2) Apps para adultos (por nombre de la app o del paquete)
        if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && isAdultApp(pkg)) {
            block("App bloqueada por Escudo", home = true)
            return
        }

        // Revisar el contenido de la pantalla, como máximo 3 veces por segundo
        if (now - lastScan < 300) return
        lastScan = now
        val root = rootInActiveWindow ?: return

        // 3) Dirección web en los navegadores
        Lists.URL_BAR_IDS[pkg]?.let { id ->
            val url = try {
                root.findAccessibilityNodeInfosByViewId(id).firstOrNull()?.text?.toString()
            } catch (ex: Exception) {
                null
            }
            if (url != null && Lists.hasAdultWord(url)) {
                block("Página bloqueada por Escudo", home = false)
                return
            }
            if (url != null && Schedule.blockedNow(this) && Lists.isSocialUrl(url)) {
                block("Redes sociales bloqueadas hasta las ${Schedule.hm(Schedule.endMin(this))}", home = false)
                return
            }
            if (committed) {
                val text = screenText(root)
                if (text.contains("dns seguro") || text.contains("secure dns")) {
                    block("No se puede cambiar el DNS seguro durante tu compromiso", home = false)
                    return
                }
            }
        }

        // 4) Protección de Ajustes durante el compromiso
        if (committed && (pkg in settingsPackages || pkg.contains("settings"))) {
            val text = screenText(root)
            val appName = getString(R.string.app_name).lowercase()
            val aboutEscudo = text.contains(appName) && dangerWords.any { text.contains(it) }
            val dangerScreen = dangerScreens.any { text.contains(it) }
            if (aboutEscudo || dangerScreen) {
                block("Escudo sigue activo: faltan ${Commit.format(Commit.remaining(this))}", home = true)
            }
        }
    }

    private fun isAdultApp(pkg: String): Boolean = labelCache.getOrPut(pkg) {
        val label = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (ex: Exception) {
            ""
        }
        Lists.hasAdultWord(pkg) || Lists.hasAdultWord(label)
    }

    /** Junta el texto visible de la pantalla (en minúsculas), con un límite para no gastar batería. */
    private fun screenText(root: AccessibilityNodeInfo): String {
        val sb = StringBuilder()
        var count = 0
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || count > 400 || depth > 30) return
            count++
            n.text?.let { sb.append(it).append(' ') }
            n.contentDescription?.let { sb.append(it).append(' ') }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(root, 0)
        return sb.toString().lowercase()
    }

    private fun block(message: String, home: Boolean) {
        lastAction = SystemClock.uptimeMillis()
        performGlobalAction(if (home) GLOBAL_ACTION_HOME else GLOBAL_ACTION_BACK)
        showOverlay(message)
    }

    /** Aviso a pantalla completa por 2,5 segundos. */
    private fun showOverlay(message: String) {
        handler.post {
            removeOverlay()
            val wm = getSystemService(WindowManager::class.java)
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundColor(0xF0050505.toInt())
                setPadding(dp(32), dp(32), dp(32), dp(32))
                addView(label("🛡️", 64f).apply { gravity = Gravity.CENTER })
                addView(label("Escudo", 28f, Colors.ACCENT, true).apply { gravity = Gravity.CENTER }, lp(top = dp(8)))
                addView(label(message, 18f, Colors.WHITE).apply { gravity = Gravity.CENTER }, lp(top = dp(12)))
                setOnClickListener { removeOverlay() }
            }
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            try {
                wm.addView(box, params)
                overlay = box
                handler.postDelayed({ removeOverlay() }, 2500)
            } catch (ex: Exception) {
            }
        }
    }

    private fun removeOverlay() {
        val v = overlay ?: return
        overlay = null
        try {
            getSystemService(WindowManager::class.java).removeView(v)
        } catch (ex: Exception) {
        }
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        Prefs.setFlag(this, "guard_on", false)
        if (Commit.isActive(this)) {
            Notify.alert(this, "Se apagó la protección de Escudo", "Vuelve a activar Escudo en Accesibilidad.")
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        removeOverlay()
        super.onDestroy()
    }
}
