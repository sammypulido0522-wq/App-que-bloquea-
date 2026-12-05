package com.samuel.escudo

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Pantalla principal de Escudo: estado, permisos, horario de redes y compromiso. */
class MainActivity : Activity() {

    private class Check(
        val ok: Boolean,
        val title: String,
        val detail: String,
        val fixLabel: String,
        val extraLabel: String? = null,
        val extra: (() -> Unit)? = null,
        val fix: () -> Unit
    )

    companion object {
        private const val REQ_VPN = 10
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var statusText: TextView
    private lateinit var countdown: TextView
    private lateinit var countdownLabel: TextView
    private lateinit var checksBox: LinearLayout
    private lateinit var scheduleBox: LinearLayout
    private lateinit var commitBox: LinearLayout

    private val ticker = object : Runnable {
        override fun run() {
            updateHeader()
            handler.postDelayed(this, 1_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FilterVpnService.ensureChannels(this)
        buildUi()
        if (Build.VERSION.SDK_INT >= 33 && !Prefs.flag(this, "notif_asked") &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            Prefs.setFlag(this, "notif_asked", true)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        if (!Prefs.flag(this, "consent_ok")) showConsent()
    }

    override fun onResume() {
        super.onResume()
        refresh()
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refresh()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VPN && resultCode == RESULT_OK) {
            FilterVpnService.start(this)
            handler.postDelayed({ refresh() }, 800)
        }
    }

    // ---------- Interfaz ----------

    private fun buildUi() {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Colors.BG)
            addView(col)
            padForSystemBars(dp(16))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = gradient()
            elevation = dp(4).toFloat()
            setPadding(dp(20), dp(20), dp(20), dp(22))
        }
        header.addView(label("🛡️ Escudo", 26f, Colors.WHITE, true).apply { gravity = Gravity.CENTER })
        header.addView(label("Bloqueo de contenido para adultos", 14f, Colors.MUTED).apply { gravity = Gravity.CENTER }, lp(top = dp(2)))
        statusText = label("", 16f, Colors.ACCENT, true).apply { gravity = Gravity.CENTER }
        header.addView(statusText, lp(top = dp(16)))
        countdown = digital("", 46f)
        header.addView(countdown, lp(top = dp(10)))
        countdownLabel = label("", 13f, Colors.MUTED).apply { gravity = Gravity.CENTER }
        header.addView(countdownLabel, lp(top = dp(4)))
        col.addView(header, lp(top = dp(4)))

        col.addView(section("Compromiso"), lp(top = dp(24)))
        commitBox = card()
        col.addView(commitBox, lp(top = dp(10)))

        col.addView(section("Configuración"), lp(top = dp(24)))
        checksBox = card()
        col.addView(checksBox, lp(top = dp(10)))

        col.addView(section("Redes sociales por horario"), lp(top = dp(24)))
        scheduleBox = card()
        col.addView(scheduleBox, lp(top = dp(10)))

        val honest = card()
        honest.addView(label("Lo que debes saber", 16f, Colors.WHITE, true))
        honest.addView(
            label(
                "• Escudo hace muy difícil quitar el bloqueo antes de tiempo, pero no imposible: el modo seguro de Android " +
                    "y el restablecimiento de fábrica siempre funcionan. Es para frenar impulsos, no una cárcel.\n" +
                    "• Si algo falla (por ejemplo, te quedas sin internet), el modo seguro desactiva Escudo: mantén presionado " +
                    "«Apagar» en el menú de apagado.\n" +
                    "• Funciona mejor con alguien de confianza que te apoye.\n" +
                    "• Privacidad: todo se revisa dentro de tu celular. Escudo no guarda ni envía tu historial a ningún lado.\n" +
                    "• Úsala solo en tu propio celular, o en el de un menor con permiso y supervisión de sus padres.",
                13f, Colors.MUTED
            ),
            lp(top = dp(6))
        )
        col.addView(honest, lp(top = dp(24)))

        setContentView(scroll)
    }

    private fun refresh() {
        Commit.tick(this)
        updateHeader()
        buildCommit()
        buildChecks()
        buildSchedule()
    }

    private fun updateHeader() {
        val committed = Commit.isActive(this)
        val filter = FilterVpnService.running || Prefs.flag(this, "vpn_running")
        statusText.text = when {
            filter && guardEnabled() -> "PROTEGIDO"
            filter -> "FILTRO ACTIVO · FALTA ACCESIBILIDAD"
            else -> "SIN PROTECCIÓN"
        }
        statusText.setTextColor(if (filter) Colors.OK else Colors.ACCENT)
        if (committed) {
            val rem = Commit.remaining(this)
            val totalMin = rem / 60_000L
            countdown.text = String.format("%02d:%02d:%02d", totalMin / (24 * 60), (totalMin % (24 * 60)) / 60, totalMin % 60)
            val exit = Commit.exitRemaining(this)
            countdownLabel.text = if (exit >= 0) "días : horas : min · salida en ${Commit.format(exit)}"
            else "días : horas : min para terminar tu compromiso"
            countdown.visibility = View.VISIBLE
        } else {
            countdown.visibility = View.GONE
            countdownLabel.text = "Sin compromiso activo"
        }
    }

    // ---------- Compromiso ----------

    private fun buildCommit() {
        commitBox.removeAllViews()
        if (Commit.isActive(this)) {
            commitBox.addView(label("Compromiso activo 💪", 16f, Colors.OK, true))
            commitBox.addView(
                label("Faltan ${Commit.format(Commit.remaining(this))}. Mientras tanto no se puede apagar el filtro ni quitar Escudo.", 14f, Colors.MUTED),
                lp(top = dp(4))
            )
            val exit = Commit.exitRemaining(this)
            if (exit >= 0) {
                commitBox.addView(label("Pediste salir. Se libera en ${Commit.format(exit)}.", 14f, Colors.WARN, true), lp(top = dp(10)))
                commitBox.addView(pill("Cancelar salida (sigo firme)") { Commit.cancelExit(this); refresh() }, lp(top = dp(8)))
            } else {
                commitBox.addView(
                    pill("Quiero salir (espera de ${Commit.format(Commit.exitWait(this))})", filled = false) { confirmExit() },
                    lp(top = dp(12))
                )
            }
            if (Commit.hasFriendCode(this)) {
                commitBox.addView(pill("Tengo el código de mi amigo", filled = false, color = Colors.MUTED) { askFriendCode() }, lp(top = dp(8)))
            }
            return
        }

        commitBox.addView(label("Comprométete a no quitar el bloqueo durante un tiempo.", 14f, Colors.MUTED))
        val group = RadioGroup(this)
        val options = listOf(
            "Prueba: 1 hora" to Commit.HOUR,
            "7 días" to 7 * Commit.DAY,
            "30 días (1 mes)" to 30 * Commit.DAY
        )
        val buttons = options.mapIndexed { i, (text, _) ->
            RadioButton(this).apply {
                id = View.generateViewId()
                this.text = text
                setTextColor(Colors.WHITE)
                isChecked = i == 0
            }
        }
        buttons.forEach { group.addView(it) }
        commitBox.addView(group, lp(top = dp(8)))

        val code = EditText(this).apply {
            hint = "Código de un amigo de confianza (opcional)"
            setTextColor(Colors.WHITE)
            setHintTextColor(Colors.MUTED)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        commitBox.addView(code, lp(top = dp(8)))
        commitBox.addView(
            label("Si pones un código, dáselo a esa persona y no lo guardes tú. Con él se puede terminar el compromiso antes.", 12f, Colors.MUTED)
        )
        val consent = CheckBox(this).apply {
            text = "Este es mi propio celular y yo decido este compromiso."
            setTextColor(Colors.WHITE)
        }
        commitBox.addView(consent, lp(top = dp(10)))
        commitBox.addView(pill("Empezar compromiso") {
            val idx = buttons.indexOfFirst { it.isChecked }.coerceAtLeast(0)
            startCommit(options[idx].second, options[idx].first, code.text.toString(), consent.isChecked)
        }, lp(top = dp(10)))
    }

    private fun startCommit(duration: Long, name: String, code: String, consent: Boolean) {
        if (!consent) {
            toast("Marca la casilla para confirmar que es tu propio celular.")
            return
        }
        val missing = mutableListOf<String>()
        if (!(FilterVpnService.running || Prefs.flag(this, "vpn_running"))) missing += "el filtro de internet"
        if (!guardEnabled()) missing += "la accesibilidad"
        if (!adminActive()) missing += "el administrador"
        if (missing.isNotEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Falta configurar")
                .setMessage("Antes de empezar activa: ${missing.joinToString(", ")}. Sin eso, el compromiso sería fácil de saltar.")
                .setPositiveButton("Entendido", null)
                .show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("¿Empezar compromiso de $name?")
            .setMessage(
                "Durante ese tiempo no podrás apagar el filtro, quitar los permisos ni desinstalar Escudo. " +
                    "Si de verdad necesitas salir, habrá una espera de ${Commit.format(waitFor(duration))}."
            )
            .setPositiveButton("Sí, empezar") { _, _ ->
                Commit.start(this, duration, code)
                refresh()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun waitFor(duration: Long): Long = when {
        duration <= Commit.HOUR -> 5 * 60_000L
        duration <= 7 * Commit.DAY -> Commit.DAY
        else -> 2 * Commit.DAY
    }

    private fun confirmExit() {
        AlertDialog.Builder(this)
            .setTitle("¿Seguro que quieres salir?")
            .setMessage(
                "Las ganas fuertes suelen pasar en unos minutos. Si sigues queriendo salir, el compromiso terminará " +
                    "en ${Commit.format(Commit.exitWait(this))}. Puedes cancelarlo cuando quieras."
            )
            .setPositiveButton("Sí, empezar la espera") { _, _ -> Commit.requestExit(this); refresh() }
            .setNegativeButton("No, sigo firme", null)
            .show()
    }

    private fun askFriendCode() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = "Código"
        }
        AlertDialog.Builder(this)
            .setTitle("Código de tu amigo")
            .setView(input)
            .setPositiveButton("Usar") { _, _ ->
                if (Commit.tryFriendCode(this, input.text.toString())) toast("Compromiso terminado.") else toast("Código incorrecto.")
                refresh()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---------- Permisos ----------

    private fun guardEnabled(): Boolean {
        val s = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = ComponentName(this, GuardService::class.java)
        return s.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    private fun adminActive(): Boolean =
        getSystemService(DevicePolicyManager::class.java).isAdminActive(ComponentName(this, AdminReceiver::class.java))

    /** true si el "DNS privado" del sistema apunta a un DNS que no es familiar (eso se salta el filtro). */
    private fun privateDnsBad(): Boolean {
        val mode = Settings.Global.getString(contentResolver, "private_dns_mode") ?: return false
        if (mode != "hostname") return false
        val host = (Settings.Global.getString(contentResolver, "private_dns_specifier") ?: "").lowercase()
        return !(host.contains("family") || host.contains("cleanbrowsing") || host.contains("adguard"))
    }

    private fun buildChecks() {
        checksBox.removeAllViews()
        val list = mutableListOf<Check>()
        val nm = getSystemService(NotificationManager::class.java)
        val filter = FilterVpnService.running || Prefs.flag(this, "vpn_running")

        list += Check(nm.areNotificationsEnabled(), "Notificaciones", "Para avisarte si el filtro se apaga.", "Permitir") {
            open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
        list += Check(filter, "Filtro de internet", "Bloquea páginas para adultos en todos los navegadores y fuerza la búsqueda segura.", "Activar") {
            val intent = VpnService.prepare(this)
            if (intent != null) startActivityForResult(intent, REQ_VPN) else {
                FilterVpnService.start(this)
                handler.postDelayed({ refresh() }, 800)
            }
        }
        val alwaysOn = Prefs.flag(this, "always_on") && Prefs.flag(this, "lockdown")
        list += Check(
            filter && alwaysOn, "VPN siempre activa + bloquear sin VPN",
            "Para que el filtro se encienda solo y no se pueda usar internet sin él.", "Cómo hacerlo"
        ) { showVpnHelp() }
        list += Check(guardEnabled(), "Accesibilidad", "Para bloquear apps, el horario de redes y proteger los ajustes.", "Cómo hacerlo") {
            showAccessibilityHelp()
        }
        list += Check(adminActive(), "Administrador del dispositivo", "Agrega un paso extra para que no se desinstale por impulso.", "Activar") {
            val i = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName(this, AdminReceiver::class.java))
                .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, getString(R.string.admin_description))
            open(i)
        }
        list += Check(!privateDnsBad(), "DNS privado apagado", "El DNS privado del sistema se salta el filtro. Ponlo en «Desactivado» o «Automático».", "Cómo hacerlo") {
            AlertDialog.Builder(this)
                .setTitle("DNS privado")
                .setMessage("Ve a Ajustes > Conexiones > Más ajustes de conexión > DNS privado y elige «Desactivado» o «Automático».")
                .setPositiveButton("Abrir Ajustes") { _, _ -> open(Intent(Settings.ACTION_WIRELESS_SETTINGS), Intent(Settings.ACTION_SETTINGS)) }
                .setNegativeButton("Cerrar", null)
                .show()
        }
        val pm = getSystemService(PowerManager::class.java)
        list += Check(pm.isIgnoringBatteryOptimizations(packageName), "Batería sin restricciones", "Para que el ahorro de batería no apague el filtro.", "Permitir") {
            open(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")),
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            )
        }
        list += Check(
            ok = Prefs.flag(this, "chrome_ok"),
            title = "Navegador sin «DNS seguro»",
            detail = "En Chrome: ⋮ > Configuración > Privacidad y seguridad > Usar DNS seguro > apágalo. En Samsung Internet revisa lo mismo en Privacidad.",
            fixLabel = "Ya lo hice",
            fix = { Prefs.setFlag(this, "chrome_ok", true); refresh() }
        )

        val pending = list.count { !it.ok }
        checksBox.addView(
            label(
                if (pending == 0) "✅ Todo listo" else "⚠️ Falta configurar $pending cosa(s)",
                16f, if (pending == 0) Colors.OK else Colors.WARN, true
            )
        )
        for (c in list) {
            val r = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            r.addView(label((if (c.ok) "✅ " else "⚠️ ") + c.title, 15f, Colors.WHITE, true))
            if (!c.ok) {
                r.addView(label(c.detail, 13f, Colors.MUTED))
                r.addView(pill(c.fixLabel) { c.fix() }, lp(w = LinearLayout.LayoutParams.WRAP_CONTENT, top = dp(6)))
            }
            checksBox.addView(r, lp(top = dp(12)))
        }
    }

    private fun showVpnHelp() {
        AlertDialog.Builder(this)
            .setTitle("VPN siempre activa")
            .setMessage(
                "1. Primero activa el «Filtro de internet» con el botón de arriba.\n" +
                    "2. Ve a Ajustes > Conexiones > Más ajustes de conexión > VPN.\n" +
                    "3. Toca el engranaje ⚙️ al lado de «Escudo».\n" +
                    "4. Activa «VPN siempre activa» y «Bloquear conexiones sin VPN».\n\n" +
                    "Escudo no es una VPN de verdad: tu internet no pasa por ningún servidor nuestro. Solo revisa los nombres de las páginas."
            )
            .setPositiveButton("Abrir ajustes de VPN") { _, _ -> open(Intent(Settings.ACTION_VPN_SETTINGS), Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    private fun showAccessibilityHelp() {
        AlertDialog.Builder(this)
            .setTitle("Activar la accesibilidad")
            .setMessage(
                "Como Escudo no viene de la Play Store, Android pide un paso extra:\n\n" +
                    "1. Toca «Info de la app». Arriba a la derecha toca ⋮ y luego «Permitir ajustes restringidos».\n" +
                    "2. Vuelve aquí y toca «Abrir Accesibilidad».\n" +
                    "3. Busca «Apps instaladas» > Escudo y actívalo.\n\n" +
                    "Escudo usa este permiso solo para bloquear y proteger. No guarda ni envía lo que ves."
            )
            .setPositiveButton("Abrir Accesibilidad") { _, _ -> open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            .setNeutralButton("Info de la app") { _, _ ->
                open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    // ---------- Horario de redes sociales ----------

    private fun buildSchedule() {
        scheduleBox.removeAllViews()
        val committed = Commit.isActive(this)
        val on = Schedule.enabled(this)
        var start = Schedule.startMin(this)
        var end = Schedule.endMin(this)

        scheduleBox.addView(
            label("Cierra Instagram, TikTok, Facebook, X, Snapchat, Threads, Reddit y Pinterest en este horario.", 13f, Colors.MUTED)
        )
        val top = row()
        top.addView(
            label(if (on) "Activado: ${Schedule.hm(start)} a ${Schedule.hm(end)}" else "Desactivado", 15f, if (on) Colors.OK else Colors.MUTED, true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        val sw = colorSwitch().apply {
            isChecked = on
            isEnabled = !committed || !on      // durante el compromiso solo se puede activar, no apagar
            setOnCheckedChangeListener { _, checked ->
                Schedule.save(this@MainActivity, checked, start, end)
                refresh()
            }
        }
        top.addView(sw)
        scheduleBox.addView(top, lp(top = dp(8)))

        if (committed && on) {
            scheduleBox.addView(label("No se puede cambiar el horario durante el compromiso.", 12f, Colors.MUTED), lp(top = dp(6)))
            return
        }
        val times = row()
        times.addView(pill("Desde ${Schedule.hm(start)}", filled = false) {
            TimePickerDialog(this, { _, h, m ->
                start = h * 60 + m
                Schedule.save(this, Schedule.enabled(this), start, end)
                refresh()
            }, start / 60, start % 60, false).show()
        })
        times.addView(
            pill("Hasta ${Schedule.hm(end)}", filled = false) {
                TimePickerDialog(this, { _, h, m ->
                    end = h * 60 + m
                    Schedule.save(this, Schedule.enabled(this), start, end)
                    refresh()
                }, end / 60, end % 60, false).show()
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(8) }
        )
        scheduleBox.addView(times, lp(top = dp(10)))
    }

    // ---------- Varios ----------

    private fun showConsent() {
        AlertDialog.Builder(this)
            .setTitle("Antes de empezar")
            .setMessage(
                "Escudo es para que TÚ te protejas en TU propio celular, o para que unos padres protejan el celular de su hijo menor.\n\n" +
                    "No la instales en el celular de otra persona adulta sin que lo sepa: eso es vigilancia sin permiso y puede ser ilegal."
            )
            .setCancelable(false)
            .setPositiveButton("Entendido") { _, _ -> Prefs.setFlag(this, "consent_ok", true) }
            .show()
    }

    private fun open(intent: Intent, fallback: Intent? = null) {
        try {
            startActivity(intent)
            return
        } catch (e: Exception) {
        }
        try {
            startActivity(fallback ?: Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            toast("No se pudo abrir Ajustes.")
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}
