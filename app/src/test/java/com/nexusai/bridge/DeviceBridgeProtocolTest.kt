package com.nexusai.bridge

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceBridgeProtocolTest {
    private val key = ByteArray(32) { it.toByte() }

    @Test
    fun validHelloVerifies() {
        val hello = DeviceBridgeProtocol.createHello("desktop-1", "abcdefghabcdefgh", 10_000, listOf("shell", "files"), key)
        assertTrue(DeviceBridgeProtocol.verifyHello(hello, key, 10_500))
    }

    @Test
    fun tamperedCapabilityOrExpiredNonceFails() {
        val hello = DeviceBridgeProtocol.createHello("desktop-1", "abcdefghabcdefgh", 10_000, listOf("shell"), key)
        assertFalse(DeviceBridgeProtocol.verifyHello(hello.copy(capabilities = listOf("shell", "root")), key, 10_500))
        assertFalse(DeviceBridgeProtocol.verifyHello(hello, key, 200_000))
    }
}
