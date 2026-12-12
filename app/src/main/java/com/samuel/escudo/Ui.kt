package com.samuel.escudo

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/** Colores de Escudo: negro azulado, dorado champaña y verde esmeralda. Sin librerías externas. */
object Colors {
    val BG = 0xFF0A0C11.toInt()        // fondo casi negro
    val BG2 = 0xFF151A26.toInt()       // azul noche (degradado)
    val BG3 = 0xFF1F2638.toInt()
    val CARD = 0xFF12151D.toInt()      // tarjetas
    val CARD2 = 0xFF181C27.toInt()
    val LINE = 0xFF262C3A.toInt()      // bordes finos
    val CHIP = 0xFF1C212E.toInt()
    val TEXT = 0xFFF4F1EA.toInt()      // blanco cálido
    val MUTED = 0xFF9AA0AD.toInt()
    val ACCENT = 0xFFD9B46C.toInt()    // dorado
    val ACCENT_LIGHT = 0xFFF3D9A0.toInt()
    val ACCENT2 = 0xFF8C6A2E.toInt()   // dorado oscuro
    val ON_ACCENT = 0xFF14110A.toInt() // letra sobre dorado
    val WHITE = 0xFFFFFFFF.toInt()
    val OK = 0xFF3DDC97.toInt()
    val WARN = 0xFFF5B94A.toInt()
    val DANGER = 0xFFFF5C6C.toInt()
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun Context.rounded(color: Int, radiusDp: Int = 20, strokeColor: Int? = null, strokeDp: Int = 1): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (strokeColor != null) setStroke(dp(strokeDp), strokeColor)
    }

/** Degradado elegante para la tarjeta principal. */
fun Context.gradient(radiusDp: Int = 28): GradientDrawable =
    GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Colors.BG3, Colors.BG2, Colors.CARD)).apply {
        cornerRadius = dp(radiusDp).toFloat()
        setStroke(dp(1), 0x55D9B46C)
    }

/** Números grandes, finos y elegantes. */
fun Context.bigNumber(text: String, sizeSp: Float, color: Int = Colors.TEXT): TextView =
    TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        gravity = Gravity.CENTER
        includeFontPadding = false
        letterSpacing = -0.02f
    }

fun Context.label(text: String, sizeSp: Float = 16f, color: Int = Colors.TEXT, bold: Boolean = false): TextView =
    TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        typeface = if (bold) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.create("sans-serif", Typeface.NORMAL)
        setLineSpacing(0f, 1.15f)
    }

/**
 * Botón redondeado.
 * filled = true: fondo dorado y letra oscura. filled = false: solo borde fino.
 */
fun Context.pill(text: String, filled: Boolean = true, color: Int = Colors.ACCENT, onClick: () -> Unit): Button =
    Button(this).apply {
        this.text = text
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        letterSpacing = 0.01f
        setTextColor(if (filled) (if (color == Colors.ACCENT) Colors.ON_ACCENT else Colors.WHITE) else color)
        background = if (filled && color == Colors.ACCENT)
            GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(Colors.ACCENT_LIGHT, Colors.ACCENT)).apply { cornerRadius = dp(999).toFloat() }
        else rounded(if (filled) color else 0x00000000, 999, if (filled) null else (color and 0x00FFFFFF) or 0x88000000.toInt())
        stateListAnimator = null
        minHeight = dp(50)
        setPadding(dp(20), dp(12), dp(20), dp(12))
        setOnClickListener {
            animate().scaleX(0.96f).scaleY(0.96f).setDuration(70).withEndAction {
                animate().scaleX(1f).scaleY(1f).setDuration(110).start()
            }.start()
            onClick()
        }
    }

/** Opción seleccionable (por ejemplo, la duración del reto). */
fun Context.choice(text: String, sub: String, selected: Boolean, onClick: () -> Unit): LinearLayout =
    LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(8), dp(12), dp(8), dp(12))
        background = if (selected) GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0x33D9B46C, 0x14D9B46C)).apply {
            cornerRadius = dp(16).toFloat(); setStroke(dp(1), Colors.ACCENT)
        } else rounded(Colors.CHIP, 16, Colors.LINE)
        addView(label(text, 18f, if (selected) Colors.ACCENT_LIGHT else Colors.TEXT, true).apply { gravity = Gravity.CENTER })
        addView(label(sub, 11f, if (selected) Colors.ACCENT else Colors.MUTED).apply { gravity = Gravity.CENTER })
        isClickable = true
        setOnClickListener { onClick() }
    }

/** Tarjeta oscura con borde fino. */
fun Context.card(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    background = rounded(Colors.CARD, 22, Colors.LINE)
    setPadding(dp(18), dp(18), dp(18), dp(18))
}

/** Cuadrito de estadística: número grande y texto pequeño. */
fun Context.statTile(value: String, title: String, color: Int): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    gravity = Gravity.CENTER
    background = rounded(Colors.CARD2, 18, Colors.LINE)
    setPadding(dp(6), dp(14), dp(6), dp(12))
    addView(bigNumber(value, 28f, color))
    addView(label(title, 11.5f, Colors.MUTED).apply { gravity = Gravity.CENTER }, lp(top = dp(4)))
}

/** Título de sección en mayúsculas pequeñas y dorado suave. */
fun Context.section(text: String): TextView = label(text.uppercase(), 12f, Colors.ACCENT, true).apply {
    letterSpacing = 0.18f
    setPadding(dp(4), 0, 0, 0)
}

/** Etiqueta de estado con punto de color. */
fun Context.statusChip(text: String, color: Int): TextView = label("●  $text", 12.5f, color, true).apply {
    letterSpacing = 0.08f
    gravity = Gravity.CENTER
    background = rounded((color and 0x00FFFFFF) or 0x1F000000, 999, (color and 0x00FFFFFF) or 0x66000000)
    setPadding(dp(14), dp(7), dp(14), dp(7))
}

/** Interruptor con los colores de la app. */
fun Context.colorSwitch(): Switch = Switch(this).apply {
    val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
    thumbTintList = ColorStateList(states, intArrayOf(Colors.ACCENT, 0xFF9A9A9A.toInt()))
    trackTintList = ColorStateList(states, intArrayOf(0x88D9B46C.toInt(), 0xFF3A3A3F.toInt()))
}

fun lp(w: Int = LinearLayout.LayoutParams.MATCH_PARENT, h: Int = LinearLayout.LayoutParams.WRAP_CONTENT, top: Int = 0): LinearLayout.LayoutParams =
    LinearLayout.LayoutParams(w, h).apply { topMargin = top }

fun weighted(gap: Int = 0): LinearLayout.LayoutParams =
    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = gap }

fun Context.row(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
}

/** Entrada suave: aparece subiendo un poquito. */
fun View.fadeUp(delayMs: Long = 0) {
    alpha = 0f
    translationY = 24f * resources.displayMetrics.density
    animate().alpha(1f).translationY(0f).setStartDelay(delayMs).setDuration(420)
        .setInterpolator(DecelerateInterpolator(2f)).start()
}

/** Deja espacio para la barra de estado y la de navegación (Android 15 dibuja la app de borde a borde). */
fun View.padForSystemBars(base: Int) {
    setOnApplyWindowInsetsListener { v, insets ->
        if (Build.VERSION.SDK_INT >= 30) {
            val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
            v.setPadding(base + b.left, base + b.top, base + b.right, base + b.bottom)
        } else {
            @Suppress("DEPRECATION")
            v.setPadding(
                base + insets.systemWindowInsetLeft, base + insets.systemWindowInsetTop,
                base + insets.systemWindowInsetRight, base + insets.systemWindowInsetBottom
            )
        }
        insets
    }
}

/** Anillo de progreso dorado alrededor del contador del reto. */
class RingView(ctx: Context) : View(ctx) {
    var progress = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    var dim = false
        set(v) { field = v; invalidate() }

    private val stroke = ctx.dp(10).toFloat()
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = stroke; color = 0x22FFFFFF
    }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND
    }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = stroke * 2.2f; strokeCap = Paint.Cap.ROUND; color = 0x22D9B46C
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Colors.ACCENT_LIGHT }
    private val box = RectF()
    private var shown = 0f
    /** true mientras el anillo se está animando (el contador no lo interrumpe). */
    var busy = false
        private set

    /** Deja el anillo en ese valor sin animar (para que la próxima animación parta de ahí). */
    fun sync(p: Float) { shown = p.coerceIn(0f, 1f) }

    fun animateTo(p: Float) {
        val target = p.coerceIn(0f, 1f)
        val from = shown
        animate().cancel()
        android.animation.ValueAnimator.ofFloat(from, target).apply {
            duration = 900
            interpolator = DecelerateInterpolator(2f)
            addUpdateListener { shown = it.animatedValue as Float; progress = shown }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationStart(a: android.animation.Animator) { busy = true }
                override fun onAnimationEnd(a: android.animation.Animator) { busy = false }
            })
            start()
        }
    }

    override fun onDraw(c: Canvas) {
        val pad = stroke * 1.4f
        box.set(pad, pad, width - pad, height - pad)
        c.drawArc(box, 0f, 360f, false, track)
        if (progress <= 0f) return
        val cx = width / 2f
        val cy = height / 2f
        val sg = SweepGradient(cx, cy, intArrayOf(Colors.ACCENT2, Colors.ACCENT, Colors.ACCENT_LIGHT, Colors.ACCENT2), floatArrayOf(0f, 0.45f, 0.9f, 1f))
        val m = Matrix(); m.setRotate(-90f, cx, cy); sg.setLocalMatrix(m)
        arc.shader = sg
        arc.alpha = if (dim) 120 else 255
        val sweep = 360f * progress
        c.drawArc(box, -90f, sweep, false, glow)
        c.drawArc(box, -90f, sweep, false, arc)
        val a = Math.toRadians((-90f + sweep).toDouble())
        val r = box.width() / 2f
        c.drawCircle(cx + (r * Math.cos(a)).toFloat(), cy + (r * Math.sin(a)).toFloat(), stroke * 0.42f, dot)
    }
}

@Suppress("unused")
private val transparent = Color.TRANSPARENT
