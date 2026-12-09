package com.example.homepet

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.abs
import kotlin.math.sin

class PetView(context: Context) : View(context) {
    enum class Mood { IDLE, WALK, SLEEP, HAPPY, DRAGGED }

    var mood = Mood.IDLE
    var facing = 1
    var t = 0f
    var hop = 0f

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val body = 0xFFFFB86B.toInt()
    private val feet = 0xFFE8944A.toInt()
    private val ink = 0xFF3B2A1E.toInt()

    private fun fill(c: Int) { p.style = Paint.Style.FILL; p.color = c }
    private fun line(c: Int, w: Float) {
        p.style = Paint.Style.STROKE; p.color = c; p.strokeWidth = w; p.strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val bob = when (mood) {
            Mood.WALK -> abs(sin(t * 0.45f)) * h * 0.05f
            Mood.SLEEP -> sin(t * 0.08f) * h * 0.012f
            else -> sin(t * 0.12f) * h * 0.015f
        }

        // shadow (shrinks while hopping)
        val sh = (1f - hop / h).coerceIn(0.4f, 1f)
        fill(0x33000000)
        cv.drawOval(RectF(w * (0.5f - 0.28f * sh), h * 0.93f, w * (0.5f + 0.28f * sh), h * 0.99f), p)

        cv.save()
        cv.translate(0f, -bob - hop)

        // tail
        line(body, w * 0.08f)
        val wag = sin(t * 0.3f) * w * 0.06f
        val bx = w * 0.5f - facing * w * 0.36f
        cv.drawLine(bx, h * 0.72f, bx - facing * w * 0.1f + wag, h * 0.5f, p)

        // ears
        fill(body)
        path.reset(); path.moveTo(w * 0.22f, h * 0.4f); path.lineTo(w * 0.27f, h * 0.08f); path.lineTo(w * 0.46f, h * 0.28f); path.close()
        cv.drawPath(path, p)
        path.reset(); path.moveTo(w * 0.78f, h * 0.4f); path.lineTo(w * 0.73f, h * 0.08f); path.lineTo(w * 0.54f, h * 0.28f); path.close()
        cv.drawPath(path, p)

        // body + belly
        cv.drawOval(RectF(w * 0.12f, h * 0.22f, w * 0.88f, h * 0.92f), p)
        fill(0xFFFFE0B8.toInt())
        cv.drawOval(RectF(w * 0.3f, h * 0.55f, w * 0.7f, h * 0.88f), p)

        // feet
        fill(feet)
        val off = if (mood == Mood.WALK) sin(t * 0.45f) * w * 0.04f else 0f
        cv.drawOval(RectF(w * 0.25f + off, h * 0.86f, w * 0.43f + off, h * 0.96f), p)
        cv.drawOval(RectF(w * 0.57f - off, h * 0.86f, w * 0.75f - off, h * 0.96f), p)

        // face
        val ex = w * 0.5f + facing * w * 0.04f
        val ey = h * 0.45f
        val gap = w * 0.16f
        val r = w * 0.055f
        fill(0x66FF6B8A)
        cv.drawCircle(ex - gap * 1.4f, ey + h * 0.1f, w * 0.06f, p)
        cv.drawCircle(ex + gap * 1.4f, ey + h * 0.1f, w * 0.06f, p)

        val blink = (t.toInt() % 100) < 4
        for (s in intArrayOf(-1, 1)) {
            val cx = ex + s * gap
            when {
                mood == Mood.HAPPY -> {
                    line(ink, w * 0.025f)
                    cv.drawArc(RectF(cx - r, ey - r, cx + r, ey + r), 200f, 140f, false, p)
                }
                mood == Mood.SLEEP || blink -> {
                    line(ink, w * 0.025f)
                    cv.drawLine(cx - r, ey, cx + r, ey, p)
                }
                else -> {
                    fill(ink); cv.drawCircle(cx, ey, r, p)
                    fill(0xFFFFFFFF.toInt()); cv.drawCircle(cx - r * 0.3f, ey - r * 0.3f, r * 0.35f, p)
                }
            }
        }

        // mouth
        if (mood == Mood.HAPPY) {
            fill(ink); cv.drawOval(RectF(ex - w * 0.05f, h * 0.53f, ex + w * 0.05f, h * 0.62f), p)
        } else {
            line(ink, w * 0.02f)
            cv.drawArc(RectF(ex - w * 0.07f, h * 0.5f, ex + w * 0.07f, h * 0.6f), 20f, 140f, false, p)
        }
        cv.restore()

        // extras: hearts / zzz
        p.style = Paint.Style.FILL
        p.textSize = h * 0.22f
        if (mood == Mood.HAPPY) {
            p.color = 0xFFFF4D6D.toInt(); cv.drawText("♥", w * 0.74f, h * 0.2f - hop * 0.3f, p)
        } else if (mood == Mood.SLEEP) {
            val a = ((sin(t * 0.1f) + 1f) * 0.5f * 200 + 55).toInt()
            p.color = (a shl 24) or 0x3366CC
            cv.drawText("z", w * 0.72f, h * 0.22f, p)
            p.textSize = h * 0.15f
            cv.drawText("z", w * 0.84f, h * 0.1f, p)
        }
    }
}
