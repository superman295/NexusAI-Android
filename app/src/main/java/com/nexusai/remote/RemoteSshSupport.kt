package com.nexusai.remote

import java.util.Base64

/** Testable command construction and the small persistent worker protocol used by RemoteSshModule. */
object RemoteSshSupport {
    private const val WORKER_DIR = "~/.opua-worker"

    fun sshCommand(profile: RemoteServerProfile, command: String, workingDir: String = "", connectTimeoutSec: Int = 10): String {
        RemoteServerStore.validate(profile)
        require(command.isNotBlank()) { "remote command is required" }
        val cwd = workingDir.ifBlank { profile.defaultWorkingDir }
        val remoteShell = if (cwd.isBlank()) command else "cd ${RemoteServerStore.shellQuote(cwd)} && $command"
        val parts = mutableListOf(
            "ssh",
            "-p", profile.port.toString(),
            "-o", "BatchMode=yes",
            "-o", "StrictHostKeyChecking=yes",
            "-o", "ConnectTimeout=${connectTimeoutSec.coerceIn(3, 60)}",
            "-o", "ServerAliveInterval=15",
            "-o", "ServerAliveCountMax=2",
        )
        if (profile.keyPath.isNotBlank()) {
            parts += "-i"
            val keyPath = profile.keyPath.replaceFirst(Regex("^~(?=/)"), "/data/data/com.termux/files/home")
            parts += RemoteServerStore.shellQuote(keyPath)
        }
        parts += RemoteServerStore.shellQuote(RemoteServerStore.target(profile))
        parts += RemoteServerStore.shellQuote(remoteShell)
        return parts.joinToString(" ")
    }

    fun scpCommand(profile: RemoteServerProfile, localPath: String, remotePath: String, upload: Boolean, connectTimeoutSec: Int = 10): String {
        RemoteServerStore.validate(profile)
        require(localPath.isNotBlank()) { "local path is required" }
        require(remotePath.isNotBlank()) { "remote path is required" }
        val parts = mutableListOf(
            "scp",
            "-P", profile.port.toString(),
            "-o", "BatchMode=yes",
            "-o", "StrictHostKeyChecking=yes",
            "-o", "ConnectTimeout=${connectTimeoutSec.coerceIn(3, 60)}",
        )
        if (profile.keyPath.isNotBlank()) {
            parts += "-i"
            val keyPath = profile.keyPath.replaceFirst(Regex("^~(?=/)"), "/data/data/com.termux/files/home")
            parts += RemoteServerStore.shellQuote(keyPath)
        }
        val local = RemoteServerStore.shellQuote(localPath)
        val remote = RemoteServerStore.shellQuote(RemoteServerStore.target(profile) + ":" + remotePath)
        parts += if (upload) listOf(local, remote) else listOf(remote, local)
        return parts.joinToString(" ")
    }

    fun monitorCommand(): String =
        "echo hostname=${'$'}(hostname); echo uptime=${'$'}(uptime -p 2>/dev/null || uptime); echo cpu_count=${'$'}(nproc 2>/dev/null || echo unknown); echo loadavg=${'$'}(cat /proc/loadavg 2>/dev/null || echo unknown); echo memory=${'$'}(free -h 2>/dev/null | awk '/^Mem:/ {print ${'$'}3\"/\"${'$'}2\" used\"}' || echo unknown); echo disk=${'$'}(df -h . 2>/dev/null | awk 'NR==2 {print ${'$'}3\"/\"${'$'}2\" used\"}' || echo unknown); echo processes=${'$'}(ps -eo comm --no-headers 2>/dev/null | wc -l || echo unknown)"

    fun scanHostCommand(host: String, port: Int): String {
        validateHostPort(host, port)
        return "ssh-keyscan -T 8 -p $port ${RemoteServerStore.shellQuote(host)} 2>/dev/null | ssh-keygen -lf -"
    }

    fun trustHostCommand(host: String, port: Int, expectedFingerprint: String): String {
        validateHostPort(host, port)
        require(FINGERPRINT.matches(expectedFingerprint)) { "expected SHA256 host-key fingerprint is required" }
        val qhost = RemoteServerStore.shellQuote(host)
        val qfp = RemoteServerStore.shellQuote(expectedFingerprint)
        return """mkdir -p ~/.ssh && chmod 700 ~/.ssh && scan=${'$'}(ssh-keyscan -T 8 -p $port $qhost 2>/dev/null) && printf '%s\n' "${'$'}scan" | ssh-keygen -lf - && match=${'$'}(printf '%s\n' "${'$'}scan" | while IFS= read -r key; do fp=${'$'}(printf '%s\n' "${'$'}key" | ssh-keygen -lf - 2>/dev/null | awk '{print ${'$'}2}'); if [ "${'$'}fp" = $qfp ]; then printf '%s\n' "${'$'}key"; break; fi; done) && [ -n "${'$'}match" ] && printf '%s\n' "${'$'}match" >> ~/.ssh/known_hosts && echo trusted:$host:$port || { echo fingerprint_mismatch_or_scan_failed; exit 1; }"""
    }

    fun workerInstallCommand(): String {
        val encoded = base64(WORKER_SCRIPT)
        return "mkdir -p $WORKER_DIR/jobs $WORKER_DIR/results $WORKER_DIR/cancel && printf %s $encoded | base64 -d > $WORKER_DIR/worker.py && chmod 700 $WORKER_DIR/worker.py && echo worker_installed"
    }

    fun workerStartCommand(): String =
        "mkdir -p $WORKER_DIR/jobs $WORKER_DIR/results $WORKER_DIR/cancel; if [ -f $WORKER_DIR/worker.pid ] && kill -0 ${'$'}(cat $WORKER_DIR/worker.pid) 2>/dev/null; then echo worker_already_running; else nohup python3 $WORKER_DIR/worker.py > $WORKER_DIR/worker.log 2>&1 & echo ${'$'}! > $WORKER_DIR/worker.pid; echo worker_started; fi"

    fun workerStatusCommand(): String =
        "if [ -f $WORKER_DIR/worker.pid ] && kill -0 ${'$'}(cat $WORKER_DIR/worker.pid) 2>/dev/null; then echo worker_running pid=${'$'}(cat $WORKER_DIR/worker.pid); else echo worker_stopped; fi; echo queued=${'$'}(find $WORKER_DIR/jobs -type f -name 'job_*.sh' 2>/dev/null | wc -l); echo running=${'$'}(find $WORKER_DIR/jobs -type f -name 'job_*.running' 2>/dev/null | wc -l); echo results=${'$'}(find $WORKER_DIR/results -type f -name 'job_*.json' 2>/dev/null | wc -l); tail -20 $WORKER_DIR/worker.log 2>/dev/null || true"

    fun workerJobsCommand(): String =
        "echo queued_begin; for f in $WORKER_DIR/jobs/job_*.sh; do [ -e \"${'$'}f\" ] || continue; basename \"${'$'}f\" .sh; done; echo queued_end; " +
        "echo running_begin; for f in $WORKER_DIR/jobs/job_*.running; do [ -e \"${'$'}f\" ] || continue; basename \"${'$'}f\" .running; done; echo running_end; " +
        "echo cancellation_requests_begin; for f in $WORKER_DIR/cancel/job_*; do [ -e \"${'$'}f\" ] || continue; basename \"${'$'}f\"; done; echo cancellation_requests_end"

    fun workerStopCommand(): String =
        "if [ -f $WORKER_DIR/worker.pid ]; then kill ${'$'}(cat $WORKER_DIR/worker.pid) 2>/dev/null || true; rm -f $WORKER_DIR/worker.pid; echo worker_stopped; else echo worker_not_running; fi"

    fun workerSubmitCommand(jobId: String, script: String): String {
        require(JOB_ID.matches(jobId)) { "invalid job id" }
        require(script.isNotBlank()) { "worker script is required" }
        return "mkdir -p $WORKER_DIR/jobs $WORKER_DIR/results && if [ -e $WORKER_DIR/jobs/$jobId.sh ] || [ -e $WORKER_DIR/jobs/$jobId.running ] || [ -e $WORKER_DIR/results/$jobId.json ]; then echo 'ERROR: worker job already exists:$jobId' >&2; exit 1; fi; printf %s ${base64(script)} | base64 -d > $WORKER_DIR/jobs/$jobId.tmp && chmod 700 $WORKER_DIR/jobs/$jobId.tmp && mv $WORKER_DIR/jobs/$jobId.tmp $WORKER_DIR/jobs/$jobId.sh && echo submitted:$jobId"
    }

    fun workerResultCommand(jobId: String): String {
        require(JOB_ID.matches(jobId)) { "invalid job id" }
        return "if [ -f $WORKER_DIR/results/$jobId.json ]; then cat $WORKER_DIR/results/$jobId.json; elif [ -f $WORKER_DIR/jobs/$jobId.sh ] || [ -f $WORKER_DIR/jobs/$jobId.running ]; then echo '{\"status\":\"queued_or_running\",\"job_id\":\"$jobId\"}'; else echo '{\"status\":\"missing\",\"job_id\":\"$jobId\"}'; fi"
    }

    fun workerCancelCommand(jobId: String): String {
        require(JOB_ID.matches(jobId)) { "invalid job id" }
        return "mkdir -p $WORKER_DIR/cancel; " +
            "if ! grep -q 'CANCEL = ' $WORKER_DIR/worker.py 2>/dev/null; then echo 'ERROR: installed worker does not support cancellation; reinstall and restart the worker' >&2; exit 1; fi; " +
            "if [ -f $WORKER_DIR/worker.pid ]; then wpid=\"${'$'}(cat $WORKER_DIR/worker.pid 2>/dev/null)\"; if [ -n \"${'$'}wpid\" ] && kill -0 \"${'$'}wpid\" 2>/dev/null; then expected=\"2 pid=${'$'}wpid\"; actual=\"${'$'}(cat $WORKER_DIR/worker.version 2>/dev/null)\"; if [ \"${'$'}actual\" != \"${'$'}expected\" ]; then echo 'ERROR: running worker is an older process; restart it before cancellation' >&2; exit 1; fi; fi; fi; " +
            "if [ -f $WORKER_DIR/results/$jobId.json ]; then echo 'cancel_too_late:$jobId result already exists'; exit 1; fi; " +
            "if [ ! -f $WORKER_DIR/jobs/$jobId.sh ] && [ ! -f $WORKER_DIR/jobs/$jobId.running ]; then echo 'cancel_not_found:$jobId'; exit 1; fi; " +
            "printf 'cancel requested\\n' > $WORKER_DIR/cancel/$jobId; " +
            "if [ -f $WORKER_DIR/jobs/$jobId.sh ]; then echo 'cancellation_requested:$jobId state=queued'; " +
            "elif [ -f $WORKER_DIR/jobs/$jobId.running ]; then echo 'cancellation_requested:$jobId state=running'; " +
            "else echo 'cancellation_requested:$jobId state=race_or_already_finishing'; fi"
    }

    fun newJobId(nowMs: Long = System.currentTimeMillis()): String = "job_${nowMs}_${(1000..9999).random()}"

    fun base64(text: String): String = Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))

    private fun validateHostPort(host: String, port: Int) {
        RemoteServerStore.validate(RemoteServerProfile(name = "scan", host = host, port = port, username = "scanner"))
    }

    private val JOB_ID = Regex("""^job_[A-Za-z0-9_\-]{1,80}$""")
    private val FINGERPRINT = Regex("""^SHA256:[A-Za-z0-9+/=]{20,120}$""")

    /** File-queue worker: jobs are shell scripts, results are JSON files. No network listener is exposed. */
    val WORKER_SCRIPT: String = """
#!/usr/bin/env python3
import json
import os
import pathlib
import signal
import subprocess
import time

ROOT = pathlib.Path.home() / ".opua-worker"
JOBS = ROOT / "jobs"
RESULTS = ROOT / "results"
CANCEL = ROOT / "cancel"
STOP = ROOT / "stop"
OUTPUT_LIMIT_BYTES = 1024 * 1024
OUTPUT_KEEP_BYTES = 64 * 1024
JOBS.mkdir(parents=True, exist_ok=True)
RESULTS.mkdir(parents=True, exist_ok=True)
CANCEL.mkdir(parents=True, exist_ok=True)
(ROOT / "worker.version").write_text("2 pid=" + str(os.getpid()), encoding="utf-8")


def remove_quiet(path):
    try:
        path.unlink()
    except FileNotFoundError:
        pass


def write_result(job_id, payload):
    out = RESULTS / (job_id + ".json")
    tmp = RESULTS / (job_id + ".tmp")
    tmp.write_text(json.dumps(payload, ensure_ascii=False), encoding="utf-8")
    tmp.replace(out)


def tail_text(path, limit=20000):
    try:
        size = path.stat().st_size
        with path.open("rb") as handle:
            if size > limit:
                handle.seek(size - limit)
            return handle.read().decode("utf-8", errors="replace")
    except FileNotFoundError:
        return ""


def output_size(path):
    try:
        return path.stat().st_size
    except FileNotFoundError:
        return 0


def cap_output_file(path, keep=OUTPUT_KEEP_BYTES):
    try:
        size = path.stat().st_size
        if size <= keep:
            return
        tmp = path.with_suffix(path.suffix + ".cap")
        with path.open("rb") as source:
            source.seek(size - keep)
            data = source.read()
        tmp.write_bytes(data)
        tmp.replace(path)
    except FileNotFoundError:
        pass


def signal_group(proc, sig):
    try:
        os.killpg(proc.pid, sig)
        return True
    except (ProcessLookupError, PermissionError, OSError):
        try:
            proc.send_signal(sig)
            return True
        except (ProcessLookupError, PermissionError, OSError):
            return False


def terminate_process_group(proc):
    signal_group(proc, signal.SIGTERM)
    deadline = time.time() + 5
    while proc.poll() is None and time.time() < deadline:
        time.sleep(0.1)
    forced = False
    if proc.poll() is None:
        forced = True
        signal_group(proc, signal.SIGKILL)
        deadline = time.time() + 3
        while proc.poll() is None and time.time() < deadline:
            time.sleep(0.1)
    return forced, proc.poll() is None


def cancelled_payload(job_id, started, before_start=False):
    return {
        "status": "cancelled",
        "job_id": job_id,
        "exit_code": -15,
        "duration_ms": int((time.time() - started) * 1000),
        "stdout": "",
        "stderr": "job cancelled before execution" if before_start else "job cancelled",
        "cancellation": "not_started" if before_start else "process_group_signaled; descendants outside the process group may survive",
    }


while not STOP.exists():
    found = False
    for path in sorted(JOBS.glob("job_*.sh")):
        found = True
        job_id = path.stem
        marker = CANCEL / job_id
        started = time.time()
        if marker.exists():
            remove_quiet(path)
            write_result(job_id, cancelled_payload(job_id, started, before_start=True))
            remove_quiet(marker)
            continue

        running = path.with_suffix(".running")
        try:
            path.rename(running)
        except FileNotFoundError:
            continue

        if marker.exists():
            remove_quiet(running)
            write_result(job_id, cancelled_payload(job_id, started, before_start=True))
            remove_quiet(marker)
            continue

        stdout_path = RESULTS / (job_id + ".stdout")
        stderr_path = RESULTS / (job_id + ".stderr")
        remove_quiet(stdout_path)
        remove_quiet(stderr_path)
        cancelled = False
        timed_out = False
        output_overflow = False
        forced = False
        stuck = False
        returncode = -1
        try:
            with stdout_path.open("wb") as stdout_file, stderr_path.open("wb") as stderr_file:
                proc = subprocess.Popen(["/bin/sh", str(running)], stdout=stdout_file, stderr=stderr_file, start_new_session=True)
                while proc.poll() is None:
                    if marker.exists():
                        cancelled = True
                        break
                    if time.time() - started >= 3600:
                        timed_out = True
                        break
                    if output_size(stdout_path) + output_size(stderr_path) > OUTPUT_LIMIT_BYTES:
                        output_overflow = True
                        break
                    time.sleep(0.5)
                if cancelled or timed_out or output_overflow:
                    forced, stuck = terminate_process_group(proc)
                else:
                    proc.wait()
                if proc.poll() is not None:
                    returncode = proc.returncode

            cap_output_file(stdout_path)
            cap_output_file(stderr_path)
            stdout = tail_text(stdout_path)
            stderr = tail_text(stderr_path)
            notes = []
            if cancelled:
                notes.append("cancellation requested; the worker signaled the direct job process group with SIGTERM")
                if forced:
                    notes.append("process group did not exit within 5 seconds and received SIGKILL")
            if timed_out:
                notes.append("job exceeded the 3600 second worker timeout and was terminated")
            if output_overflow:
                notes.append("job exceeded the 1 MiB captured-output limit and was terminated; output files were truncated")
            if stuck:
                notes.append("process still exists after SIGKILL timeout; worker reported the job instead of waiting forever")
            if cancelled or timed_out or output_overflow or stuck:
                stderr = (stderr + "\n" + "\n".join(notes)).strip()[-20000:]
            status = "cancelled" if cancelled else ("failed" if timed_out or output_overflow or returncode != 0 else "completed")
            payload = {
                "status": status,
                "job_id": job_id,
                "exit_code": returncode,
                "duration_ms": int((time.time() - started) * 1000),
                "stdout": stdout,
                "stderr": stderr,
            }
            if cancelled:
                payload["cancellation"] = "process_group_signaled; descendants outside the process group may survive"
            write_result(job_id, payload)
        except Exception as exc:
            payload = {
                "status": "failed",
                "job_id": job_id,
                "exit_code": -1,
                "duration_ms": int((time.time() - started) * 1000),
                "stdout": tail_text(stdout_path),
                "stderr": str(exc),
            }
            write_result(job_id, payload)
        remove_quiet(running)
        remove_quiet(marker)
    if not found:
        time.sleep(2)

write_result("worker_shutdown", {"status": "stopped", "job_id": "worker_shutdown", "exit_code": 0, "duration_ms": 0, "stdout": "worker stopped", "stderr": ""})
""".trimIndent() + "\n"
}
