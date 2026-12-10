package com.nexusai.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RuntimeManualTransferTest {
    @Test
    fun requiresExplicitRuntimeAndBothPaths() {
        assertEquals(RuntimeManualTransfer.Problem.RUNTIME_REQUIRED, RuntimeManualTransfer.validate("", "/tmp/a", "/tmp/b"))
        assertEquals(RuntimeManualTransfer.Problem.LOCAL_REQUIRED, RuntimeManualTransfer.validate("ssh:server", "", "/tmp/b"))
        assertEquals(RuntimeManualTransfer.Problem.REMOTE_REQUIRED, RuntimeManualTransfer.validate("ssh:server", "/tmp/a", ""))
    }

    @Test
    fun acceptsSshAndTermuxPathsWithoutContainerUri() {
        assertNull(RuntimeManualTransfer.validate("ssh:server", "/data/data/com.termux/files/home/a.txt", "/tmp/a.txt"))
        assertNull(RuntimeManualTransfer.validate("termux", "/data/data/com.termux/files/home/a.txt", "/data/data/com.termux/files/home/b.txt"))
    }

    @Test
    fun dockerRequiresValidManagedContainerUri() {
        assertEquals(
            RuntimeManualTransfer.Problem.DOCKER_URI_REQUIRED,
            RuntimeManualTransfer.validate("docker:server", "/tmp/a", "/tmp/a"),
        )
        assertEquals(
            RuntimeManualTransfer.Problem.INVALID_DOCKER_URI,
            RuntimeManualTransfer.validate("docker:server", "/tmp/a", "container://not-nexus/tmp/a"),
        )
        assertNull(RuntimeManualTransfer.validate("docker:server", "/tmp/a", "container://nexus-transfer/tmp/a"))
    }

    @Test
    fun rejectsControlCharactersAndContainerUriForSsh() {
        assertEquals(
            RuntimeManualTransfer.Problem.CONTROL_CHARACTERS,
            RuntimeManualTransfer.validate("ssh:server", "/tmp/a\nid", "/tmp/a"),
        )
        assertEquals(
            RuntimeManualTransfer.Problem.SSH_CONTAINER_URI_UNSUPPORTED,
            RuntimeManualTransfer.validate("ssh:server", "/tmp/a", "container://nexus-test/tmp/a"),
        )
    }
}
