package com.phoneuse.vision

import java.io.File
import org.junit.Assert.assertThrows
import org.junit.Test

class LocalOcrValidationTest {
    @Test
    fun rejectsMissingAndUnsupportedImages() {
        assertThrows(IllegalArgumentException::class.java) {
            LocalOcr.validateImageFile(File("/definitely/missing.png"))
        }
        val txt = File.createTempFile("ocr", ".txt")
        txt.writeText("not an image")
        assertThrows(IllegalArgumentException::class.java) {
            LocalOcr.validateImageFile(txt)
        }
        txt.delete()
    }
}
