package com.venice.pkgmerger

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

/**
 * Lightweight, procedural 2D action scene. It is intentionally Full-only:
 * no game universe animation code or assets are compiled into the Lite flavor.
 */
class UniverseActionOverlay(context: Context, private val themeKey: () -> String) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val start = SystemClock.uptimeMillis()
    private val density = resources.displayMetrics.density
    private fun d(v: Float) = v * density

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        when (themeKey()) {
            "FORTNITE" -> drawFortnite(canvas, w, h)
            "GOW" -> drawNordicWarrior(canvas, w, h)
        }
        postInvalidateDelayed(40)
    }

    private fun stroke(color: Int, width: Float = 3f) {
        p.color = color
        p.style = Paint.Style.STROKE
        p.strokeWidth = d(width)
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
    }

    private fun fill(color: Int) {
        p.color = color
        p.style = Paint.Style.FILL
    }

    private fun line(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, color: Int, sw: Float = 3f) {
        stroke(color, sw)
        c.drawLine(x1, y1, x2, y2, p)
    }

    private fun drawTree(c: Canvas, x: Float, ground: Float, scale: Float) {
        val dark = Color.argb(190, 12, 42, 38)
        fill(dark)
        c.drawRect(x - d(2f) * scale, ground - d(24f) * scale, x + d(2f) * scale, ground, p)
        for (i in 0..2) {
            val top = ground - d((32f + i * 12f) * scale)
            val half = d((13f - i * 2f) * scale)
            val path = android.graphics.Path().apply {
                moveTo(x, top)
                lineTo(x - half, top + d(20f) * scale)
                lineTo(x + half, top + d(20f) * scale)
                close()
            }
            c.drawPath(path, p)
        }
    }

    private fun drawFighter(c: Canvas, x: Float, ground: Float, scale: Float, phase: Float, color: Int, winner: Boolean) {
        val bob = d(3f) * sin(phase * Math.PI * 2).toFloat()
        val cx = x
        val headY = ground - d(54f) * scale + bob
        val torsoY = ground - d(42f) * scale + bob
        val hipY = ground - d(20f) * scale + bob
        fill(color)
        c.drawCircle(cx, headY, d(7f) * scale, p)
        stroke(color, 7f * scale)
        c.drawLine(cx, torsoY, cx, hipY, p)
        if (winner) {
            c.drawLine(cx, torsoY + d(2f) * scale, cx - d(17f) * scale, torsoY - d(17f) * scale, p)
            c.drawLine(cx, torsoY + d(2f) * scale, cx + d(17f) * scale, torsoY - d(17f) * scale, p)
            line(c, cx - d(17f) * scale, torsoY - d(17f) * scale, cx - d(21f) * scale, torsoY - d(27f) * scale, color, 3f)
            line(c, cx + d(17f) * scale, torsoY - d(17f) * scale, cx + d(21f) * scale, torsoY - d(27f) * scale, color, 3f)
        } else {
            val swing = sin(phase * Math.PI * 2).toFloat() * d(10f) * scale
            line(c, cx, torsoY + d(3f) * scale, cx + d(15f) * scale, torsoY + d(13f) * scale + swing, color, 6f * scale)
            line(c, cx, torsoY + d(3f) * scale, cx - d(13f) * scale, torsoY + d(11f) * scale - swing, color, 6f * scale)
        }
        line(c, cx, hipY, cx - d(10f) * scale, ground + bob, color, 6f * scale)
        line(c, cx, hipY, cx + d(10f) * scale, ground + bob, color, 6f * scale)
    }

    private fun drawFortnite(c: Canvas, w: Float, h: Float) {
        val elapsed = ((SystemClock.uptimeMillis() - start) % 22000L) / 22000f
        val ground = h * 0.84f
        // Layered tree line gives the existing video more depth without replacing it.
        for (i in 0..8) {
            val x = w * (i / 8f) + d(if (i % 2 == 0) 7f else -9f)
            drawTree(c, x, ground + d(8f), 0.7f + (i % 3) * 0.12f)
        }
        val leftX = w * 0.34f
        val rightX = w * 0.68f
        val build = ((elapsed - 0.20f) / 0.38f).coerceIn(0f, 1f)
        if (elapsed in 0.20f..0.58f || elapsed > 0.88f) {
            val wallW = w * 0.18f * build.coerceAtLeast(0.35f)
            val wallH = h * 0.18f * build.coerceAtLeast(0.35f)
            val left = w * 0.41f
            val top = ground - wallH
            stroke(Color.argb(210, 115, 222, 255), 2f)
            c.drawRect(RectF(left, top, left + wallW, ground), p)
            c.drawLine(left, top + wallH / 2f, left + wallW, top + wallH / 2f, p)
            c.drawLine(left + wallW / 2f, top, left + wallW / 2f, ground, p)
            // Building panels appear one by one.
            for (j in 0..2) if (build > j / 3f) {
                line(c, left + wallW * (j / 3f), top, left + wallW * (j / 3f), ground, Color.argb(210, 255, 255, 255), 1f)
            }
        }
        val fighting = elapsed > 0.58f && elapsed < 0.88f
        val winner = elapsed >= 0.88f
        val move = if (fighting) sin(elapsed * 55f) * d(18f) else 0f
        drawFighter(c, leftX + move, ground, 1.05f, elapsed * 3f, Color.rgb(255, 205, 74), winner)
        drawFighter(c, rightX - move, ground, 1.05f, elapsed * 3f + 0.5f, Color.rgb(79, 205, 255), false)
        if (fighting) {
            fill(Color.argb(230, 255, 235, 120))
            c.drawCircle((leftX + rightX) / 2f, ground - d(46f), d(5f + 3f * sin(elapsed * 90f)), p)
        }
        if (winner) {
            fill(Color.argb(220, 255, 210, 65))
            c.drawCircle(leftX, ground - d(92f), d(8f), p)
            line(c, leftX, ground - d(82f), leftX, ground - d(72f), Color.YELLOW, 3f)
        }
        p.style = Paint.Style.FILL
    }

    private fun drawNordicWarrior(c: Canvas, w: Float, h: Float) {
        val t = ((SystemClock.uptimeMillis() - start) % 9000L) / 9000f
        val ground = h * 0.86f
        // Wind-driven snow motes.
        for (i in 0..22) {
            val seed = i * 37f
            val x = ((seed + t * w * (0.25f + (i % 4) * 0.08f)) % w)
            val y = ((seed * 1.7f + t * h * (0.4f + (i % 3) * 0.1f)) % (h * 0.72f))
            fill(Color.argb(95 + (i % 4) * 25, 225, 240, 248))
            c.drawCircle(x, y, d(1.2f + (i % 3)), p)
        }
        // A broad, readable warrior silhouette with a red body marking and a moving axe.
        val x = w * 0.70f
        val bob = d(2f) * sin(t * Math.PI * 2).toFloat()
        val headY = ground - d(68f) + bob
        fill(Color.rgb(190, 190, 184))
        c.drawCircle(x, headY, d(9f), p)
        fill(Color.rgb(38, 42, 45))
        c.drawRoundRect(RectF(x - d(13f), headY + d(9f), x + d(13f), ground - d(22f)), d(8f), d(8f), p)
        // Red shoulder/body stripe, kept subtle against the moving footage.
        stroke(Color.rgb(165, 48, 42), 4f)
        c.drawLine(x - d(10f), headY + d(14f), x + d(8f), ground - d(35f), p)
        line(c, x - d(5f), ground - d(23f), x - d(16f), ground, Color.DKGRAY, 7f)
        line(c, x + d(5f), ground - d(23f), x + d(15f), ground, Color.DKGRAY, 7f)
        val swing = sin(t * Math.PI * 2).toFloat() * 48f
        c.save()
        c.rotate(swing, x + d(12f), headY + d(22f))
        line(c, x + d(7f), headY + d(23f), x + d(48f), headY - d(8f), Color.rgb(190, 205, 210), 5f)
        stroke(Color.rgb(220, 229, 232), 5f)
        c.drawLine(x + d(43f), headY - d(12f), x + d(56f), headY - d(2f), p)
        c.drawLine(x + d(43f), headY - d(12f), x + d(38f), headY + d(2f), p)
        c.restore()
        // Impact flash at the end of the swing.
        if (t > 0.45f && t < 0.56f) {
            fill(Color.argb(150, 255, 220, 155))
            c.drawCircle(x + d(56f), headY + d(8f), d(13f), p)
        }
        p.style = Paint.Style.FILL
    }
}

fun createUniverseOverlay(context: Context, themeKey: () -> String): View? =
    UniverseActionOverlay(context, themeKey)
