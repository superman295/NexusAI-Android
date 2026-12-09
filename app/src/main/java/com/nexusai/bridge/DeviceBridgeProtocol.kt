package com.nexusai.bridge

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Authenticated device-bridge framing for a future real desktop/runtime peer. This object only implements the protocol; it does not invent a desktop service. */
object DeviceBridgeProtocol {
    data class Hello(
        val deviceId: String,
        val nonce: String,
        val timestampMs: Long,
        val capabilities: List<String>,
        val signatureBase64: String,
    ) {
        fun canonicalPayload(): String = canonicalPayload(deviceId, nonce, timestampMs, capabilities)
    }

    fun createHello(deviceId: String, nonce: String, timestampMs: Long, capabilities: List<String>, sharedKey: ByteArray): Hello {
        validate(deviceId, nonce, capabilities)
        val payload = canonicalPayload(deviceId, nonce, timestampMs, capabilities)
        return Hello(deviceId, nonce, timestampMs, capabilities, sign(payload, sharedKey))
    }

    fun verifyHello(hello: Hello, sharedKey: ByteArray, nowMs: Long, maxSkewMs: Long = 120_000): Boolean {
        if (kotlin.math.abs(nowMs - hello.timestampMs) > maxSkewMs) return false
        if (!runCatching { validate(hello.deviceId, hello.nonce, hello.capabilities) }.isSuccess) return false
        val expected = sign(hello.canonicalPayload(), sharedKey)
        return MessageDigest.isEqual(expected.toByteArray(Charsets.UTF_8), hello.signatureBase64.toByteArray(Charsets.UTF_8))
    }

    fun renderHello(hello: Hello): String =
        "device=${hello.deviceId} nonce=${hello.nonce} ts=${hello.timestampMs} capabilities=${hello.capabilities.joinToString(",")} signature=${hello.signatureBase64}"

    private fun canonicalPayload(deviceId: String, nonce: String, timestampMs: Long, capabilities: List<String>): String =
        "nexus-bridge-v1\n$deviceId\n$nonce\n$timestampMs\n${capabilities.sorted().joinToString(",")}"

    private fun sign(payload: String, sharedKey: ByteArray): String {
        require(sharedKey.size >= 32) { "bridge shared key must be at least 32 bytes" }
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(sharedKey, "HmacSHA256"))
        return java.util.Base64.getEncoder().encodeToString(mac.doFinal(payload.toByteArray(Charsets.UTF_8)))
    }

    private fun validate(deviceId: String, nonce: String, capabilities: List<String>) {
        require(Regex("^[A-Za-z0-9._-]{4,80}$").matches(deviceId)) { "invalid device id" }
        require(Regex("^[A-Za-z0-9._-]{16,128}$").matches(nonce)) { "invalid nonce" }
        require(capabilities.size <= 64 && capabilities.all { Regex("^[a-z0-9._:-]{2,80}$").matches(it) }) { "invalid capabilities" }
    }
}
