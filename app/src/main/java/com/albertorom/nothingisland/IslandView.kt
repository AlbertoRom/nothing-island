package com.albertorom.nothingisland

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * La isla, dibujada a mano en un Canvas: píldora negra, tipografía de puntos
 * y detalles en rojo, al estilo Nothing.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class IslandView(context: Context, private val controller: IslandController) : View(context) {

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density
    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

    private val doto: Typeface = try {
        resources.getFont(R.font.doto_bold)
    } catch (e: Exception) {
        Typeface.MONOSPACE
    }
    private val sans: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    private val sansMedium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private var screenW = dp(400f)
    private var baseH = dp(34f)
    private var camera = dp(12f)
    private var compactWidth = dp(150f)
    private var expandedFrac = 1f

    private var content: Live? = null
    var expanded = false
        private set
    var screenOn = true
        set(value) {
            field = value
            if (value) invalidate()
        }

    private var curW = 0f
    private var curH = 0f
    private var contentAlpha = 1f
    private var sizeAnim: ValueAnimator? = null
    private var alphaAnim: ValueAnimator? = null

    private val pill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.BLACK }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        color = 0xFF222222.toInt()
    }
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val tmp = RectF()
    private val srcRect = Rect()
    private val clip = Path()
    private val clip2 = Path()
    private val shape = Path()
    private val buttons = ArrayList<Pair<RectF, () -> Unit>>()

    private val autoCollapse = Runnable { setExpanded(false) }

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            handleTap(e.x, e.y)
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            if (!expanded && content != null) {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                setExpanded(true)
            }
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
            if (velocityY < -dp(250f)) {
                if (expanded) setExpanded(false) else IslandHub.dismissTransient()
                return true
            }
            return false
        }
    })

    // ---------------------------------------------------------------- estado

    fun configure(screenW: Float, baseH: Float, camera: Float, compactWidth: Float, expandedFrac: Float) {
        this.screenW = screenW
        this.compactWidth = compactWidth
        this.expandedFrac = expandedFrac
        this.baseH = baseH
        this.camera = camera
        sizeAnim?.cancel()
        val (w, h) = target()
        curW = w
        curH = h
        requestLayout()
        invalidate()
    }

    fun setContent(c: Live?) {
        val prev = content
        content = c
        val sameItem = prev != null && c != null && prev.key == c.key
        if (!sameItem) {
            expanded = c is ChronoLive && c.incoming
            animateSize()
            fadeIn()
        } else {
            animateSize()
        }
        scheduleAutoCollapse()
        invalidate()
    }

    fun setExpanded(e: Boolean) {
        if (expanded == e) return
        if (e && content == null) return
        expanded = e
        animateSize()
        fadeIn()
        scheduleAutoCollapse()
    }

    fun release() {
        removeCallbacks(autoCollapse)
        sizeAnim?.cancel()
        alphaAnim?.cancel()
    }

    private fun scheduleAutoCollapse() {
        removeCallbacks(autoCollapse)
        val c = content
        val keepOpen = (c is ChronoLive && c.incoming) || c is NotifLive
        if (expanded && !keepOpen) postDelayed(autoCollapse, 9000L)
    }

    private fun gapHalf() = camera / 2f + dp(6f)

    private fun liveExpandedHeight(c: ChronoLive) = baseH + if (c.actions.isNotEmpty()) dp(118f) else dp(70f)

    private fun target(): Pair<Float, Float> {
        val maxW = screenW - dp(20f)
        val compactW = min(maxW, max(compactWidth, camera + dp(70f)))
        // Desplegada y notificaciones: un % del ancho, nunca más estrecha que la compacta ni que 220 dp.
        val full = (maxW * expandedFrac).coerceIn(min(maxW, max(compactW, dp(220f))), maxW)
        return when (val c = content) {
            null -> baseH to baseH
            is NotifLive -> full to baseH + dp(70f)
            is ChargingLive -> compactW to baseH
            is MediaLive -> if (expanded) full to baseH + dp(166f) else compactW to baseH
            is ChronoLive -> if (expanded || c.incoming) full to liveExpandedHeight(c) else compactW to baseH
        }
    }

    private fun animateSize() {
        val (tw, th) = target()
        if (curW <= 0f || curH <= 0f) {
            curW = tw
            curH = th
            requestLayout()
            return
        }
        if (abs(tw - curW) < 0.5f && abs(th - curH) < 0.5f) return
        sizeAnim?.cancel()
        val sw = curW
        val sh = curH
        val grow = tw * th > sw * sh
        sizeAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (grow) 460L else 340L
            interpolator = if (grow) OvershootInterpolator(0.8f) else DecelerateInterpolator(1.6f)
            addUpdateListener {
                val f = it.animatedValue as Float
                curW = (sw + (tw - sw) * f).coerceIn(1f, screenW)
                curH = (sh + (th - sh) * f).coerceAtLeast(1f)
                requestLayout()
                invalidate()
            }
            start()
        }
    }

    private fun fadeIn() {
        alphaAnim?.cancel()
        contentAlpha = 0f
        alphaAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260L
            startDelay = 140L
            addUpdateListener {
                contentAlpha = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            ceil(curW).toInt().coerceAtLeast(1),
            ceil(curH).toInt().coerceAtLeast(1)
        )
    }

    // ---------------------------------------------------------------- toques

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            if (expanded) setExpanded(false)
            return false
        }
        return gestures.onTouchEvent(event)
    }

    private fun handleTap(x: Float, y: Float) {
        performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        for ((r, action) in buttons) {
            if (r.contains(x, y)) {
                action()
                scheduleAutoCollapse()
                return
            }
        }
        when (val c = content) {
            null -> Unit
            is NotifLive -> IslandHub.openNotif(c)
            is ChargingLive -> IslandHub.dismissTransient()
            is MediaLive -> if (expanded) controller.open(c.controller.sessionActivity) else setExpanded(true)
            is ChronoLive -> if (expanded || c.incoming) controller.open(c.contentIntent) else setExpanded(true)
        }
    }

    // ---------------------------------------------------------------- dibujo

    override fun onDraw(canvas: Canvas) {
        buttons.clear()
        val w = width.toFloat()
        val h = height.toFloat()
        val c = content

        if (c == null) {
            if (w > h + dp(1f)) {
                // Plegándose: la píldora se encoge hacia la cámara.
                rect.set(0f, 0f, w, h)
                canvas.drawRoundRect(rect, h / 2f, h / 2f, pill)
            } else {
                // En reposo: solo un círculo negro alrededor de la cámara.
                canvas.drawCircle(w / 2f, h / 2f, camera / 2f + dp(1.5f), pill)
            }
            return
        }

        val r = min(h / 2f, dp(28f))
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, r, r, pill)
        if (h > baseH + dp(4f)) {
            tmp.set(rect)
            tmp.inset(dp(0.5f), dp(0.5f))
            canvas.drawRoundRect(tmp, r, r, stroke)
        }

        if (contentAlpha > 0.01f) {
            clip.reset()
            clip.addRoundRect(rect, r, r, Path.Direction.CW)
            val save = canvas.saveLayerAlpha(rect, (contentAlpha * 255).roundToInt())
            canvas.clipPath(clip)
            when (c) {
                is MediaLive -> if (expanded) drawMediaExpanded(canvas, c, w) else drawMediaCompact(canvas, c, w)
                is ChronoLive -> if (expanded || c.incoming) drawLiveExpanded(canvas, c, w) else drawLiveCompact(canvas, c, w)
                is NotifLive -> drawNotif(canvas, c, w)
                is ChargingLive -> drawCharging(canvas, c, w)
            }
            canvas.restoreToCount(save)
        }
        scheduleTick(c)
    }

    private fun scheduleTick(c: Live) {
        if (!screenOn || !isAttachedToWindow) return
        val delay = when (c) {
            is MediaLive -> if (c.playing) 50L else -1L
            is ChronoLive -> if (c.isCall || expanded || c.incoming) 60L else 500L
            is NotifLive -> -1L
            is ChargingLive -> -1L
        }
        if (delay > 0) postInvalidateDelayed(delay)
    }

    // --- música

    private fun drawMediaCompact(canvas: Canvas, c: MediaLive, w: Float) {
        val cy = baseH / 2f
        val s = baseH - dp(10f)
        drawArt(canvas, c.art, dp(8f), cy - s / 2f, s, s / 2f)
        drawEq(canvas, w - dp(15f), cy, c.playing)
    }

    private fun drawMediaExpanded(canvas: Canvas, c: MediaLive, w: Float) {
        val p = dp(18f)
        topRow(canvas, c.appLabel, w, DOT_NONE)
        drawEq(canvas, w - dp(22f), baseH / 2f, c.playing)

        val top = baseH + dp(6f)
        val s = dp(64f)
        drawArt(canvas, c.art, p, top, s, dp(14f))
        val tx = p + s + dp(14f)
        val maxW = w - p - tx
        label(canvas, c.title, tx, top + s / 2f - dp(11f), 16f, Palette.WHITE, sansMedium, maxW)
        label(canvas, c.artist, tx, top + s / 2f + dp(11f), 14f, Palette.GRAY, sans, maxW)

        val py = top + s + dp(20f)
        val pos = c.currentPosition()
        val frac = if (c.duration > 0) pos.toFloat() / c.duration else 0f
        drawDotProgress(canvas, p + dp(2f), w - p - dp(2f), py, frac)
        val ty = py + dp(16f)
        label(canvas, formatDuration(pos), p, ty, 11f, Palette.GRAY, doto, w / 3f)
        if (c.duration > 0) {
            label(canvas, formatDuration(c.duration), w - p, ty, 11f, Palette.GRAY, doto, w / 3f, ALIGN_RIGHT)
        }

        val cy = ty + dp(32f)
        val cx = w / 2f
        val gap = dp(72f)
        drawSkip(canvas, cx - gap, cy, false)
        drawPlayPause(canvas, cx, cy, c.playing)
        drawSkip(canvas, cx + gap, cy, true)
        val tc = c.controller.transportControls
        addButton(cx - gap, cy, dp(28f)) { tc.skipToPrevious() }
        addButton(cx, cy, dp(30f)) { if (c.playing) tc.pause() else tc.play() }
        addButton(cx + gap, cy, dp(28f)) { tc.skipToNext() }
    }

    // --- llamadas y cronómetros

    private fun drawLiveCompact(canvas: Canvas, c: ChronoLive, w: Float) {
        val cy = baseH / 2f
        if (c.isCall) {
            drawLiveDot(canvas, dp(20f), cy, dp(4.5f))
        } else {
            val s = baseH - dp(12f)
            drawIcon(canvas, c.icon, c.iconIsAvatar, dp(9f), cy - s / 2f, s)
        }
        val txt = chronoText(c) ?: c.title
        val maxW = w / 2f - gapHalf() - dp(12f)
        label(canvas, txt, w - dp(12f), cy, 15f, Palette.WHITE, doto, maxW, ALIGN_RIGHT, shrink = true)
    }

    private fun drawLiveExpanded(canvas: Canvas, c: ChronoLive, w: Float) {
        val p = dp(18f)
        val status = when {
            c.isCall && c.incoming -> "Llamada entrante"
            c.isCall -> "En llamada"
            else -> c.appLabel
        }
        topRow(canvas, status, w, DOT_PULSE)

        val top = baseH + dp(4f)
        val s = dp(44f)
        drawIcon(canvas, c.icon, c.iconIsAvatar, p, top + dp(6f), s)
        val cy = top + dp(6f) + s / 2f
        val time = chronoText(c)
        val timeW = if (time != null) {
            label(canvas, time, w - p, cy, if (c.isCall) 22f else 30f, Palette.WHITE, doto, w / 2f, ALIGN_RIGHT)
        } else 0f
        val tx = p + s + dp(12f)
        val maxW = w - p - tx - (if (timeW > 0f) timeW + dp(12f) else 0f)
        val sub = c.text.ifEmpty { if (c.isCall) c.appLabel else "" }
        label(canvas, c.title, tx, cy - dp(10f), if (c.isCall) 17f else 15f, Palette.WHITE, sansMedium, maxW)
        label(canvas, sub, tx, cy + dp(11f), 13f, Palette.GRAY, sans, maxW)

        val acts = c.actions
        if (acts.isEmpty()) return
        val by = top + dp(6f) + s + dp(16f)
        val gapB = dp(10f)
        val bw = (w - 2 * p - gapB * (acts.size - 1)) / acts.size
        acts.forEachIndexed { i, a ->
            val x = p + i * (bw + gapB)
            val r = RectF(x, by, x + bw, by + dp(40f))
            val kind = actionKind(a)
            fill.color = when (kind) {
                KIND_NEG -> Palette.RED
                KIND_POS -> Palette.WHITE
                else -> Palette.DARK
            }
            canvas.drawRoundRect(r, dp(20f), dp(20f), fill)
            label(
                canvas, a.title, r.centerX(), r.centerY(), 14f,
                if (kind == KIND_POS) Palette.BLACK else Palette.WHITE,
                sansMedium, bw - dp(16f), ALIGN_CENTER
            )
            val pi = a.actionIntent
            val act: () -> Unit = { controller.send(pi) }
            buttons.add(r to act)
        }
    }

    private fun actionKind(a: Notification.Action): Int {
        val t = a.title?.toString()?.lowercase() ?: return KIND_OTHER
        if (NEG_WORDS.any { t.contains(it) }) return KIND_NEG
        if (POS_WORDS.any { t.contains(it) }) return KIND_POS
        return KIND_OTHER
    }

    // --- notificaciones

    private fun drawNotif(canvas: Canvas, c: NotifLive, w: Float) {
        val p = dp(18f)
        topRow(canvas, c.appLabel, w, DOT_STATIC)
        val top = baseH + dp(4f)
        val s = dp(44f)
        drawIcon(canvas, c.icon, c.iconIsAvatar, p, top + dp(6f), s)
        val cy = top + dp(6f) + s / 2f
        val tx = p + s + dp(12f)
        val maxW = w - p - tx
        if (c.text.isEmpty()) {
            label(canvas, c.title, tx, cy, 15f, Palette.WHITE, sansMedium, maxW)
        } else {
            label(canvas, c.title, tx, cy - dp(10f), 15f, Palette.WHITE, sansMedium, maxW)
            label(canvas, c.text, tx, cy + dp(10f), 13f, Palette.GRAY, sans, maxW)
        }
    }

    // --- carga

    private fun drawCharging(canvas: Canvas, c: ChargingLive, w: Float) {
        val cy = baseH / 2f
        val low = c.level <= 20
        drawBolt(canvas, dp(19f), cy, dp(8f), if (low) Palette.RED else Palette.WHITE)
        val lit = ((c.level + 19) / 20).coerceIn(0, 5)
        // Los puntos de batería solo caben si la isla es ancha.
        val side = w / 2f - gapHalf()
        for (i in 0 until (if (side >= dp(68f)) 5 else 0)) {
            dot.color = when {
                i >= lit -> Palette.DIM
                low -> Palette.RED
                else -> Palette.WHITE
            }
            canvas.drawCircle(dp(34f) + i * dp(7f), cy, dp(2f), dot)
        }
        val maxW = w / 2f - gapHalf() - dp(12f)
        label(canvas, "${c.level}%", w - dp(12f), cy, 15f, if (low) Palette.RED else Palette.WHITE, doto, maxW, ALIGN_RIGHT, shrink = true)
    }

    // ---------------------------------------------------------------- piezas

    /** Fila superior, a los lados de la cámara. */
    private fun topRow(canvas: Canvas, text: String, w: Float, dotMode: Int) {
        val cy = baseH / 2f
        label(canvas, text.uppercase(), dp(22f), cy, 12f, Palette.GRAY, doto, w / 2f - gapHalf() - dp(26f))
        when (dotMode) {
            DOT_PULSE -> drawLiveDot(canvas, w - dp(24f), cy, dp(3.5f))
            DOT_STATIC -> {
                dot.color = Palette.RED
                canvas.drawCircle(w - dp(24f), cy, dp(3.5f), dot)
            }
        }
    }

    private fun drawLiveDot(canvas: Canvas, x: Float, cy: Float, radius: Float) {
        val t = SystemClock.uptimeMillis() / 260.0
        val a = 0.4f + 0.6f * (0.5f + 0.5f * sin(t).toFloat())
        dot.color = Palette.RED
        dot.alpha = (a * 255).roundToInt()
        canvas.drawCircle(x, cy, radius, dot)
        dot.alpha = 255
    }

    /** Ecualizador de 4x5 puntos. */
    private fun drawEq(canvas: Canvas, right: Float, cy: Float, playing: Boolean) {
        val cols = 4
        val rows = 5
        val step = dp(4.4f)
        val rad = dp(1.35f)
        val t = SystemClock.uptimeMillis() / 1000.0
        for (col in 0 until cols) {
            val level = if (playing) {
                val a = sin(t * EQ_SPEED[col] + EQ_PHASE[col]) * 0.5 + 0.5
                val b = sin(t * EQ_SPEED[col] * 2.3 + col) * 0.5 + 0.5
                1 + ((a * 0.7 + b * 0.3) * (rows - 1)).roundToInt()
            } else 1
            val x = right - (cols - 1 - col) * step
            for (row in 0 until rows) {
                val y = cy + (rows - 1) / 2f * step - row * step
                dot.color = if (row < level) Palette.RED else Palette.DIM
                canvas.drawCircle(x, y, rad, dot)
            }
        }
    }

    /** Barra de progreso hecha de puntos. */
    private fun drawDotProgress(canvas: Canvas, left: Float, right: Float, cy: Float, fraction: Float) {
        val step = dp(6f)
        val n = ((right - left) / step).toInt() + 1
        if (n < 2) return
        val lit = (fraction.coerceIn(0f, 1f) * (n - 1)).roundToInt()
        for (i in 0 until n) {
            dot.color = when {
                i == lit -> Palette.RED
                i < lit -> Palette.WHITE
                else -> Palette.DIM
            }
            canvas.drawCircle(left + i * step, cy, if (i == lit) dp(2.6f) else dp(1.5f), dot)
        }
    }

    private fun drawArt(canvas: Canvas, bmp: Bitmap?, x: Float, y: Float, size: Float, radius: Float) {
        tmp.set(x, y, x + size, y + size)
        if (bmp == null) {
            fill.color = Palette.DARK
            canvas.drawRoundRect(tmp, radius, radius, fill)
            dot.color = Palette.RED
            canvas.drawCircle(tmp.centerX(), tmp.centerY(), size * 0.12f, dot)
            return
        }
        val side = min(bmp.width, bmp.height)
        srcRect.set((bmp.width - side) / 2, (bmp.height - side) / 2, (bmp.width + side) / 2, (bmp.height + side) / 2)
        canvas.save()
        clip2.reset()
        clip2.addRoundRect(tmp, radius, radius, Path.Direction.CW)
        canvas.clipPath(clip2)
        canvas.drawBitmap(bmp, srcRect, tmp, bmpPaint)
        canvas.restore()
    }

    private fun drawIcon(canvas: Canvas, bmp: Bitmap?, avatar: Boolean, x: Float, y: Float, s: Float) {
        if (avatar && bmp != null) {
            drawArt(canvas, bmp, x, y, s, s / 2f)
            return
        }
        fill.color = Palette.DARK
        canvas.drawCircle(x + s / 2f, y + s / 2f, s / 2f, fill)
        if (bmp != null) {
            val inner = s * 0.52f
            tmp.set(x + (s - inner) / 2f, y + (s - inner) / 2f, x + (s + inner) / 2f, y + (s + inner) / 2f)
            canvas.drawBitmap(bmp, null, tmp, bmpPaint)
        }
    }

    private fun drawPlayPause(canvas: Canvas, cx: Float, cy: Float, playing: Boolean) {
        fill.color = Palette.WHITE
        canvas.drawCircle(cx, cy, dp(22f), fill)
        fill.color = Palette.BLACK
        if (playing) {
            val bw = dp(4f)
            val bh = dp(14f)
            tmp.set(cx - dp(6f), cy - bh / 2f, cx - dp(6f) + bw, cy + bh / 2f)
            canvas.drawRoundRect(tmp, dp(1f), dp(1f), fill)
            tmp.offset(dp(8f), 0f)
            canvas.drawRoundRect(tmp, dp(1f), dp(1f), fill)
        } else {
            triangle(canvas, cx + dp(1.5f), cy, dp(8f), true)
        }
    }

    private fun drawSkip(canvas: Canvas, cx: Float, cy: Float, next: Boolean) {
        fill.color = Palette.WHITE
        if (next) {
            triangle(canvas, cx - dp(3f), cy, dp(7f), true)
            tmp.set(cx + dp(5f), cy - dp(7f), cx + dp(7.5f), cy + dp(7f))
        } else {
            triangle(canvas, cx + dp(3f), cy, dp(7f), false)
            tmp.set(cx - dp(7.5f), cy - dp(7f), cx - dp(5f), cy + dp(7f))
        }
        canvas.drawRect(tmp, fill)
    }

    private fun triangle(canvas: Canvas, cx: Float, cy: Float, size: Float, right: Boolean) {
        shape.reset()
        if (right) {
            shape.moveTo(cx - size * 0.6f, cy - size)
            shape.lineTo(cx + size, cy)
            shape.lineTo(cx - size * 0.6f, cy + size)
        } else {
            shape.moveTo(cx + size * 0.6f, cy - size)
            shape.lineTo(cx - size, cy)
            shape.lineTo(cx + size * 0.6f, cy + size)
        }
        shape.close()
        canvas.drawPath(shape, fill)
    }

    private fun drawBolt(canvas: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        shape.reset()
        shape.moveTo(cx + 0.2f * s, cy - s)
        shape.lineTo(cx - 0.55f * s, cy + 0.15f * s)
        shape.lineTo(cx, cy + 0.15f * s)
        shape.lineTo(cx - 0.2f * s, cy + s)
        shape.lineTo(cx + 0.55f * s, cy - 0.15f * s)
        shape.lineTo(cx, cy - 0.15f * s)
        shape.close()
        fill.color = color
        canvas.drawPath(shape, fill)
    }

    private fun addButton(cx: Float, cy: Float, half: Float, action: () -> Unit) {
        buttons.add(RectF(cx - half, cy - half, cx + half, cy + half) to action)
    }

    /** Dibuja texto centrado verticalmente en [cy]. Devuelve el ancho dibujado. */
    private fun label(
        canvas: Canvas, s: CharSequence?, x: Float, cy: Float, size: Float,
        color: Int, tf: Typeface, maxW: Float, align: Int = ALIGN_LEFT, shrink: Boolean = false,
    ): Float {
        if (s.isNullOrEmpty() || maxW <= 0f) return 0f
        tp.textSize = sp(size)
        tp.typeface = tf
        tp.color = color
        tp.textAlign = Paint.Align.LEFT
        if (shrink) {
            // Antes de cortar con «…», prueba a hacer el texto algo más pequeño.
            var sz = size
            while (sz > 10f && tp.measureText(s, 0, s.length) > maxW) {
                sz -= 1f
                tp.textSize = sp(sz)
            }
        }
        val t = TextUtils.ellipsize(s, tp, maxW, TextUtils.TruncateAt.END).toString()
        val tw = tp.measureText(t)
        val baseline = cy - (tp.descent() + tp.ascent()) / 2f
        val tx = when (align) {
            ALIGN_RIGHT -> x - tw
            ALIGN_CENTER -> x - tw / 2f
            else -> x
        }
        canvas.drawText(t, tx, baseline, tp)
        return tw
    }

    companion object {
        private const val ALIGN_LEFT = 0
        private const val ALIGN_RIGHT = 1
        private const val ALIGN_CENTER = 2

        private const val DOT_NONE = 0
        private const val DOT_STATIC = 1
        private const val DOT_PULSE = 2

        private const val KIND_OTHER = 0
        private const val KIND_POS = 1
        private const val KIND_NEG = 2

        private val EQ_SPEED = doubleArrayOf(5.1, 7.3, 4.2, 6.6)
        private val EQ_PHASE = doubleArrayOf(0.0, 1.7, 3.1, 4.4)

        private val NEG_WORDS = listOf(
            "colgar", "rechaz", "finaliz", "decline", "hang up", "end call", "reject", "penjar", "rebutja"
        )
        private val POS_WORDS = listOf(
            "respond", "contest", "aceptar", "answer", "accept", "respon"
        )
    }
}
