package com.nexusai.runtime

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeUserPresentationTest {
    private fun caps(type: RuntimeType, id: String, label: String, limitations: String) = RuntimeCapabilities(
        id = id,
        type = type,
        label = label,
        available = true,
        verified = false,
        canShell = type == RuntimeType.TERMUX_LOCAL || type == RuntimeType.SSH_REMOTE,
        canTransferFiles = type != RuntimeType.ANDROID_LOCAL,
        canCancel = false,
        canPersistAfterPhoneSleeps = type == RuntimeType.SSH_REMOTE || type == RuntimeType.CONTAINER,
        resourceClass = "test resource",
        limitations = limitations,
    )

    @Test
    fun portugueseRenderingExplainsRuntimeChoiceWithoutTechnicalBooleanNoise() {
        val rendered = RuntimeUserPresentation.render(
            listOf(
                caps(RuntimeType.TERMUX_LOCAL, "termux", "Termux on this phone", "No root; Android can still suspend or kill long-running local work."),
                caps(RuntimeType.CONTAINER, "docker:srv1", "Docker on srv1", "Docker availability is probed on demand with status. Controlled operations only."),
            ),
            portuguese = true,
        )

        assertTrue(rendered.contains("Guia rápido"))
        assertTrue(rendered.contains("Termux neste telefone"))
        assertTrue(rendered.contains("Docker em srv1"))
        assertTrue(rendered.contains("Sem root; o Android ainda pode suspender"))
        assertTrue(rendered.contains("A disponibilidade do Docker é sondada"))
        assertFalse(rendered.contains("available="))
        assertFalse(rendered.contains("phoneIndependent="))
    }

    @Test
    fun englishRenderingKeepsTheSameSimplifiedStructure() {
        val rendered = RuntimeUserPresentation.render(
            listOf(caps(RuntimeType.SSH_REMOTE, "ssh:srv1", "SSH srv1 (u@example.com)", "Configured but not probed; requires network, trusted host key")),
            portuguese = false,
        )
        assertTrue(rendered.contains("Quick guide"))
        assertTrue(rendered.contains("SSH srv1"))
        assertTrue(rendered.contains("available: yes"))
        assertFalse(rendered.contains("available="))
    }
}
