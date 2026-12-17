package udgu.dev.nerei.session

import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

internal object SessionOcr {
    private fun run(dir: File, vararg args: String) {
        val proc = ProcessBuilder(*args).directory(dir)
            .redirectError(File(dir, "error")).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        try {
            check(proc.waitFor(30, TimeUnit.SECONDS) && proc.exitValue() == 0) {
                args.first() + ": " + File(dir, "error").readText().take(200)
            }
        } finally {
            if (proc.isAlive) proc.destroyForcibly()
        }
    }

    private fun scan(file: File): Scan = file.inputStream().buffered().use { input ->
        fun line() = buildString {
            while (true) {
                val b = input.read()
                check(b >= 0 && length < 128)
                if (b == 10) break
                append(b.toChar())
            }
        }
        check(line() == "P5")
        val (w, h) = line().split(" ").map { it.toInt() }
        check(line() == "255" && w in 300..2752 && h in 300..2752)
        val pixels = input.readNBytes(w * h)
        check(pixels.size == w * h)
        SessionTable.deskew(Scan(w, h, pixels))
    }

    private fun recognize(dir: File, page: Scan, cell: ScanCell, line: Boolean): String {
        val width = cell.width + 24
        val height = cell.height + 24
        val pixels = ByteArray(width * height) { -1 }
        for (row in 0 until cell.height) {
            val from = (cell.y + row) * page.width + cell.x
            page.gray.copyInto(pixels, (row + 12) * width + 12, from, from + cell.width)
        }
        File(dir,"cell.pgm").outputStream().use {
            it.write("P5\n$width $height\n255\n".toByteArray())
            it.write(pixels)
        }
        run(dir,"tesseract","cell.pgm","result","-l","rus","--oem","1","--psm",if(line) "7" else "6")
        return File(dir,"result.txt").readText()
    }

    fun read(pdf: File): Map<String,List<SessionEntry>> {
        val dir = Files.createTempDirectory("udsu-session-").toFile()
        try {
            run(dir,"pdftoppm","-gray","-scale-to","2750","-l","17",pdf.absolutePath,"page")
            val pages = dir.listFiles()!!.filter { it.extension=="pgm" }.sortedBy { it.name }
            check(pages.size in 1..16)
            val groups = mutableMapOf<String,List<SessionEntry>>()
            for (file in pages) {
                val page = scan(file)
                val found = SessionTable.read(page) { cell, line -> recognize(dir,page,cell,line) }
                for ((group, rows) in found) groups[group] = (groups[group].orEmpty()+rows).distinct()
            }
            return groups
        } finally {
            dir.deleteRecursively()
        }
    }
}
