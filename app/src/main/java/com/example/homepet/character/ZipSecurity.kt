package com.example.homepet.character

import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/** Safe extraction: no Zip Slip, no absolute paths, size and file-count limits. Nothing is ever executed. */
object ZipSecurity {
    const val MAX_ENTRIES = 2000
    const val MAX_TOTAL_BYTES = 100L * 1024 * 1024
    const val MAX_ENTRY_BYTES = 25L * 1024 * 1024

    class ZipRejected(msg: String) : Exception(msg)

    fun safeResolve(root: File, entryName: String): File? {
        if (entryName.isEmpty() || entryName.startsWith("/") || entryName.contains('\\') || entryName.contains('\u0000')) return null
        if (Regex("^[A-Za-z]:").containsMatchIn(entryName)) return null
        if (entryName.split('/').any { it == ".." }) return null
        val out = File(root, entryName)
        val rootPath = root.canonicalPath
        val outPath = out.canonicalPath
        return if (outPath == rootPath || outPath.startsWith(rootPath + File.separator)) out else null
    }

    fun extract(input: InputStream, dest: File) {
        dest.mkdirs()
        var entries = 0
        var total = 0L
        ZipInputStream(BufferedInputStream(input)).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                if (++entries > MAX_ENTRIES) throw ZipRejected("Too many files in archive (max $MAX_ENTRIES)")
                val name = e.name
                if (name.startsWith("__MACOSX/") || name.endsWith(".DS_Store")) { zis.closeEntry(); continue }
                val out = safeResolve(dest, name) ?: throw ZipRejected("Unsafe path in archive: $name")
                if (e.isDirectory) { out.mkdirs(); continue }
                out.parentFile?.mkdirs()
                var size = 0L
                FileOutputStream(out).use { fos ->
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = zis.read(buf)
                        if (n < 0) break
                        size += n; total += n
                        if (size > MAX_ENTRY_BYTES || total > MAX_TOTAL_BYTES) throw ZipRejected("Archive is too large")
                        fos.write(buf, 0, n)
                    }
                }
            }
        }
    }
}
