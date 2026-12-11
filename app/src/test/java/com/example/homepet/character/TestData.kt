package com.example.homepet.character

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Generates original, generic test characters in code (no binary assets needed). */
object TestData {
    const val LOTTIE = """{"v":"5.7.0","fr":30,"ip":0,"op":60,"w":100,"h":100,"layers":[]}"""

    fun png(w: Int = 8, h: Int = 8): ByteArray {
        val o = ByteArrayOutputStream()
        val d = DataOutputStream(o)
        d.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        d.writeInt(13); d.writeBytes("IHDR"); d.writeInt(w); d.writeInt(h)
        d.write(byteArrayOf(8, 6, 0, 0, 0)); d.writeInt(0)
        return o.toByteArray()
    }

    fun zip(files: Map<String, ByteArray>): ByteArray {
        val bo = ByteArrayOutputStream()
        ZipOutputStream(bo).use { z -> for ((n, b) in files) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
        return bo.toByteArray()
    }

    class Pkg(val id: String) {
        val files = LinkedHashMap<String, ByteArray>()
        private val anims = ArrayList<String>()
        var default: String? = null
        val maps = LinkedHashMap<String, String>()

        fun seq(aid: String, n: Int, loop: Boolean = true): Pkg {
            val fr = (1..n).map { "animations/$aid/frame_%03d.png".format(it) }
            fr.forEach { files[it] = png() }
            anims += """{"id":"$aid","name":"${aid.uppercase()}","format":"png","type":"sequence","frames":[${fr.joinToString(",") { "\"$it\"" }}],"fps":12,"loop":$loop}"""
            return this
        }
        fun sheet(aid: String): Pkg {
            files["animations/$aid.png"] = png(32, 16)
            anims += """{"id":"$aid","name":"${aid.uppercase()}","format":"png","type":"spritesheet","sheet":{"file":"animations/$aid.png","frameWidth":8,"frameHeight":8,"rows":2,"columns":4,"frameCount":8},"fps":10,"loop":true}"""
            return this
        }
        fun lottie(aid: String, loop: Boolean = false): Pkg {
            files["animations/$aid.json"] = LOTTIE.toByteArray()
            anims += """{"id":"$aid","name":"${aid.uppercase()}","format":"lottie","file":"animations/$aid.json","loop":$loop,"speed":1.0}"""
            return this
        }
        fun manifest(): String {
            val def = default?.let { "\"defaultAnimation\":\"$it\"," } ?: ""
            val mp = maps.entries.joinToString(",") { "\"${it.key}\":\"${it.value}\"" }
            return """{"schemaVersion":1,"character":{"id":"$id","name":"Test $id","preview":"preview.png"},$def"animations":[${anims.joinToString(",")}],"behaviorMappings":{$mp}}"""
        }
        fun build(): Map<String, ByteArray> =
            LinkedHashMap(files).also { it["character.json"] = manifest().toByteArray(); it["preview.png"] = png() }
        fun zip() = zip(build())
    }

    /** 5 animations (PNG sequence x3, sprite sheet, Lottie), no "idle", no default. */
    fun five() = Pkg("five").seq("a", 3).seq("b", 2).seq("c", 4, false).sheet("d").lottie("e")
    /** 3 animations with a default and a tap mapping. */
    fun three() = Pkg("three").seq("calm", 3).seq("wave", 2, false).seq("sleep", 2).also { it.default = "calm"; it.maps["ON_TAP"] = "wave" }
}
