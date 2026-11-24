package com.trnzdeus.reed.archive

import android.app.Application
import android.content.Context
import android.os.Build
import java.io.File

/** Which process this is (Step 49): Reed itself, or the comic-archive helper (":archive", [ArchiveService]). */
object ArchiveProcess {
    const val SUFFIX = ":archive"

    /** True in the helper process: Reed's Application must then skip its start-up (database, player, workers…). */
    fun isHelper(context: Context): Boolean = name(context)?.endsWith(SUFFIX) == true

    private fun name(context: Context): String? =
        if (Build.VERSION.SDK_INT >= 28) Application.getProcessName()
        else runCatching { File("/proc/self/cmdline").readText().trimEnd('\u0000').substringBefore('\u0000') }.getOrNull()
            ?: context.packageName
}
