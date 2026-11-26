package com.trnzdeus.reed.ocrbench

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

/** A: ML Kit text recognition v2, Latin model bundled in the app. Its own order: blocks, then their lines. */
fun makeEngine(context: Context): Engine = object : Engine {
    override val name = "mlkit"
    private lateinit var rec: TextRecognizer

    override fun load() {
        rec = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        // the model loads on first use: one tiny picture so the load is timed here, not in the first real picture
        Tasks.await(rec.process(InputImage.fromBitmap(Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888), 0)))
    }

    override fun read(bitmap: Bitmap): List<Line> {
        val t = Tasks.await(rec.process(InputImage.fromBitmap(bitmap, 0)))
        return t.textBlocks.flatMap { b -> b.lines.map { l ->
            Line(l.text, box(l.boundingBox), l.confidence, l.elements.map { Word(it.text, box(it.boundingBox)) })
        } }
    }

    private fun box(r: Rect?) = if (r == null) Box(0f, 0f, 0f, 0f) else Box(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat())
}
