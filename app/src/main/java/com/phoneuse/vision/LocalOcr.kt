package com.phoneuse.vision

import android.graphics.BitmapFactory
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Offline on-device OCR backed by ML Kit's bundled Latin text recognizer. */
object LocalOcr {
    private const val MAX_IMAGE_BYTES = 12 * 1024 * 1024
    private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "bmp")

    fun validateImageFile(file: File) {
        require(file.isFile) { "image file not found: ${file.path}" }
        require(file.extension.lowercase() in IMAGE_EXTENSIONS) { "supported image extensions: ${IMAGE_EXTENSIONS.joinToString()}" }
        require(file.length() in 1..MAX_IMAGE_BYTES) { "image is empty or larger than ${MAX_IMAGE_BYTES / 1024 / 1024} MiB" }
    }

    suspend fun recognize(file: File, maxChars: Int = 12_000): String = withContext(Dispatchers.IO) {
        validateImageFile(file)
        val bitmap = BitmapFactory.decodeFile(file.absolutePath)
            ?: throw IllegalArgumentException("image could not be decoded")
        val image = InputImage.fromBitmap(bitmap, 0)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val result = Tasks.await(recognizer.process(image))
            val blocks = result.textBlocks.map { block ->
                "- " + block.text.replace("\n", " / ")
            }
            buildString {
                append("OCR engine: ML Kit on-device Latin text recognition (offline).\n")
                append("image=").append(file.absolutePath).append('\n')
                append("text_length=").append(result.text.length).append('\n')
                if (result.text.isBlank()) {
                    append("No text detected.")
                } else {
                    append("\n# Text\n").append(result.text.take(maxChars))
                    if (result.text.length > maxChars) append("\n...[truncated]")
                    append("\n\n# Blocks\n")
                    blocks.take(80).forEach { append(it).append('\n') }
                }
            }
        } finally {
            recognizer.close()
        }
    }
}
