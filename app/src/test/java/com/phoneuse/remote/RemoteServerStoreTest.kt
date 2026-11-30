package com.phoneuse.remote

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RemoteServerStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun savesReloadsAndDeletesProfilesWithoutSecrets() = runTest {
        val file = File(tmp.root, "servers.json")
        val store = RemoteServerStore(file, now = { 10 })
        val saved = store.save(RemoteServerProfile(name = "Build box", host = "builder.example.com", username = "ubuntu", keyPath = "/data/data/com.termux/files/home/.ssh/id_ed25519"))
        assertEquals("ubuntu@builder.example.com", RemoteServerStore.target(saved))
        assertFalse(file.readText().contains("BEGIN OPENSSH PRIVATE KEY"))

        val reloaded = RemoteServerStore(file).load()
        assertEquals(1, reloaded.size)
        assertEquals(saved.id, reloaded[0].id)
        assertTrue(store.delete(saved.id))
        assertTrue(store.load().isEmpty())
    }

    @Test fun rejectsShellUnsafeIdentityFields() {
        val store = RemoteServerStore(File(tmp.root, "servers.json"))
        for (host in listOf("-oProxyCommand=x", "host;rm -rf /", "host`id`", "ho st")) {
            val e = runCatching { RemoteServerStore.validate(RemoteServerProfile(name = "x", host = host, username = "ubuntu")) }.exceptionOrNull()
            assertTrue(host, e is IllegalArgumentException)
        }
    }

    @Test fun shellQuoteEscapesSingleQuotes() {
        assertEquals("'a'\\''b'", RemoteServerStore.shellQuote("a'b"))
    }
}
