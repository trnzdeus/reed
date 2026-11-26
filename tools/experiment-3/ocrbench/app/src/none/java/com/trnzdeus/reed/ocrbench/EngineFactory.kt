package com.trnzdeus.reed.ocrbench

import android.content.Context
import android.graphics.Bitmap

/** The size baseline: no engine (it reads nothing). */
fun makeEngine(context: Context): Engine = object : Engine {
    override val name = "none"
    override fun load() {}
    override fun read(bitmap: Bitmap): List<Line> = emptyList()
}
