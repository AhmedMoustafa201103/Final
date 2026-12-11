package com.example.homepet

import android.content.Context
import android.graphics.Color
import org.json.JSONObject
import java.io.File

class Shape(val type: String, val color: Int, val anim: String, val j: JSONObject)

class Face(
    val eyeX: Float, val eyeY: Float, val eyeGap: Float, val eyeR: Float, val eyeColor: Int,
    val mouthY: Float, val mouthW: Float, val mouthColor: Int, val cheekColor: Int?
)

class PetTheme(
    val name: String, val sizeDp: Float, val footY: Float,
    val shapes: List<Shape>, val face: Face
) {
    companion object {
        fun parse(text: String): PetTheme {
            val o = JSONObject(text)
            val arr = o.getJSONArray("shapes")
            require(arr.length() > 0) { "\"shapes\" is empty" }
            val shapes = (0 until arr.length()).map {
                val s = arr.getJSONObject(it)
                Shape(s.getString("type"), Color.parseColor(s.getString("color")), s.optString("anim", "none"), s)
            }
            val f = o.getJSONObject("face")
            val eye = Color.parseColor(f.optString("eye_color", "#3B2A1E"))
            val mouth = f.optString("mouth_color", "").let { if (it.isEmpty()) eye else Color.parseColor(it) }
            val cheek = if (f.has("cheek_color")) Color.parseColor(f.getString("cheek_color")) else null
            val face = Face(
                f.optDouble("eye_x", 54.0).toFloat(), f.optDouble("eye_y", 45.0).toFloat(),
                f.optDouble("eye_gap", 16.0).toFloat(), f.optDouble("eye_r", 5.5).toFloat(), eye,
                f.optDouble("mouth_y", 55.0).toFloat(), f.optDouble("mouth_w", 14.0).toFloat(), mouth, cheek
            )
            return PetTheme(
                o.optString("name", "Unnamed"),
                o.optDouble("size_dp", 110.0).toFloat().coerceIn(48f, 300f),
                o.optDouble("foot_y", 96.0).toFloat().coerceIn(50f, 100f),
                shapes, face
            )
        }

        fun load(ctx: Context): PetTheme {
            try {
                val f = File(ctx.filesDir, "theme.json")
                if (f.exists()) return parse(f.readText())
            } catch (_: Exception) {}
            return parse(ctx.assets.open("default_theme.json").bufferedReader().use { it.readText() })
        }
    }
}
