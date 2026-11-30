package com.phoneuse.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserJsTest {
    @Test
    fun quotesSelectorsAndValuesSafely() {
        val quoted = BrowserJs.quote("a\"b\\c\n")
        assertTrue(quoted.startsWith('"'))
        assertTrue(quoted.contains("\\\""))
        assertTrue(quoted.contains("\\\\"))
        assertTrue(quoted.contains("\\n"))
        val script = BrowserJs.fill("input[name='q']", "hello\"world")
        assertTrue(script.contains("hello\\\"world"))
        assertFalse(script.contains("el.value=hello"))
    }
}
