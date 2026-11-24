package com.trnzdeus.reed.archive

/**
 * An [ArchiveCursor] on libarchive (Step 49): opens the archive by its path. Only used in the ":archive" helper process.
 * libarchive's errors become [ArchiveProblem]s from its own error text (it has no codes for "encrypted" or "split").
 */
internal class NativeCursor(path: String) : ArchiveCursor {
    private var handle: Long
    private var index = -1

    init {
        val status = IntArray(1)
        handle = NativeArchive.open(path, status)
        if (handle == 0L) throw ArchiveException(ArchiveProblem.DAMAGED, "libarchive couldn't start")
        if (status[0] != NativeArchive.OK && status[0] != NativeArchive.WARN) {
            val error = errorText()
            close()
            throw ArchiveException(problemOf(error, opening = true), error)
        }
    }

    override fun next(): ArchiveEntry? {
        val r = NativeArchive.next(handle)
        if (r == NativeArchive.EOF) return null
        if (r != NativeArchive.OK && r != NativeArchive.WARN) fail()
        index++
        val name = NativeArchive.entryName(handle)?.let { String(it, Charsets.UTF_8) }.orEmpty()
        val kind = when (NativeArchive.entryKind(handle)) {
            0 -> ArchiveEntry.Kind.FILE
            1 -> ArchiveEntry.Kind.FOLDER
            else -> ArchiveEntry.Kind.OTHER
        }
        val encrypted = NativeArchive.entryEncrypted(handle) || NativeArchive.hasEncrypted(handle) == 1
        return ArchiveEntry(index, name, NativeArchive.entrySize(handle), kind, encrypted)
    }

    override fun read(buf: ByteArray): Int {
        val n = NativeArchive.read(handle, buf)
        if (n == 0) return -1
        if (n < 0) {
            if (n == NativeArchive.WARN || n == NativeArchive.RETRY) return 0
            fail()
        }
        return n
    }

    override fun close() {
        if (handle != 0L) NativeArchive.close(handle)
        handle = 0L
    }

    private fun errorText(): String = NativeArchive.error(handle)?.let { String(it, Charsets.UTF_8) } ?: "unknown error"

    private fun fail(): Nothing {
        val error = errorText()
        throw ArchiveException(problemOf(error, opening = false), error)
    }

    companion object {
        /** libarchive's error text → the problem the user is told about. */
        fun problemOf(error: String, opening: Boolean): ArchiveProblem {
            val e = error.lowercase()
            return when {
                "passphrase" in e || "encrypt" in e || "password" in e -> ArchiveProblem.PROTECTED
                "multivolume" in e || "multi-volume" in e || "volume" in e -> ArchiveProblem.SPLIT
                "unrecognized archive format" in e -> ArchiveProblem.NOT_AN_ARCHIVE
                else -> ArchiveProblem.DAMAGED
            }
        }

        fun version(): String = NativeArchive.version()
    }
}
