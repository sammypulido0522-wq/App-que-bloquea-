package com.samuel.escudo

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.app.admin.DevicePolicyManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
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
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Pantalla principal de Escudo: anillo del reto, estadísticas, reto con contraseña, permisos y horario. */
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

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var chip: TextView
    private lateinit var ring: RingView
    private lateinit var bigDays: TextView
    private lateinit var daysLabel: TextView
    private lateinit var smallTime: TextView
    private lateinit var countdownLabel: TextView
    private lateinit var statsBox: LinearLayout
    private lateinit var checksBox: LinearLayout
    private lateinit var scheduleBox: LinearLayout
    private lateinit var commitBox: LinearLayout
    private lateinit var historyBox: LinearLayout
    private lateinit var historyTitle: TextView
    private var lastState = ""
    private var choiceIdx = 2   // 15 días por defecto

    private val options = listOf(
        Triple("1 h", "prueba", Commit.HOUR),
        Triple("7", "días", 7 * Commit.DAY),
        Triple("15", "días", 15 * Commit.DAY),
        Triple("31", "días", 31 * Commit.DAY),
        Triple("90", "días", 90 * Commit.DAY)
    )

    private val ticker = object : Runnable {
        override fun run() {
            updateHeader(animate = false)
            val st = stateKey()
            if (st != lastState) refresh()          // el reto terminó o cambió: redibujar todo
            handler.postDelayed(this, 1_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Notify.ensureChannels(this)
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

    private fun stateKey(): String = "${Commit.isActive(this)}|${Commit.isLocked(this)}|${Commit.exitRemaining(this) >= 0}"

    // ---------- Interfaz ----------

    private fun buildUi() {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Colors.BG)
            isVerticalScrollBarEnabled = false
            addView(col)
            padForSystemBars(dp(16))
        }

        // Encabezado
        val top = row()
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(label("Escudo", 26f, Colors.TEXT, true).apply { letterSpacing = -0.01f })
        brand.addView(label("Tu reto, tu fuerza", 13f, Colors.MUTED))
        top.addView(brand, weighted())
        chip = statusChip("", Colors.OK)
        top.addView(chip)
        col.addView(top, lp(top = dp(6)))

        // Tarjeta principal con el anillo
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = gradient()
            setPadding(dp(20), dp(24), dp(20), dp(22))
        }
        val ringBox = FrameLayout(this)
        ring = RingView(this)
        ringBox.addView(ring, FrameLayout.LayoutParams(dp(236), dp(236)))
        val center = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        bigDays = bigNumber("0", 64f, Colors.TEXT)
        daysLabel = label("", 13f, Colors.ACCENT, true).apply { gravity = Gravity.CENTER; letterSpacing = 0.2f }
        smallTime = label("", 15f, Colors.MUTED).apply { gravity = Gravity.CENTER }
        center.addView(bigDays)
        center.addView(daysLabel, lp(top = dp(2)))
        center.addView(smallTime, lp(top = dp(6)))
        ringBox.addView(center, FrameLayout.LayoutParams(dp(236), dp(236)))
        hero.addView(ringBox, LinearLayout.LayoutParams(dp(236), dp(236)))
        countdownLabel = label("", 14f, Colors.MUTED).apply { gravity = Gravity.CENTER }
        hero.addView(countdownLabel, lp(top = dp(14)))
        col.addView(hero, lp(top = dp(18)))
        hero.fadeUp(0)

        statsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(statsBox, lp(top = dp(14)))

        col.addView(section("Tu reto"), lp(top = dp(26)))
        commitBox = card()
        col.addView(commitBox, lp(top = dp(10)))

        historyTitle = section("Historial")
        col.addView(historyTitle, lp(top = dp(26)))
        historyBox = card()
        col.addView(historyBox, lp(top = dp(10)))

        col.addView(section("Configuración"), lp(top = dp(26)))
        checksBox = card()
        col.addView(checksBox, lp(top = dp(10)))

        col.addView(section("Redes sociales por horario"), lp(top = dp(26)))
        scheduleBox = card()
        col.addView(scheduleBox, lp(top = dp(10)))

        val honest = card()
        honest.addView(label("Lo que debes saber", 16f, Colors.TEXT, true))
        honest.addView(
            label(
                "• Escudo hace muy difícil quitar el bloqueo antes de tiempo, pero no imposible: el modo seguro de Android " +
                    "y el restablecimiento de fábrica siempre funcionan. Es para frenar impulsos, no una cárcel.\n" +
                    "• Al empezar un reto, Escudo crea una contraseña secreta que nadie ve. Solo te la muestra cuando ganas el reto.\n" +
                    "• Escudo NO usa VPN: tu internet funciona normal. El filtro es el «DNS privado» de Android.\n" +
                    "• Facebook e Instagram funcionan normal: solo se bloquea el contenido para adultos.\n" +
                    "• Si algún wifi no te deja navegar con el DNS privado, usa los datos móviles.\n" +
                    "• Privacidad: todo se revisa dentro de tu celular. Escudo no guarda ni envía tu historial a ningún lado.\n" +
                    "• Úsala solo en tu propio celular, o en el de un menor con permiso y supervisión de sus padres.",
                13f, Colors.MUTED
            ),
            lp(top = dp(8))
        )
        col.addView(honest, lp(top = dp(26)))
        col.addView(label("Escudo · hecho con disciplina", 12f, 0xFF5C6270.toInt()).apply { gravity = Gravity.CENTER }, lp(top = dp(22)))

        setContentView(scroll)
    }

    private fun refresh() {
        Commit.tick(this)
        lastState = stateKey()
        updateHeader(animate = true)
        buildStats()
        buildCommit()
        buildHistory()
        buildChecks()
        buildSchedule()
    }

    private fun updateHeader(animate: Boolean) {
        val committed = Commit.isActive(this)
        val locked = Commit.isLocked(this)
        val filter = PrivateDns.ok(this)
        val (txt, color) = when {
            filter && guardEnabled() -> "PROTEGIDO" to Colors.OK
            filter -> "FALTA ACCESIBILIDAD" to Colors.WARN
            else -> "SIN PROTECCIÓN" to Colors.DANGER
        }
        if (chip.text.toString() != "●  $txt") {
            chip.text = "●  $txt"
            chip.setTextColor(color)
            chip.background = rounded((color and 0x00FFFFFF) or 0x1F000000, 999, (color and 0x00FFFFFF) or 0x66000000)
        }
        when {
            committed -> {
                val rem = Commit.remaining(this)
                val total = Commit.total(this).coerceAtLeast(1L)
                val totalMin = rem / 60_000L
                val d = totalMin / (24 * 60)
                val h = (totalMin % (24 * 60)) / 60
                val m = totalMin % 60
                val sec = (rem / 1000L) % 60
                bigDays.text = d.toString()
                daysLabel.text = if (d == 1L) "DÍA" else "DÍAS"
                smallTime.text = String.format(Locale.US, "%02d h  %02d min  %02d s", h, m, sec)
                val p = 1f - rem.toFloat() / total.toFloat()
                if (animate) ring.animateTo(p) else if (!ring.busy) { ring.progress = p; ring.sync(p) }
                ring.dim = false
                val exit = Commit.exitRemaining(this)
                countdownLabel.text = if (exit >= 0) "Pediste salir · se libera en ${Commit.format(exit)}"
                else "${(p * 100).toInt()}% del reto de ${Commit.format(total)} · faltan"
                countdownLabel.setTextColor(if (exit >= 0) Colors.WARN else Colors.MUTED)
            }
            locked -> {
                bigDays.text = "🏆"
                daysLabel.text = "RETO GANADO"
                smallTime.text = "Escudo sigue con candado"
                if (animate) ring.animateTo(1f) else if (!ring.busy) { ring.progress = 1f; ring.sync(1f) }
                countdownLabel.text = "Tu contraseña ya está desbloqueada abajo"
                countdownLabel.setTextColor(Colors.ACCENT_LIGHT)
            }
            else -> {
                bigDays.text = "—"
                daysLabel.text = "SIN RETO"
                smallTime.text = "Elige uno abajo"
                if (animate) ring.animateTo(0f) else if (!ring.busy) { ring.progress = 0f; ring.sync(0f) }
                countdownLabel.text = "Empieza un reto de 7, 15, 31 o 90 días"
                countdownLabel.setTextColor(Colors.MUTED)
            }
        }
    }

    // ---------- Estadísticas ----------

    private fun buildStats() {
        statsBox.removeAllViews()
        val r = row()
        val active = Commit.isActive(this)
        r.addView(statTile(Stats.won(this).toString(), "Retos ganados", Colors.OK), weighted())
        r.addView(statTile(Stats.lost(this).toString(), "Veces que perdí", Colors.DANGER), weighted(dp(10)))
        r.addView(
            statTile(
                (if (active) Stats.blockedNow(this) else Stats.blockedTotal(this)).toString(),
                if (active) "Bloqueos en\neste reto" else "Bloqueos\nen total", Colors.ACCENT_LIGHT
            ), weighted(dp(10))
        )
        statsBox.addView(r)
        val best = Stats.best(this)
        val line = buildList {
            if (Stats.streak(this@MainActivity) > 0) add("🔥 Racha: ${Stats.streak(this@MainActivity)} seguidos")
            if (best > 0) add("Récord: ${Commit.format(best)}")
            if (active) add("Total bloqueos: ${Stats.blockedTotal(this@MainActivity)}")
        }.joinToString("   ·   ")
        if (line.isNotEmpty()) statsBox.addView(label(line, 12.5f, Colors.MUTED).apply { gravity = Gravity.CENTER }, lp(top = dp(10)))
        statsBox.fadeUp(80)
    }

    private fun buildHistory() {
        historyBox.removeAllViews()
        val h = Stats.history(this)
        historyTitle.visibility = if (h.isEmpty()) View.GONE else View.VISIBLE
        historyBox.visibility = if (h.isEmpty()) View.GONE else View.VISIBLE
        val fmt = SimpleDateFormat("d MMM", Locale("es", "CO"))
        h.take(6).forEachIndexed { i, e ->
            val r = row()
            r.addView(label(if (e.won) "✓" else "✕", 14f, if (e.won) Colors.OK else Colors.DANGER, true).apply {
                gravity = Gravity.CENTER
                background = rounded(if (e.won) 0x1F3DDC97 else 0x1FFF5C6C, 99)
            }, LinearLayout.LayoutParams(dp(28), dp(28)))
            val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
            t.addView(label("Reto de ${Commit.format(e.durationMs)} · ${if (e.won) "ganado" else "perdido"}", 14.5f, Colors.TEXT, true))
            t.addView(label("${fmt.format(Date(e.whenMs))} · ${e.blocked} ${if (e.blocked == 1) "intento bloqueado" else "intentos bloqueados"}", 12.5f, Colors.MUTED))
            r.addView(t, weighted())
            historyBox.addView(r, lp(top = if (i == 0) 0 else dp(12)))
        }
    }

    // ---------- Reto ----------

    private fun buildCommit() {
        commitBox.removeAllViews()
        if (Commit.isActive(this)) {
            commitBox.addView(label("Reto en curso 💪", 18f, Colors.TEXT, true))
            commitBox.addView(
                label("Faltan ${Commit.format(Commit.remaining(this))}. Mientras tanto no se puede apagar el filtro ni quitar Escudo.", 14f, Colors.MUTED),
                lp(top = dp(4))
            )
            val pw = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(Colors.CARD2, 16, 0x44D9B46C)
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }
            pw.addView(label("🔒 CONTRASEÑA SECRETA", 11.5f, Colors.ACCENT, true).apply { letterSpacing = 0.15f })
            pw.addView(label("••••-••••", 24f, Colors.TEXT, true).apply { typeface = Typeface.MONOSPACE; letterSpacing = 0.1f }, lp(top = dp(4)))
            pw.addView(label("Nadie la conoce. Escudo te la muestra solo cuando ganes el reto.", 12.5f, Colors.MUTED), lp(top = dp(2)))
            commitBox.addView(pw, lp(top = dp(14)))
            val n = Stats.blockedNow(this)
            commitBox.addView(
                label(
                    if (n == 0) "Todavía no ha habido intentos bloqueados en este reto. ¡Sigue así!"
                    else "Escudo te ha frenado $n ${if (n == 1) "vez" else "veces"} en este reto. Cada una cuenta como una victoria.",
                    13f, Colors.MUTED
                ), lp(top = dp(12))
            )
            val exit = Commit.exitRemaining(this)
            if (exit >= 0) {
                commitBox.addView(label("Pediste salir. Si no cancelas, en ${Commit.format(exit)} el reto contará como perdido.", 14f, Colors.WARN, true), lp(top = dp(12)))
                commitBox.addView(pill("Cancelar salida (sigo firme)") { Commit.cancelExit(this); refresh() }, lp(top = dp(8)))
            } else {
                commitBox.addView(
                    pill("Quiero salir (espera de ${Commit.format(Commit.exitWait(this))})", filled = false, color = Colors.MUTED) { confirmExit() },
                    lp(top = dp(14))
                )
            }
            if (Commit.hasFriendCode(this)) {
                commitBox.addView(pill("Tengo el código de mi amigo", filled = false, color = Colors.MUTED) { askFriendCode() }, lp(top = dp(8)))
            }
            commitBox.fadeUp(120)
            return
        }

        val pw = Commit.revealedPassword(this)
        if (pw != null) {
            commitBox.addView(label("🏆 ¡Ganaste el reto!", 20f, Colors.ACCENT_LIGHT, true))
            commitBox.addView(label("Lo lograste. Esta es tu contraseña secreta, la que Escudo guardó durante todo el reto:", 14f, Colors.MUTED), lp(top = dp(6)))
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = rounded(0x1FD9B46C, 18, Colors.ACCENT)
                setPadding(dp(12), dp(16), dp(12), dp(16))
            }
            box.addView(label(pw, 34f, Colors.ACCENT_LIGHT, true).apply {
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); letterSpacing = 0.12f; gravity = Gravity.CENTER
            })
            commitBox.addView(box, lp(top = dp(12)))
            commitBox.addView(label("Escudo sigue protegiéndote. Para quitarlo, escribe la contraseña aquí. O empieza otro reto y sigue creciendo.", 13f, Colors.MUTED), lp(top = dp(12)))
            val input = EditText(this).apply {
                hint = "Escribe la contraseña"
                setTextColor(Colors.TEXT)
                setHintTextColor(Colors.MUTED)
                background = rounded(Colors.CARD2, 14, Colors.LINE)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            }
            commitBox.addView(input, lp(top = dp(10)))
            commitBox.addView(pill("Desbloquear Escudo", filled = false) {
                if (Commit.unlock(this, input.text.toString())) {
                    toast("Escudo desbloqueado. Ya puedes quitarlo o empezar otro reto.")
                    refresh()
                } else toast("Contraseña incorrecta.")
            }, lp(top = dp(10)))
            commitBox.addView(label("— o —", 12f, Colors.MUTED).apply { gravity = Gravity.CENTER }, lp(top = dp(14)))
            buildChooser(lp(top = dp(10)))
            commitBox.fadeUp(120)
            return
        }

        commitBox.addView(label("Elige tu reto", 18f, Colors.TEXT, true))
        commitBox.addView(label("Durante el reto no podrás quitar el filtro ni desinstalar Escudo. Al ganarlo, te revela la contraseña secreta.", 13.5f, Colors.MUTED), lp(top = dp(4)))
        buildChooser(lp(top = dp(14)))
        commitBox.fadeUp(120)
    }

    /** Las opciones de duración, el código del amigo y el botón para empezar. */
    private fun buildChooser(first: LinearLayout.LayoutParams) {
        val r1 = row()
        val r2 = row()
        options.forEachIndexed { i, (big, sub, _) ->
            val c = choice(big, sub, i == choiceIdx) { choiceIdx = i; buildCommit() }
            if (i < 3) r1.addView(c, weighted(if (i == 0) 0 else dp(8))) else r2.addView(c, weighted(if (i == 3) 0 else dp(8)))
        }
        commitBox.addView(r1, first)
        commitBox.addView(r2, lp(top = dp(8)))
        val (_, _, dur) = options[choiceIdx]
        commitBox.addView(
            label("Si de verdad necesitas salir antes, habrá una espera de ${Commit.format(Commit.waitFor(dur))} y el reto contará como perdido.", 12.5f, Colors.MUTED),
            lp(top = dp(10))
        )

        val code = EditText(this).apply {
            hint = "Código de un amigo de confianza (opcional)"
            setTextColor(Colors.TEXT)
            setHintTextColor(Colors.MUTED)
            background = rounded(Colors.CARD2, 14, Colors.LINE)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        commitBox.addView(code, lp(top = dp(12)))
        commitBox.addView(label("Si pones un código, dáselo a esa persona y no lo guardes tú.", 12f, Colors.MUTED), lp(top = dp(4)))
        val consent = CheckBox(this).apply {
            text = "Este es mi propio celular y yo decido este reto."
            setTextColor(Colors.TEXT)
            buttonTintList = android.content.res.ColorStateList.valueOf(Colors.ACCENT)
        }
        commitBox.addView(consent, lp(top = dp(10)))
        val name = if (choiceIdx == 0) "1 hora (prueba)" else "${options[choiceIdx].first} días"
        commitBox.addView(pill("Empezar reto de $name") {
            startCommit(dur, name, code.text.toString(), consent.isChecked)
        }, lp(top = dp(10)))
    }

    private fun startCommit(duration: Long, name: String, code: String, consent: Boolean) {
        if (!consent) {
            toast("Marca la casilla para confirmar que es tu propio celular.")
            return
        }
        val missing = mutableListOf<String>()
        if (!PrivateDns.ok(this)) missing += "el filtro de internet (DNS privado)"
        if (!guardEnabled()) missing += "la accesibilidad"
        if (!adminActive()) missing += "el administrador"
        if (missing.isNotEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Falta configurar")
                .setMessage("Antes de empezar activa: ${missing.joinToString(", ")}. Sin eso, el reto sería fácil de saltar.")
                .setPositiveButton("Entendido", null)
                .show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("¿Empezar el reto de $name?")
            .setMessage(
                "Escudo va a crear una contraseña secreta que nadie verá hasta que ganes. " +
                    "Durante el reto no podrás apagar el filtro, quitar los permisos ni desinstalar Escudo. " +
                    "Si de verdad necesitas salir, habrá una espera de ${Commit.format(Commit.waitFor(duration))} y contará como perdido."
            )
            .setPositiveButton("Sí, empezar") { _, _ ->
                Commit.start(this, duration, code)
                refresh()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun confirmExit() {
        AlertDialog.Builder(this)
            .setTitle("¿Seguro que quieres salir?")
            .setMessage(
                "Las ganas fuertes suelen pasar en unos minutos. Si sigues queriendo salir, el reto terminará " +
                    "en ${Commit.format(Commit.exitWait(this))} y contará como perdido. Puedes cancelarlo cuando quieras."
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
            .setMessage("Si lo usas, el reto termina ahora y cuenta como perdido.")
            .setView(input)
            .setPositiveButton("Usar") { _, _ ->
                if (Commit.tryFriendCode(this, input.text.toString())) toast("Reto terminado.") else toast("Código incorrecto.")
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

    private fun buildChecks() {
        checksBox.removeAllViews()
        val list = mutableListOf<Check>()
        val nm = getSystemService(NotificationManager::class.java)
        val filter = PrivateDns.ok(this)

        list += Check(nm.areNotificationsEnabled(), "Notificaciones", "Para avisarte si el filtro se apaga.", "Permitir") {
            open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
        list += Check(
            filter, "Filtro de internet (DNS privado)",
            "Bloquea páginas para adultos en Chrome, Facebook y todas las apps, sin VPN. YouTube y TikTok funcionan normal.",
            "Cómo hacerlo"
        ) { showDnsHelp() }
        list += Check(guardEnabled(), "Accesibilidad", "Para bloquear búsquedas para adultos (también en Facebook e Instagram), el horario de redes y proteger los ajustes.", "Cómo hacerlo") {
            showAccessibilityHelp()
        }
        list += Check(adminActive(), "Administrador del dispositivo", "Agrega un paso extra para que no se desinstale por impulso.", "Activar") {
            val i = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName(this, AdminReceiver::class.java))
                .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, getString(R.string.admin_description))
            open(i)
        }
        val pm = getSystemService(PowerManager::class.java)
        list += Check(pm.isIgnoringBatteryOptimizations(packageName), "Batería sin restricciones", "Para que el ahorro de batería no apague la protección.", "Permitir") {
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
        val done = list.size - pending
        val head = row()
        head.addView(label(if (pending == 0) "Todo listo" else "Falta configurar $pending", 17f, if (pending == 0) Colors.OK else Colors.WARN, true), weighted())
        head.addView(label("$done/${list.size}", 14f, Colors.MUTED, true))
        checksBox.addView(head)
        val bar = LinearLayout(this).apply { background = rounded(Colors.CHIP, 99) }
        val fill = View(this).apply { background = rounded(if (pending == 0) Colors.OK else Colors.ACCENT, 99) }
        bar.addView(fill, LinearLayout.LayoutParams(0, dp(6), done.toFloat()))
        bar.addView(View(this), LinearLayout.LayoutParams(0, dp(6), pending.toFloat()))
        checksBox.addView(bar, lp(top = dp(10)))
        for (c in list) {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(Colors.CARD2, 16, if (c.ok) Colors.LINE else 0x55F5B94A)
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }
            val t = row()
            t.addView(label(if (c.ok) "✓" else "!", 15f, if (c.ok) Colors.OK else Colors.WARN, true).apply {
                gravity = Gravity.CENTER
                background = rounded(if (c.ok) 0x1F3DDC97 else 0x1FF5B94A, 99)
            }, LinearLayout.LayoutParams(dp(26), dp(26)))
            t.addView(label(c.title, 15f, Colors.TEXT, true).apply { setPadding(dp(10), 0, 0, 0) }, weighted())
            r.addView(t)
            if (!c.ok) {
                r.addView(label(c.detail, 13f, Colors.MUTED), lp(top = dp(6)))
                r.addView(pill(c.fixLabel) { c.fix() }, lp(w = LinearLayout.LayoutParams.WRAP_CONTENT, top = dp(8)))
            }
            checksBox.addView(r, lp(top = dp(10)))
        }
    }

    private fun showDnsHelp() {
        fun copy(host: String) {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("DNS privado", host))
            toast("Copiado: $host")
            open(Intent(Settings.ACTION_WIRELESS_SETTINGS), Intent(Settings.ACTION_SETTINGS))
        }
        AlertDialog.Builder(this)
            .setTitle("Poner el filtro de internet")
            .setMessage(
                "Elige una opción y toca su botón para copiar la dirección:\n\n" +
                    "• SIN ANUNCIOS + adultos: ${Lists.PRIVATE_DNS_ADS}\n" +
                    "  Bloquea anuncios y contenido para adultos. YouTube queda en modo restringido.\n\n" +
                    "• SOLO adultos: ${Lists.PRIVATE_DNS_HOST}\n" +
                    "  YouTube funciona normal, pero no quita anuncios.\n\n" +
                    "Luego ve a Ajustes > Conexiones > Más ajustes de conexión > DNS privado > " +
                    "«Nombre de host del proveedor de DNS privado», pega y toca Guardar.\n\n" +
                    "No es una VPN: tu internet sigue igual de rápido."
            )
            .setPositiveButton("Sin anuncios") { _, _ -> copy(Lists.PRIVATE_DNS_ADS) }
            .setNeutralButton("Solo adultos") { _, _ -> copy(Lists.PRIVATE_DNS_HOST) }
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
        val committed = Commit.isProtected(this)
        val on = Schedule.enabled(this)
        var start = Schedule.startMin(this)
        var end = Schedule.endMin(this)

        scheduleBox.addView(
            label("Cierra X, Snapchat, Reddit y Pinterest en este horario. YouTube, TikTok, Facebook e Instagram siguen funcionando: en Facebook e Instagram solo se bloquea el contenido para adultos.", 13f, Colors.MUTED)
        )
        val top = row()
        top.addView(
            label(if (on) "Activado: ${Schedule.hm(start)} a ${Schedule.hm(end)}" else "Desactivado", 15f, if (on) Colors.OK else Colors.TEXT, true),
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        )
        val sw = colorSwitch().apply {
            isChecked = on
            isEnabled = !committed || !on      // durante el reto solo se puede activar, no apagar
            setOnCheckedChangeListener { _, checked ->
                Schedule.save(this@MainActivity, checked, start, end)
                refresh()
            }
        }
        top.addView(sw)
        scheduleBox.addView(top, lp(top = dp(8)))

        if (committed && on) {
            scheduleBox.addView(label("No se puede cambiar el horario durante el reto.", 12f, Colors.MUTED), lp(top = dp(6)))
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
