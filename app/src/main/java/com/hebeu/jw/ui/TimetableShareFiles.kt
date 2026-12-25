package com.hebeu.jw.ui

import java.io.File
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption

/** Immutable, anonymous snapshots: a still-authorized URI must never point to a later user's export. */
internal object TimetableShareFiles {
    enum class Format(val suffix: String) { WEEK(".png"), CALENDAR(".ics") }
    private const val FOLDER = "exports/timetable-shares"
    internal const val RETENTION_MS = 48L * 60 * 60 * 1000
    private val owned = Regex("""share-[0-9A-Za-z_-]+\.(?:png|ics)""")

    fun create(cache: File, format: Format, write: (OutputStream) -> Unit): File {
        val dir = File(cache, FOLDER)
        check(dir.isDirectory || dir.mkdirs() || dir.isDirectory) { "Cannot create export directory" }
        prune(cache)
        val file = File.createTempFile("share-", format.suffix, dir)
        try {
            file.outputStream().buffered().use(write)
            check(file.length() > 0L) { "Empty export" }
            return file
        } catch (error: Throwable) {
            file.delete() // The file has never been shared.
            throw error
        }
    }

    /** Only our snapshots (including v10's two legacy filenames); never clear other export users. */
    fun prune(cache: File, now: Long = System.currentTimeMillis()) {
        fun expired(file: File): Boolean = Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS) &&
            file.lastModified() in 1L..(now - RETENTION_MS)
        val dir = File(cache, FOLDER)
        dir.listFiles()?.forEach { if (owned.matches(it.name) && expired(it)) it.delete() }
        listOf("exports/week.png", "exports/timetable.ics").forEach {
            val legacy = File(cache, it)
            if (expired(legacy)) legacy.delete()
        }
    }
}
