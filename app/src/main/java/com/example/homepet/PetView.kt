package com.example.homepet

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import com.example.homepet.character.CharacterController
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.sin

private fun JSONObject.f(k: String, d: Float = 0f) = optDouble(k, d.toDouble()).toFloat()

/** Draws whatever character the theme file describes (100x100 design space, facing right). */
class PetView(context: Context) : View(context) {
    enum class Mood { IDLE, WALK, SLEEP, HAPPY, DRAGGED, AIR }

    var mood = Mood.IDLE
    var facing = 1
    var t = 0f
    var theme: PetTheme? = null
    var character: CharacterController? = null   // imported character; falls back to the vector theme

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    private fun fill(c: Int) { p.style = Paint.Style.FILL; p.color = c }
    private fun line(c: Int, w: Float) {
        p.style = Paint.Style.STROKE; p.color = c; p.strokeWidth = w; p.strokeCap = Paint.Cap.ROUND
    }

    override fun onDraw(cv: Canvas) {
        val cc = character
        if (cc != null && cc.canDraw) {
            cv.save(); cv.scale(facing.toFloat(), 1f, width / 2f, 0f)
            cc.draw(cv, width.toFloat(), height.toFloat())
            cv.restore(); return
        }
        val th = theme ?: return
        val s = width / 100f
        val bob = when (mood) {
            Mood.WALK -> abs(sin(t * 0.45f)) * 4f
            Mood.SLEEP -> sin(t * 0.08f)
            Mood.AIR, Mood.HAPPY, Mood.DRAGGED -> 0f
            else -> sin(t * 0.12f) * 1.2f
        }
        cv.save()
        cv.scale(facing.toFloat(), 1f, width / 2f, 0f)
        cv.translate(0f, -bob * s)
        for (sh in th.shapes) drawShape(cv, sh, s)
        drawFace(cv, th.face, s)
        cv.restore()

        p.style = Paint.Style.FILL
        p.textSize = height * 0.22f
        if (mood == Mood.HAPPY) {
            p.color = 0xFFFF4D6D.toInt(); cv.drawText("♥", width * 0.74f, height * 0.2f, p)
        } else if (mood == Mood.SLEEP) {
            val a = ((sin(t * 0.1f) + 1f) * 0.5f * 200 + 55).toInt()
            p.color = (a shl 24) or 0x3366CC
            cv.drawText("z", width * 0.72f, height * 0.22f, p)
            p.textSize = height * 0.15f
            cv.drawText("z", width * 0.84f, height * 0.1f, p)
        }
    }

    private fun drawShape(cv: Canvas, sh: Shape, s: Float) {
        val j = sh.j
        val walking = mood == Mood.WALK
        val dx = when (sh.anim) {
            "step_a" -> if (walking) sin(t * 0.45f) * 4f else 0f
            "step_b" -> if (walking) -sin(t * 0.45f) * 4f else 0f
            "wag" -> sin(t * 0.3f) * 6f
            else -> 0f
        }
        when (sh.type) {
            "oval", "rect" -> {
                val x = j.f("x"); val y = j.f("y"); val w = j.f("w"); val h = j.f("h")
                val r = RectF((x + dx) * s, y * s, (x + dx + w) * s, (y + h) * s)
                fill(sh.color)
                if (sh.type == "oval") cv.drawOval(r, p)
                else { val rr = j.f("r") * s; cv.drawRoundRect(r, rr, rr, p) }
            }
            "circle" -> { fill(sh.color); cv.drawCircle((j.f("cx") + dx) * s, j.f("cy") * s, j.f("r") * s, p) }
            "polygon" -> {
                val pts = j.getJSONArray("points")
                path.reset()
                for (i in 0 until pts.length()) {
                    val pt = pts.getJSONArray(i)
                    val X = (pt.getDouble(0).toFloat() + dx) * s
                    val Y = pt.getDouble(1).toFloat() * s
                    if (i == 0) path.moveTo(X, Y) else path.lineTo(X, Y)
                }
                path.close()
                fill(sh.color); cv.drawPath(path, p)
            }
            "line" -> {
                line(sh.color, j.f("width", 4f) * s)
                cv.drawLine(j.f("x1") * s, j.f("y1") * s, (j.f("x2") + dx) * s, j.f("y2") * s, p)
            }
        }
    }

    private fun drawFace(cv: Canvas, f: Face, s: Float) {
        f.cheekColor?.let {
            fill(it)
            cv.drawCircle((f.eyeX - f.eyeGap * 1.4f) * s, (f.eyeY + 10f) * s, 6f * s, p)
            cv.drawCircle((f.eyeX + f.eyeGap * 1.4f) * s, (f.eyeY + 10f) * s, 6f * s, p)
        }
        val blink = (t.toInt() % 100) < 4
        for (side in intArrayOf(-1, 1)) {
            val cx = (f.eyeX + side * f.eyeGap) * s
            val y = f.eyeY * s
            val rr = f.eyeR * s
            when {
                mood == Mood.HAPPY -> {
                    line(f.eyeColor, 2.5f * s)
                    cv.drawArc(RectF(cx - rr, y - rr, cx + rr, y + rr), 200f, 140f, false, p)
                }
                mood == Mood.SLEEP || blink -> {
                    line(f.eyeColor, 2.5f * s)
                    cv.drawLine(cx - rr, y, cx + rr, y, p)
                }
                else -> {
                    fill(f.eyeColor); cv.drawCircle(cx, y, rr, p)
                    fill(Color.WHITE); cv.drawCircle(cx - rr * 0.3f, y - rr * 0.3f, rr * 0.35f, p)
                }
            }
        }
        val mx = f.eyeX * s
        val my = f.mouthY * s
        val mw = f.mouthW * s
        if (mood == Mood.HAPPY) {
            fill(f.mouthColor)
            cv.drawOval(RectF(mx - mw * 0.35f, my - mw * 0.1f, mx + mw * 0.35f, my + mw * 0.6f), p)
        } else {
            line(f.mouthColor, 2f * s)
            cv.drawArc(RectF(mx - mw / 2, my - mw * 0.35f, mx + mw / 2, my + mw * 0.35f), 20f, 140f, false, p)
        }
    }
}
