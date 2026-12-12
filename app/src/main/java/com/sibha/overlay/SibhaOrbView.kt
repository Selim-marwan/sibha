package com.sibha.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import kotlin.math.min

class SibhaOrbView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var count = 0
    private var target = 33
    private var progress = 0f
    private var animator: ValueAnimator? = null

    private val density = resources.displayMetrics.density
    private fun dp(value: Float) = value * density

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        color = 0x332C3D34
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = 0x24313D36
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = 0xFFD8BA7C.toInt()
        setShadowLayer(dp(7f), 0f, 0f, 0x8CD8BA7C.toInt())
    }
    private val countPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF4EFE3.toInt()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF8EA096.toInt()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        letterSpacing = 0.3f
    }

    private val arcRect = RectF()

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    fun update(newCount: Int, newTarget: Int, animate: Boolean = true) {
        if (newCount == count && newTarget == target && progress > 0f) {
            invalidate()
            return
        }
        val oldProgress = progress
        count = newCount
        target = newTarget
        val newProgress = progressFor(newCount, newTarget)
        animator?.cancel()
        if (animate) {
            animator = ValueAnimator.ofFloat(oldProgress, newProgress).apply {
                duration = 300
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    progress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else {
            progress = newProgress
            invalidate()
        }
    }

    private fun progressFor(c: Int, t: Int): Float {
        if (t <= 0) return 1f
        val remainder = c % t
        return if (c > 0 && remainder == 0) 1f else remainder.toFloat() / t
    }

    fun pulse() {
        animate().cancel()
        animate()
            .scaleX(0.92f)
            .scaleY(0.92f)
            .setDuration(70)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(220)
                    .setInterpolator(OvershootInterpolator(1.1f))
                    .start()
            }
            .start()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val size = min(w, h).toFloat()
        val stroke = (size * 0.024f).coerceAtLeast(dp(2.2f))
        val inset = stroke / 2f + size * 0.06f
        arcRect.set(inset, inset, w - inset, h - inset)
        trackPaint.strokeWidth = stroke
        arcPaint.strokeWidth = stroke
        bgPaint.shader = RadialGradient(
            w / 2f,
            h * 0.36f,
            size * 0.72f,
            intArrayOf(0xFF1D2A24.toInt(), 0xFF0D1310.toInt()),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        if (width == 0 || height == 0) return
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val r = min(w, h) / 2f

        canvas.drawCircle(cx, cy, r - dp(0.5f), bgPaint)
        canvas.drawCircle(cx, cy, r - dp(0.5f), rimPaint)

        if (target > 0) {
            canvas.drawArc(arcRect, -90f, 360f, false, trackPaint)
            if (progress > 0.002f) {
                canvas.drawArc(arcRect, -90f, 360f * progress.coerceIn(0f, 1f), false, arcPaint)
            }
        } else {
            arcPaint.alpha = 70
            canvas.drawArc(arcRect, -90f, 360f, false, arcPaint)
            arcPaint.alpha = 255
        }

        val text = count.toString()
        countPaint.textSize = r * 0.64f
        val maxWidth = r * 1.26f
        val measured = countPaint.measureText(text)
        if (measured > maxWidth) {
            countPaint.textSize *= maxWidth / measured
        }
        val countBaseline = cy - (countPaint.ascent() + countPaint.descent()) / 2f - r * 0.10f
        canvas.drawText(text, cx, countBaseline, countPaint)

        labelPaint.textSize = r * 0.15f
        canvas.drawText("SIBHA", cx, cy + r * 0.38f, labelPaint)
    }
}
