package com.floatingai.app

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

data class OcrLine(val text: String, val rect: Rect)

object OcrHelper {

    fun recognize(bitmap: Bitmap, onDone: (Result<List<OcrLine>>) -> Unit) {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { visionText ->
                val lines = mutableListOf<OcrLine>()
                for (block in visionText.textBlocks) {
                    for (line in block.lines) {
                        val box = line.boundingBox ?: continue
                        lines.add(OcrLine(line.text, box))
                    }
                }
                lines.sortWith(compareBy({ it.rect.top }, { it.rect.left }))
                onDone(Result.success(lines))
            }
            .addOnFailureListener { e ->
                onDone(Result.failure(e))
            }
    }

    private fun norm(s: String): String = s.lowercase().filter { it.isLetterOrDigit() }

    /** Cari baris layar yang merupakan opsi [letter] (A/B/C/D/E). */
    fun findOption(lines: List<OcrLine>, letter: String, answerText: String): OcrLine? {
        val l = letter.uppercase()

        // 1) Baris yang diawali "B." / "B)" / "(B" / "B:"
        val withMark = Regex("^\\s*[(\\[]?$l[)\\].:]", RegexOption.IGNORE_CASE)
        val byMark = lines.filter { withMark.containsMatchIn(it.text) }
        if (byMark.isNotEmpty()) return byMark.last()

        // 2) Baris yang memuat isi opsi
        val target = norm(answerText)
        if (target.length >= 2) {
            val byText = lines.filter { norm(it.text).contains(target) }
            if (byText.isNotEmpty()) return byText.last()
        }

        // 3) Baris yang hanya berisi huruf opsi
        val alone = Regex("^\\s*[(\\[]?$l[)\\]]?\\s*$", RegexOption.IGNORE_CASE)
        val byAlone = lines.filter { alone.containsMatchIn(it.text) }
        return byAlone.lastOrNull()
    }
}
