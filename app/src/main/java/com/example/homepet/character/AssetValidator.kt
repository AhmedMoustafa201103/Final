package com.example.homepet.character

import org.json.JSONObject
import java.io.DataInputStream
import java.io.File

/** Pure-Kotlin checks of referenced files (no Android decoding, so it runs in unit tests). */
object AssetValidator {
    private val SIG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
    private const val MAX_PNG_BYTES = 25L * 1024 * 1024
    private const val MAX_LOTTIE_BYTES = 10L * 1024 * 1024
    const val MAX_SHEET_PIXELS = 8_000_000L

    fun pngSize(f: File): Pair<Int, Int>? = try {
        DataInputStream(f.inputStream().buffered()).use { s ->
            val sig = ByteArray(8); s.readFully(sig)
            if (!sig.contentEquals(SIG)) return null
            val len = s.readInt()
            val type = ByteArray(4); s.readFully(type)
            if (len != 13 || String(type, Charsets.US_ASCII) != "IHDR") return null
            Pair(s.readInt(), s.readInt())
        }
    } catch (e: Exception) { null }

    fun checkPng(f: File): String? {
        if (!f.isFile) return "file is missing"
        if (f.length() > MAX_PNG_BYTES) return "file is too large"
        val (w, h) = pngSize(f) ?: return "not a valid PNG"
        if (w <= 0 || h <= 0 || w > 8192 || h > 8192) return "invalid PNG dimensions"
        return null
    }

    fun checkLottie(f: File): String? {
        if (!f.isFile) return "file is missing"
        if (f.length() > MAX_LOTTIE_BYTES) return "file is too large"
        return try {
            val o = JSONObject(f.readText())
            when {
                o.optJSONArray("layers") == null -> "not a Lottie file (no layers)"
                !o.has("fr") || !o.has("ip") || !o.has("op") -> "not a Lottie file (missing fr/ip/op)"
                o.optInt("w") <= 0 || o.optInt("h") <= 0 -> "invalid Lottie size"
                else -> null
            }
        } catch (e: Exception) { "invalid JSON" }
    }

    fun checkAssets(m: CharacterManifest, dir: File): List<String> {
        val e = ArrayList<String>()
        m.preview?.let { p -> checkPng(File(dir, p))?.let { e += "Preview '$p': $it" } }
        m.masterReference?.let { p -> checkPng(File(dir, p))?.let { e += "Master reference '$p': $it" } }
        for (a in m.animations) {
            val w = "Animation '${a.id}'"
            if (a.format == AnimFormat.LOTTIE) {
                checkLottie(File(dir, a.file ?: ""))?.let { e += "$w: $it" }
            } else if (a.type == PngType.SEQUENCE) {
                a.frames.forEach { fr -> checkPng(File(dir, fr))?.let { err -> e += "$w frame '$fr': $err" } }
            } else {
                val s = a.sheet ?: continue
                val f = File(dir, s.file)
                val err = checkPng(f)
                if (err != null) e += "$w sheet: $err"
                else {
                    val (pw, ph) = pngSize(f)!!
                    if (pw < s.columns * s.frameWidth || ph < s.rows * s.frameHeight) e += "$w: sheet image is smaller than rows x columns x frame size"
                    if (pw.toLong() * ph > MAX_SHEET_PIXELS) e += "$w: sheet image is too large"
                }
            }
            if (e.size >= 20) break
        }
        return e.take(20)
    }
}
