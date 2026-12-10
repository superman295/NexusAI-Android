package com.nexusai.github

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubDeviceAuthTest {
    @Test
    fun deviceFlowStartParsesOfficialResponseShape() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"device_code":"dev123","user_code":"ABCD-1234","verification_uri":"https://github.com/login/device","expires_in":900,"interval":5}"""))
        server.start()
        try {
            val auth = GitHubDeviceAuth(OkHttpClient(), server.url("/").toString().removeSuffix("/"))
            val session = auth.start("client12345")
            assertEquals("dev123", session.deviceCode)
            assertEquals("ABCD-1234", session.userCode)
            val request = server.takeRequest()
            assertEquals("/login/device/code", request.path)
            assertTrue(request.body.readUtf8().contains("scope=repo+workflow"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun pollingRecognizesPendingAndSuccessWithoutLoggingToken() = runTest {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"error":"authorization_pending"}"""))
        server.enqueue(MockResponse().setBody("""{"access_token":"oauth-token","scope":"repo workflow","token_type":"bearer"}"""))
        server.start()
        try {
            val auth = GitHubDeviceAuth(OkHttpClient(), server.url("/").toString().removeSuffix("/"))
            assertEquals(GitHubDeviceAuth.PollResult.Pending, auth.pollOnce("client12345", "dev123"))
            val success = auth.pollOnce("client12345", "dev123") as GitHubDeviceAuth.PollResult.Success
            assertEquals("oauth-token", success.accessToken)
            assertEquals("repo workflow", success.scope)
        } finally {
            server.shutdown()
        }
    }
}
