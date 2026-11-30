package com.phoneuse.remote

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteSshSupportTest {
    private val profile = RemoteServerProfile(
        name = "builder",
        host = "builder.example.com",
        port = 2222,
        username = "ubuntu",
        keyPath = "/data/data/com.termux/files/home/.ssh/id ed25519",
        defaultWorkingDir = "/home/ubuntu/project",
    )

    @Test fun sshCommandUsesBatchStrictHostCheckingAndQuotedInputs() {
        val cmd = RemoteSshSupport.sshCommand(profile, "printf 'hello'", workingDir = "/tmp/a b")
        assertTrue(cmd.contains("BatchMode=yes"))
        assertTrue(cmd.contains("StrictHostKeyChecking=yes"))
        assertTrue(cmd.contains("-p 2222"))
        assertTrue(cmd.contains("'/data/data/com.termux/files/home/.ssh/id ed25519'"))
        assertTrue(cmd.contains("'ubuntu@builder.example.com'"))
        assertTrue(cmd.contains("cd '\\''/tmp/a b"))
        assertTrue(cmd.contains("printf '\\''hello'\\''"))
    }

    @Test fun workerProtocolHasNoNetworkListenerAndUsesFileQueue() {
        assertFalse(RemoteSshSupport.WORKER_SCRIPT.contains("socket"))
        assertTrue(RemoteSshSupport.WORKER_SCRIPT.contains("JOBS"))
        assertTrue(RemoteSshSupport.WORKER_SCRIPT.contains("subprocess.run"))
        assertTrue(RemoteSshSupport.workerInstallCommand().contains("base64 -d"))
        assertFalse(RemoteSshSupport.workerStartCommand().contains("\\$"))
        assertTrue(RemoteSshSupport.workerStartCommand().contains("$(cat"))
        assertTrue(RemoteSshSupport.workerSubmitCommand("job_1", "echo ok").contains("jobs/job_1.sh"))
        assertTrue(RemoteSshSupport.workerResultCommand("job_1").contains("results/job_1.json"))
    }


    @Test fun trustHostPinsExpectedFingerprintBeforeWritingKnownHosts() {
        val fp = "SHA256:abcdefghijklmnopqrstuvwxyz1234567890abcd="
        val cmd = RemoteSshSupport.trustHostCommand("builder.example.com", 22, fp)
        assertTrue(cmd.contains("ssh-keyscan"))
        assertTrue(cmd.contains("ssh-keygen -lf"))
        assertTrue(cmd.contains("while IFS= read -r key"))
        assertTrue(cmd.contains("${'$'}match"))
        assertTrue(cmd.contains("known_hosts"))
        assertTrue(cmd.contains("fingerprint_mismatch_or_scan_failed"))
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            RemoteSshSupport.trustHostCommand("builder.example.com", 22, "SHA256:short")
        }
    }
    @Test
    fun scpCommandQuotesPathsAndUsesSecureSshOptions() {
        val cmd = RemoteSshSupport.scpCommand(profile, "/sdcard/a file.txt", "remote dir/out.txt", upload = true)
        assertTrue(cmd.startsWith("scp -P 2222"))
        assertTrue(cmd.contains("BatchMode=yes"))
        assertTrue(cmd.contains("StrictHostKeyChecking=yes"))
        assertTrue(cmd.contains("'/sdcard/a file.txt'"))
        assertTrue(cmd.contains("ubuntu@builder.example.com:remote dir/out.txt"))
    }

    @Test
    fun monitorCommandIsReadOnlyAndReportsResources() {
        val cmd = RemoteSshSupport.monitorCommand()
        assertTrue(cmd.contains("memory="))
        assertTrue(cmd.contains("disk="))
        assertTrue(cmd.contains("loadavg="))
    }

}
