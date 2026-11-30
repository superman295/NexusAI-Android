package com.phoneuse.remote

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
        return "mkdir -p $WORKER_DIR/jobs $WORKER_DIR/results && printf %s $encoded | base64 -d > $WORKER_DIR/worker.py && chmod 700 $WORKER_DIR/worker.py && echo worker_installed"
    }

    fun workerStartCommand(): String =
        "mkdir -p $WORKER_DIR/jobs $WORKER_DIR/results; if [ -f $WORKER_DIR/worker.pid ] && kill -0 ${'$'}(cat $WORKER_DIR/worker.pid) 2>/dev/null; then echo worker_already_running; else nohup python3 $WORKER_DIR/worker.py > $WORKER_DIR/worker.log 2>&1 & echo ${'$'}! > $WORKER_DIR/worker.pid; echo worker_started; fi"

    fun workerStatusCommand(): String =
        "if [ -f $WORKER_DIR/worker.pid ] && kill -0 ${'$'}(cat $WORKER_DIR/worker.pid) 2>/dev/null; then echo worker_running pid=${'$'}(cat $WORKER_DIR/worker.pid); else echo worker_stopped; fi; echo queued=${'$'}(find $WORKER_DIR/jobs -type f 2>/dev/null | wc -l); echo results=${'$'}(find $WORKER_DIR/results -type f 2>/dev/null | wc -l); tail -20 $WORKER_DIR/worker.log 2>/dev/null || true"

    fun workerStopCommand(): String =
        "if [ -f $WORKER_DIR/worker.pid ]; then kill ${'$'}(cat $WORKER_DIR/worker.pid) 2>/dev/null || true; rm -f $WORKER_DIR/worker.pid; echo worker_stopped; else echo worker_not_running; fi"

    fun workerSubmitCommand(jobId: String, script: String): String {
        require(JOB_ID.matches(jobId)) { "invalid job id" }
        require(script.isNotBlank()) { "worker script is required" }
        return "mkdir -p $WORKER_DIR/jobs && printf %s ${base64(script)} | base64 -d > $WORKER_DIR/jobs/$jobId.sh && chmod 700 $WORKER_DIR/jobs/$jobId.sh && echo submitted:$jobId"
    }

    fun workerResultCommand(jobId: String): String {
        require(JOB_ID.matches(jobId)) { "invalid job id" }
        return "if [ -f $WORKER_DIR/results/$jobId.json ]; then cat $WORKER_DIR/results/$jobId.json; elif [ -f $WORKER_DIR/jobs/$jobId.sh ] || [ -f $WORKER_DIR/jobs/$jobId.running ]; then echo '{\"status\":\"queued_or_running\",\"job_id\":\"$jobId\"}'; else echo '{\"status\":\"missing\",\"job_id\":\"$jobId\"}'; fi"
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
import subprocess
import time

ROOT = pathlib.Path.home() / ".opua-worker"
JOBS = ROOT / "jobs"
RESULTS = ROOT / "results"
STOP = ROOT / "stop"
JOBS.mkdir(parents=True, exist_ok=True)
RESULTS.mkdir(parents=True, exist_ok=True)

def write_result(job_id, payload):
    out = RESULTS / (job_id + ".json")
    tmp = RESULTS / (job_id + ".tmp")
    tmp.write_text(json.dumps(payload, ensure_ascii=False), encoding="utf-8")
    tmp.replace(out)

while not STOP.exists():
    found = False
    for path in sorted(JOBS.glob("job_*.sh")):
        found = True
        job_id = path.stem
        running = path.with_suffix(".running")
        try:
            path.rename(running)
        except FileNotFoundError:
            continue
        started = time.time()
        try:
            proc = subprocess.run(["/bin/sh", str(running)], capture_output=True, text=True, timeout=3600)
            payload = {
                "status": "completed" if proc.returncode == 0 else "failed",
                "job_id": job_id,
                "exit_code": proc.returncode,
                "duration_ms": int((time.time() - started) * 1000),
                "stdout": proc.stdout[-20000:],
                "stderr": proc.stderr[-20000:],
            }
        except Exception as exc:
            payload = {
                "status": "failed",
                "job_id": job_id,
                "exit_code": -1,
                "duration_ms": int((time.time() - started) * 1000),
                "stdout": "",
                "stderr": str(exc),
            }
        write_result(job_id, payload)
        try:
            running.unlink()
        except FileNotFoundError:
            pass
    if not found:
        time.sleep(2)

write_result("worker_shutdown", {"status": "stopped", "job_id": "worker_shutdown", "exit_code": 0, "duration_ms": 0, "stdout": "worker stopped", "stderr": ""})
""".trimIndent() + "\n"
}
