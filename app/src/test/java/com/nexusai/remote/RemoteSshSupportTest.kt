package com.nexusai.remote

import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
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
        assertTrue(RemoteSshSupport.WORKER_SCRIPT.contains("WORKER_PROTOCOL_VERSION = 3"))
        assertTrue(RemoteSshSupport.WORKER_SCRIPT.contains("recover_interrupted_jobs"))
        assertTrue(RemoteSshSupport.WORKER_SCRIPT.contains("pid_matches_job"))
        assertTrue(RemoteSshSupport.WORKER_SCRIPT.contains("write_pid_file"))
        assertTrue(RemoteSshSupport.workerInstallCommand().contains("base64 -d"))
        assertFalse(RemoteSshSupport.workerStartCommand().contains("\\$"))
        assertTrue(RemoteSshSupport.workerStartCommand().contains("$(cat"))
        assertTrue(RemoteSshSupport.workerSubmitCommand("job_1", "echo ok").contains("jobs/job_1.sh"))
        assertTrue(RemoteSshSupport.workerSubmitCommand("job_1", "echo ok").contains("jobs/job_1.tmp"))
        assertTrue(RemoteSshSupport.workerSubmitCommand("job_1", "echo ok").contains("mv"))
        assertTrue(RemoteSshSupport.workerSubmitCommand("job_1", "echo ok").contains("worker job already exists"))
        assertTrue(RemoteSshSupport.workerSubmitCommand("job_1", "echo ok").contains("job_1.orphaned"))
        assertTrue(RemoteSshSupport.workerResultCommand("job_1").contains("results/job_1.json"))
        assertTrue(RemoteSshSupport.workerResultCommand("job_1").contains("orphaned_unmanaged"))
        assertTrue(RemoteSshSupport.workerJobsCommand().contains("queued_begin"))
        assertTrue(RemoteSshSupport.workerJobsCommand().contains("running_begin"))
        assertTrue(RemoteSshSupport.workerJobsCommand().contains("orphaned_begin"))
        assertTrue(RemoteSshSupport.workerJobsCommand().contains("running_verified"))
        assertTrue(RemoteSshSupport.workerOutputCommand("job_1").contains("stdout_tail_begin"))
        assertTrue(RemoteSshSupport.workerOutputCommand("job_1").contains("tail -c 12000"))
        assertTrue(RemoteSshSupport.workerOutputCommand("job_1", 50).contains("tail -c 1000"))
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

            File(jobs, "job_ignorecancel.sh").writeText("#!/bin/sh\ntrap '' TERM\necho ignore-started\nsleep 30\n")
            assertTrue("TERM-ignoring job did not enter running state", waitForFile(File(jobs, "job_ignorecancel.running")))
            File(cancel, "job_ignorecancel").writeText("cancel requested\n")
            val ignoreCancelResult = File(results, "job_ignorecancel.json")
            assertTrue("TERM-ignoring cancellation result was not written", waitForFile(ignoreCancelResult, 15_000))
            val ignoreCancelJson = ignoreCancelResult.readText()
            assertTrue(ignoreCancelJson.contains("\"status\": \"cancelled\""))
            assertTrue(ignoreCancelJson.contains("received SIGKILL"))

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

    @Test fun workerJobsAndOutputCommandsRunInLocalShell() {
        val home = tmp.newFolder("worker-command-home")
        val root = File(home, ".opua-worker")
        val jobs = File(root, "jobs").apply { mkdirs() }
        val results = File(root, "results").apply { mkdirs() }
        File(root, "cancel").mkdirs()
        File(jobs, "job_legacy.running").writeText("#!/bin/sh\necho legacy\n")
        File(jobs, "job_dead.running").writeText("#!/bin/sh\necho dead\n")
        File(jobs, "job_dead.pid").writeText("999999999 0\n")
        File(jobs, "job_live.running").writeText("#!/bin/sh\nsleep 30\n")
        val liveProcess = ProcessBuilder("/bin/sh", "-c", "sleep 30", "job_live.running").start()
        val livePid = processPid(liveProcess)
        File(jobs, "job_live.pid").writeText("$livePid 0\n")
        File(jobs, "job_old.orphaned").writeText("#!/bin/sh\necho old\n")
        File(results, "job_legacy.stdout").writeText("live-stdout-tail")
        File(results, "job_legacy.stderr").writeText("live-stderr-tail")

        val jobsOutput = try {
            val jobsRun = ProcessBuilder("/bin/sh", "-c", RemoteSshSupport.workerJobsCommand()).apply {
                environment()["HOME"] = home.absolutePath
                redirectErrorStream(true)
            }.start()
            val output = jobsRun.inputStream.readBytes().toString(Charsets.UTF_8)
            assertTrue("workerJobsCommand failed: $output", jobsRun.waitFor() == 0)
            output
        } finally {
            liveProcess.destroy()
            if (!liveProcess.waitFor(2, TimeUnit.SECONDS)) liveProcess.destroyForcibly()
        }
        assertTrue(jobsOutput.contains("job_legacy state=untracked_legacy"))
        assertTrue(jobsOutput.contains("job_dead state=no_live_process"))
        assertTrue(jobsOutput.contains("job_live state=running_verified"))
        assertTrue(jobsOutput.contains("job_old"))

        val outputRun = ProcessBuilder("/bin/sh", "-c", RemoteSshSupport.workerOutputCommand("job_legacy")).apply {
            environment()["HOME"] = home.absolutePath
            redirectErrorStream(true)
        }.start()
        val output = outputRun.inputStream.readBytes().toString(Charsets.UTF_8)
        assertTrue("workerOutputCommand failed: $output", outputRun.waitFor() == 0)
        assertTrue(output.contains("live-stdout-tail"))
        assertTrue(output.contains("live-stderr-tail"))
    }

    @Test fun workerInstallAndSubmitCommandsWriteExpectedFiles() {
        val home = tmp.newFolder("worker-install-submit-home")
        val install = ProcessBuilder("/bin/sh", "-c", RemoteSshSupport.workerInstallCommand()).apply {
            environment()["HOME"] = home.absolutePath
            redirectErrorStream(true)
        }.start()
        val installOutput = install.inputStream.readBytes().toString(Charsets.UTF_8)
        assertTrue("workerInstallCommand failed: $installOutput", install.waitFor() == 0)
        assertTrue(installOutput.contains("worker_installed"))
        val root = File(home, ".opua-worker")
        assertEquals(RemoteSshSupport.WORKER_SCRIPT, File(root, "worker.py").readText())

        val submit = ProcessBuilder("/bin/sh", "-c", RemoteSshSupport.workerSubmitCommand("job_shellsubmit", "echo shell-submit")).apply {
            environment()["HOME"] = home.absolutePath
            redirectErrorStream(true)
        }.start()
        val submitOutput = submit.inputStream.readBytes().toString(Charsets.UTF_8)
        assertTrue("workerSubmitCommand failed: $submitOutput", submit.waitFor() == 0)
        assertTrue(submitOutput.contains("submitted:job_shellsubmit"))
        assertTrue(File(root, "jobs/job_shellsubmit.sh").readText().contains("echo shell-submit"))

        val duplicate = ProcessBuilder("/bin/sh", "-c", RemoteSshSupport.workerSubmitCommand("job_shellsubmit", "echo duplicate")).apply {
            environment()["HOME"] = home.absolutePath
            redirectErrorStream(true)
        }.start()
        val duplicateOutput = duplicate.inputStream.readBytes().toString(Charsets.UTF_8)
        assertTrue("duplicate worker submission was accepted: $duplicateOutput", duplicate.waitFor() != 0)
        assertTrue(duplicateOutput.contains("worker job already exists"))
    }

    @Test fun workerLifecycleCommandsStartVerifyAndStopRealWorker() {
        assumeTrue(pythonAvailable())
        val home = tmp.newFolder("worker-lifecycle-home")
        val root = File(home, ".opua-worker").apply { mkdirs() }
        File(root, "worker.py").writeText(RemoteSshSupport.WORKER_SCRIPT)

        val start = ProcessBuilder("/bin/sh", "-c", RemoteSshSupport.workerStartCommand()).apply {
            environment()["HOME"] = home.absolutePath
            redirectErrorStream(true)
        }.start()
        val startOutput = start.inputStream.readBytes().toString(Charsets.UTF_8)
        assertTrue("workerStartCommand failed: $startOutput", start.waitFor() == 0)
        assertTrue(startOutput.contains("worker_started"))
        assertTrue("worker version was not written", waitForFile(File(root, "worker.version")))

        val secondStart = ProcessBuilder("/bin/sh", "-c", RemoteSshSupport.workerStartCommand()).apply {
            environment()["HOME"] = home.absolutePath
            redirectErrorStream(true)
        }.start()
        val secondStartOutput = secondStart.inputStream.readBytes().toString(Charsets.UTF_8)
        assertTrue("second workerStartCommand failed: $secondStartOutput", secondStart.waitFor() == 0)
        assertTrue(secondStartOutput.contains("worker_already_running"))

        val status = ProcessBuilder("/bin/sh", "-c", RemoteSshSupport.workerStatusCommand()).apply {
            environment()["HOME"] = home.absolutePath
            redirectErrorStream(true)
        }.start()
        val statusOutput = status.inputStream.readBytes().toString(Charsets.UTF_8)
        assertTrue("workerStatusCommand failed: $statusOutput", status.waitFor() == 0)
        assertTrue(statusOutput.contains("worker_running_verified"))

        val stop = ProcessBuilder("/bin/sh", "-c", RemoteSshSupport.workerStopCommand()).apply {
            environment()["HOME"] = home.absolutePath
            redirectErrorStream(true)
        }.start()
        val stopOutput = stop.inputStream.readBytes().toString(Charsets.UTF_8)
        assertTrue("workerStopCommand failed: $stopOutput", stop.waitFor() == 0)
        assertTrue(stopOutput.contains("worker_stopped"))
        assertTrue(!File(root, "worker.pid").exists())

        val badHome = tmp.newFolder("worker-stop-wrongpid-home")
        val badRoot = File(badHome, ".opua-worker").apply { mkdirs() }
        val wrongProcess = ProcessBuilder("/bin/sh", "-c", "sleep 30").start()
        try {
            val wrongPid = processPid(wrongProcess)
            File(badRoot, "worker.pid").writeText("$wrongPid\n")
            val badStop = ProcessBuilder("/bin/sh", "-c", RemoteSshSupport.workerStopCommand()).apply {
                environment()["HOME"] = badHome.absolutePath
                redirectErrorStream(true)
            }.start()
            val badStopOutput = badStop.inputStream.readBytes().toString(Charsets.UTF_8)
            assertTrue("workerStopCommand failed on stale pid: $badStopOutput", badStop.waitFor() == 0)
            assertTrue(badStopOutput.contains("worker_not_running_stale_pid_removed"))
            assertTrue("workerStopCommand killed a non-worker process", File("/proc/$wrongPid/cmdline").readBytes().isNotEmpty())
        } finally {
            wrongProcess.destroy()
            if (!wrongProcess.waitFor(2, TimeUnit.SECONDS)) wrongProcess.destroyForcibly()
        }
    }

    @Test fun workerStopCommandDoesNotClaimIgnoredTermWorkerStopped() {
        val home = tmp.newFolder("worker-stop-ignoreterm-home")
        val root = File(home, ".opua-worker").apply { mkdirs() }
        val workerFile = File(root, "worker.py")
        workerFile.writeText("trap '' TERM\nwhile :; do sleep 1; done\n")
        val ignoringProcess = ProcessBuilder("/bin/sh", workerFile.absolutePath).start()
        try {
            val pid = processPid(ignoringProcess)
            File(root, "worker.pid").writeText("$pid\n")
            val stop = ProcessBuilder("/bin/sh", "-c", RemoteSshSupport.workerStopCommand()).apply {
                environment()["HOME"] = home.absolutePath
                redirectErrorStream(true)
            }.start()
            val output = stop.inputStream.readBytes().toString(Charsets.UTF_8)
            assertTrue("workerStopCommand incorrectly succeeded: $output", stop.waitFor() != 0)
            assertTrue(output.contains("worker did not exit after SIGTERM"))
            assertTrue("pid file was removed even though the process survived", File(root, "worker.pid").exists())
            assertTrue("TERM-ignoring process was unexpectedly killed", File("/proc/$pid/cmdline").readBytes().isNotEmpty())
        } finally {
            ignoringProcess.destroyForcibly()
            ignoringProcess.waitFor(2, TimeUnit.SECONDS)
        }
    }

    @Test fun workerCancelCommandVerifiesLiveWorkerIdentity() {
        assumeTrue(pythonAvailable())
        val home = tmp.newFolder("worker-cancel-command-home")
        val root = File(home, ".opua-worker")
        val jobs = File(root, "jobs").apply { mkdirs() }
        File(root, "results").mkdirs()
        File(root, "cancel").mkdirs()
        val workerFile = File(root, "worker.py").apply { writeText(RemoteSshSupport.WORKER_SCRIPT) }
        File(jobs, "job_cancelcmd.sh").writeText("#!/bin/sh\nsleep 30\n")
        val worker = ProcessBuilder("python3", workerFile.absolutePath).apply {
            environment()["HOME"] = home.absolutePath
            redirectErrorStream(true)
            redirectOutput(File(home, "worker.log"))
        }.start()
        try {
            val workerPid = processPid(worker)
            File(root, "worker.pid").writeText("$workerPid\n")
            assertTrue("worker version was not written", waitForFile(File(root, "worker.version")))
            val run = ProcessBuilder("/bin/sh", "-c", RemoteSshSupport.workerCancelCommand("job_cancelcmd")).apply {
                environment()["HOME"] = home.absolutePath
                redirectErrorStream(true)
            }.start()
            val output = run.inputStream.readBytes().toString(Charsets.UTF_8)
            assertTrue("workerCancelCommand rejected a verified live worker: $output", run.waitFor() == 0)
            assertTrue(output.contains("cancellation_requested:job_cancelcmd"))
        } finally {
            worker.destroy()
            if (!worker.waitFor(2, TimeUnit.SECONDS)) worker.destroyForcibly()
        }

        val badHome = tmp.newFolder("worker-cancel-wrongpid-home")
        val badRoot = File(badHome, ".opua-worker")
        val badJobs = File(badRoot, "jobs").apply { mkdirs() }
        File(badRoot, "results").mkdirs()
        File(badRoot, "cancel").mkdirs()
        File(badRoot, "worker.py").writeText("# CANCEL = yes\n")
        File(badJobs, "job_wrongpid.sh").writeText("#!/bin/sh\nsleep 30\n")
        val wrongProcess = ProcessBuilder("/bin/sh", "-c", "sleep 30").start()
        try {
            val wrongPid = processPid(wrongProcess)
            File(badRoot, "worker.pid").writeText("$wrongPid\n")
            File(badRoot, "worker.version").writeText("3 pid=$wrongPid")
            val run = ProcessBuilder("/bin/sh", "-c", RemoteSshSupport.workerCancelCommand("job_wrongpid")).apply {
                environment()["HOME"] = badHome.absolutePath
                redirectErrorStream(true)
            }.start()
            val output = run.inputStream.readBytes().toString(Charsets.UTF_8)
            assertTrue("workerCancelCommand accepted a reused/wrong worker pid: $output", run.waitFor() != 0)
            assertTrue(output.contains("worker pid does not match"))
        } finally {
            wrongProcess.destroy()
            if (!wrongProcess.waitFor(2, TimeUnit.SECONDS)) wrongProcess.destroyForcibly()
        }
    }

    @Test fun workerScriptRecoversAndCancelsTrackedJobsAfterRestart() {
        assumeTrue(pythonAvailable())
        val home = tmp.newFolder("worker-recovery-home")
        val workerFile = File(home, "worker.py").apply { writeText(RemoteSshSupport.WORKER_SCRIPT) }
        val root = File(home, ".opua-worker")
        val jobs = File(root, "jobs").apply { mkdirs() }
        val results = File(root, "results").apply { mkdirs() }
        val cancel = File(root, "cancel").apply { mkdirs() }

        File(jobs, "job_recover.sh").writeText("#!/bin/sh\nsleep 2\necho recovered\n")
        var worker = startWorker(workerFile, home)
        try {
            assertTrue("job did not enter running state", waitForFile(File(jobs, "job_recover.running")))
            assertTrue("job pid metadata was not written", waitForFile(File(jobs, "job_recover.pid")))
            worker.destroy()
            if (!worker.waitFor(2, TimeUnit.SECONDS)) worker.destroyForcibly()

            worker = startWorker(workerFile, home)
            val recoveredResult = File(results, "job_recover.json")
            assertTrue("recovered job result was not written", waitForFile(recoveredResult, 10_000))
            val recoveredJson = recoveredResult.readText()
            assertTrue(recoveredJson.contains("\"status\": \"completed\""))
            assertTrue(recoveredJson.contains("\"exit_code\": 0"))
            assertTrue(recoveredJson.contains("\"recovered\": true"))
            assertTrue(recoveredJson.contains("recovered\\n"))
        } finally {
            worker.destroy()
            if (!worker.waitFor(2, TimeUnit.SECONDS)) worker.destroyForcibly()
        }

        File(jobs, "job_finished_gap.sh").writeText("#!/bin/sh\nsleep 1\necho finished-in-gap\n")
        worker = startWorker(workerFile, home)
        try {
            assertTrue("gap job did not enter running state", waitForFile(File(jobs, "job_finished_gap.running")))
            assertTrue("gap job pid metadata was not written", waitForFile(File(jobs, "job_finished_gap.pid")))
            worker.destroy()
            if (!worker.waitFor(2, TimeUnit.SECONDS)) worker.destroyForcibly()
            assertTrue("gap job exit code was not written", waitForFile(File(results, "job_finished_gap.exitcode")))

            worker = startWorker(workerFile, home)
            val finishedGapResult = File(results, "job_finished_gap.json")
            assertTrue("finished-in-gap job result was not written", waitForFile(finishedGapResult, 10_000))
            val finishedGapJson = finishedGapResult.readText()
            assertTrue(finishedGapJson.contains("\"status\": \"completed\""))
            assertTrue(finishedGapJson.contains("\"exit_code\": 0"))
            assertTrue(finishedGapJson.contains("\"recovered\": true"))
            assertTrue(finishedGapJson.contains("finished-in-gap\\n"))
        } finally {
            worker.destroy()
            if (!worker.waitFor(2, TimeUnit.SECONDS)) worker.destroyForcibly()
        }

        File(jobs, "job_recancel.sh").writeText("#!/bin/sh\necho recancel\nsleep 30\n")
        worker = startWorker(workerFile, home)
        try {
            assertTrue("second job did not enter running state", waitForFile(File(jobs, "job_recancel.running")))
            assertTrue("second job pid metadata was not written", waitForFile(File(jobs, "job_recancel.pid")))
            worker.destroy()
            if (!worker.waitFor(2, TimeUnit.SECONDS)) worker.destroyForcibly()

            worker = startWorker(workerFile, home)
            File(cancel, "job_recancel").writeText("cancel requested\n")
            val cancelledResult = File(results, "job_recancel.json")
            assertTrue("recovered cancellation result was not written", waitForFile(cancelledResult, 10_000))
            val cancelledJson = cancelledResult.readText()
            assertTrue(cancelledJson.contains("\"status\": \"cancelled\""))
            assertTrue(cancelledJson.contains("\"recovered\": true"))
        } finally {
            worker.destroy()
            if (!worker.waitFor(2, TimeUnit.SECONDS)) worker.destroyForcibly()
        }

        File(jobs, "job_legacy.running").writeText("#!/bin/sh\necho legacy\n")
        worker = startWorker(workerFile, home)
        try {
            val legacyResult = File(results, "job_legacy.json")
            assertTrue("legacy interrupted result was not written", waitForFile(legacyResult))
            assertTrue(legacyResult.readText().contains("no PID metadata"))
            assertTrue(File(jobs, "job_legacy.orphaned").exists())
        } finally {
            worker.destroy()
            if (!worker.waitFor(2, TimeUnit.SECONDS)) worker.destroyForcibly()
        }
    }

    private fun processPid(process: Process): Long = Process::class.java.getMethod("pid").invoke(process) as Long

    private fun startWorker(workerFile: File, home: File): Process = ProcessBuilder("python3", workerFile.absolutePath).apply {
        environment()["HOME"] = home.absolutePath
        redirectErrorStream(true)
        redirectOutput(File(home, "worker.log"))
    }.start()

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
