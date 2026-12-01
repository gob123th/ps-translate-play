package com.ozkan.altyazi.ocr

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.ozkan.altyazi.core.DialogueFilter
import com.ozkan.altyazi.core.LineOrder
import java.io.Closeable
import java.util.concurrent.TimeUnit

/** Raw OCR output: line text joined in reading order, plus ML Kit's mean line confidence. */
data class OcrRead(val text: String, val confidence: Float?)

/**
 * On-device OCR with the model bundled in the APK.
 * Lines noticeably smaller than the subtitle text (HUD labels, button hints) are dropped.
 */
class SubtitleOcr : Closeable {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    /** PSTranslatePlay: keep only lines that read like spoken dialogue (setting, on by default). */
    @Volatile var dialogueOnly: Boolean = true

    /** Runs synchronously on the analysis thread so CameraX's keep-only-latest strategy provides back-pressure. */
    fun readBlocking(bitmap: Bitmap): OcrRead {
        val result = Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)), 2, TimeUnit.SECONDS)
        return extract(result)
    }

    private fun extract(result: Text): OcrRead {
        val indexed = result.textBlocks.flatMapIndexed { b, block -> block.lines.map { b to it } }
            .filter { (_, line) -> line.boundingBox != null && line.text.isNotBlank() }
        val all = indexed.map { it.second }
        // Licence plates, prices, clocks and one-word signs are not dialogue (PSTranslatePlay).
        // Paragraphs are judged whole, so wrapped subtitles keep their second line.
        val keep = DialogueFilter.keep(all.map { it.text }, dialogueOnly, indexed.map { it.first })
        // A wrapped subtitle line that ML Kit put in a block of its own: same text size, right above or
        // below a kept line and overlapping it sideways, so it belongs to that sentence.
        val keepLine = keep.toMutableList()
        var grew = true
        while (grew) {
            grew = false
            for (i in all.indices) {
                if (keepLine[i] || DialogueFilter.isNoise(all[i].text)) continue
                val box = all[i].boundingBox!!
                val near = all.indices.any { j ->
                    if (!keepLine[j]) return@any false
                    val other = all[j].boundingBox!!
                    val h = maxOf(box.height(), other.height()).toFloat()
                    val similar = minOf(box.height(), other.height()) >= h * 0.75f
                    val gap = maxOf(box.top - other.bottom, other.top - box.bottom)
                    val overlaps = box.left < other.right && other.left < box.right
                    similar && gap <= h * 0.9f && overlaps
                }
                if (near) { keepLine[i] = true; grew = true }
            }
        }
        val lines = all.filterIndexed { i, _ -> keepLine[i] }
        if (lines.isEmpty()) return OcrRead("", null)

        val tallest = lines.maxOf { it.boundingBox!!.height() }
        val candidates = lines.filter { it.boundingBox!!.height() >= tallest * 0.55f }
        val order = LineOrder.order(
            candidates.map { line ->
                val box = line.boundingBox!!
                LineOrder.Box(box.exactCenterY(), box.height().toFloat(), box.left.toFloat())
            }
        )
        val kept = order.map { candidates[it] }

        val confidence = kept.map { it.confidence }.filter { it > 0f }.takeIf { it.isNotEmpty() }?.average()?.toFloat()
        return OcrRead(kept.joinToString(" ") { it.text }, confidence)
    }

    override fun close() = recognizer.close()
}
