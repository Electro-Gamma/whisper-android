package com.whispercppdemo.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.LinearInterpolator
import com.whispercppdemo.R
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

/**
 * The floating microphone button. Idle: dark round button. Recording: red with a ring that pulses with your voice and a
 * small language tag. Busy (finishing the last words): grey with a spinning arc.
 */
class BubbleView(context: Context) : View(context) {
    enum class Mode { IDLE, RECORDING, BUSY }

    var mode: Mode = Mode.IDLE
        set(value) {
            field = value
            if (value == Mode.IDLE) {
                animator.cancel()
            } else if (!animator.isStarted) {
                animator.start()
            }
            invalidate()
        }

    /** Short tag drawn at the bottom-right while a session is running (e.g. "FR"). */
    var badge: String? = null
        set(value) {
            field = value
            invalidate()
        }

    /** Microphone level 0..1 (written from the audio thread). */
    @Volatile var level: Float = 0f

    private val density = context.resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val badgeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1A73E8") }
    private val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 8f * context.resources.displayMetrics.scaledDensity
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
    }
    private val arc = RectF()
    private val badgeRect = RectF()
    private val icon = context.getDrawable(R.drawable.ic_mic)!!.mutate()
    private var phase = 0f

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1100
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = dp(22f)

        when (mode) {
            Mode.IDLE -> {
                fill.color = Color.parseColor("#F01E1E22")
                canvas.drawCircle(cx, cy, r, fill)
                line.color = Color.parseColor("#4A4A52")
                line.strokeWidth = dp(1.5f)
                canvas.drawCircle(cx, cy, r, line)
            }
            Mode.RECORDING -> {
                val pulse = 0.5f * (1f + sin(2.0 * PI * phase).toFloat())
                val ringR = r + dp(3f) + dp(2f) * pulse + dp(4f) * max(0f, level)
                line.color = Color.parseColor("#B0E5484D")
                line.strokeWidth = dp(2f)
                canvas.drawCircle(cx, cy, ringR, line)
                fill.color = Color.parseColor("#E5484D")
                canvas.drawCircle(cx, cy, r, fill)
            }
            Mode.BUSY -> {
                fill.color = Color.parseColor("#6B6B73")
                canvas.drawCircle(cx, cy, r, fill)
                line.color = Color.WHITE
                line.strokeWidth = dp(2.2f)
                line.strokeCap = Paint.Cap.ROUND
                val ar = r + dp(3f)
                arc.set(cx - ar, cy - ar, cx + ar, cy + ar)
                canvas.drawArc(arc, phase * 360f, 100f, false, line)
                line.strokeCap = Paint.Cap.BUTT
            }
        }

        val half = dp(10f).toInt()
        icon.setBounds((cx - half).toInt(), (cy - half).toInt(), (cx + half).toInt(), (cy + half).toInt())
        icon.draw(canvas)

        val tag = badge
        if (tag != null && mode != Mode.IDLE) {
            val w = badgeText.measureText(tag) + dp(8f)
            val h = dp(13f)
            val right = width - dp(1f)
            val bottom = height - dp(5f)
            badgeRect.set(right - w, bottom - h, right, bottom)
            canvas.drawRoundRect(badgeRect, dp(4f), dp(4f), badgeFill)
            canvas.drawText(tag, badgeRect.centerX(), badgeRect.centerY() - (badgeText.descent() + badgeText.ascent()) / 2f, badgeText)
        }
    }
}
