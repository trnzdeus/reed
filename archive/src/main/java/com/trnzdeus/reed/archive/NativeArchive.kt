package com.trnzdeus.reed.archive

/**
 * libarchive through reed_archive_jni.c (Step 49). Only the ":archive" helper process calls this ([ArchiveService]).
 * A handle is one archive opened by its path and read front to back.
 */
internal object NativeArchive {
    init {
        System.loadLibrary("reedarchive")
    }

    @JvmStatic external fun open(path: String, status: IntArray): Long
    @JvmStatic external fun next(handle: Long): Int
    @JvmStatic external fun entryName(handle: Long): ByteArray?
    @JvmStatic external fun entrySize(handle: Long): Long
    @JvmStatic external fun entryKind(handle: Long): Int
    @JvmStatic external fun entryEncrypted(handle: Long): Boolean
    @JvmStatic external fun hasEncrypted(handle: Long): Int
    @JvmStatic external fun read(handle: Long, buf: ByteArray): Int
    @JvmStatic external fun error(handle: Long): ByteArray?
    @JvmStatic external fun format(handle: Long): Int
    @JvmStatic external fun version(): String
    @JvmStatic external fun close(handle: Long)

    // libarchive's result codes
    const val OK = 0
    const val EOF = 1
    const val RETRY = -10
    const val WARN = -20
    const val FAILED = -25
    const val FATAL = -30
}
