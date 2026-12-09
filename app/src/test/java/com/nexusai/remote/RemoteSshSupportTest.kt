package com.nexusai.remote

import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RemoteSshSupportTest {
    @get:Rule val tmp = TemporaryFolder()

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
        assertTrue(RemoteSshSupport.WORKER_SCRIPT.contains("subprocess.Popen"))
        assertTrue(RemoteSshSupport.WORKER_SCRIPT.contains("start_new_session=True"))
        assertTrue(RemoteSshSupport.WORKER_SCRIPT.contains("os.killpg"))
        assertTrue(RemoteSshSupport.WORKER_SCRIPT.contains("OUTPUT_LIMIT_BYTES"))
        assertTrue(RemoteSshSupport.WORKER_SCRIPT.contains("cap_output_file"))
        assertTrue(RemoteSshSupport.WORKER_SCRIPT.contains("worker.version"))
        assertTrue(RemoteSshSupport.workerInstallCommand().contains("base64 -d"))
        assertFalse(RemoteSshSupport.workerStartCommand().contains("\\$"))
        assertTrue(RemoteSshSupport.workerStartCommand().contains("$(cat"))
        assertTrue(RemoteSshSupport.workerSubmitCommand("job_1", "echo ok").contains("jobs/job_1.sh"))
        assertTrue(RemoteSshSupport.workerSubmitCommand("job_1", "echo ok").contains("jobs/job_1.tmp"))
        assertTrue(RemoteSshSupport.workerSubmitCommand("job_1", "echo ok").contains("mv"))
        assertTrue(RemoteSshSupport.workerSubmitCommand("job_1", "echo ok").contains("worker job already exists"))
        assertTrue(RemoteSshSupport.workerResultCommand("job_1").contains("results/job_1.json"))
        assertTrue(RemoteSshSupport.workerJobsCommand().contains("queued_begin"))
        assertTrue(RemoteSshSupport.workerJobsCommand().contains("running_begin"))
        assertTrue(RemoteSshSupport.workerCancelCommand("job_1").contains("cancel/job_1"))
        assertTrue(RemoteSshSupport.workerCancelCommand("job_1").contains("does not support cancellation"))
        assertTrue(RemoteSshSupport.workerCancelCommand("job_1").contains("running worker is an older process"))
        assertTrue(RemoteSshSupport.workerCancelCommand("job_1").contains("cancellation_requested:job_1 state=running"))
    }

    @Test fun workerScriptCancelsQueuedAndRunningJobs() {
        assumeTrue(pythonAvailable())
        val home = tmp.newFolder("worker-home")
        val workerFile = File(home, "worker.py").apply { writeText(RemoteSshSupport.WORKER_SCRIPT) }
        val root = File(home, ".opua-worker")
        val jobs = File(root, "jobs").apply { mkdirs() }
        val results = File(root, "results").apply { mkdirs() }
        val cancel = File(root, "cancel").apply { mkdirs() }

        File(jobs, "job_queued.sh").writeText("#!/bin/sh\necho should-not-run\n")
        File(cancel, "job_queued").writeText("cancel requested\n")

        val worker = ProcessBuilder("python3", workerFile.absolutePath).apply {
            environment()["HOME"] = home.absolutePath
            redirectErrorStream(true)
            redirectOutput(File(home, "worker.log"))
        }.start()
        try {
            val queuedResult = File(results, "job_queued.json")
            assertTrue("queued cancellation result was not written", waitForFile(queuedResult))
            assertTrue(queuedResult.readText().contains("job cancelled before execution"))

            File(jobs, "job_running.sh").writeText("#!/bin/sh\necho started\nsleep 30\necho should-not-finish\n")
            assertTrue("job did not enter running state", waitForFile(File(jobs, "job_running.running")))
            File(cancel, "job_running").writeText("cancel requested\n")
            val runningResult = File(results, "job_running.json")
            assertTrue("running cancellation result was not written", waitForFile(runningResult, 10_000))
            val json = runningResult.readText()
            assertTrue(json.contains("\"status\": \"cancelled\""))
            assertTrue(json.contains("process_group_signaled"))
            assertTrue(json.contains("started\\n"))

            File(jobs, "job_overflow.sh").writeText("#!/bin/sh\nyes x\n")
            val overflowResult = File(results, "job_overflow.json")
            assertTrue("overflow result was not written", waitForFile(overflowResult, 10_000))
            assertTrue(overflowResult.readText().contains("captured-output limit"))
            val stdoutFile = File(results, "job_overflow.stdout")
            assertTrue("captured stdout was not capped", stdoutFile.length() <= 64 * 1024)
        } finally {
            worker.destroy()
            if (!worker.waitFor(2, TimeUnit.SECONDS)) worker.destroyForcibly()
        }
    }

    private fun pythonAvailable(): Boolean = try {
        ProcessBuilder("python3", "--version").start().waitFor() == 0
    } catch (_: Exception) {
        false
    }

    private fun waitForFile(file: File, timeoutMs: Long = 8_000): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (file.exists()) return true
            Thread.sleep(100)
        }
        return file.exists()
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
