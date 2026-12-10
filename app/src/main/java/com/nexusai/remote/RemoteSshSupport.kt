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
        "mkdir -p $WORKER_DIR/jobs $WORKER_DIR/results $WORKER_DIR/cancel; wpid=\"${'$'}(cat $WORKER_DIR/worker.pid 2>/dev/null)\"; " +
        "if [ -n \"${'$'}wpid\" ] && kill -0 \"${'$'}wpid\" 2>/dev/null; then " +
        "if [ ! -r \"/proc/${'$'}wpid/cmdline\" ]; then echo 'ERROR: worker pid exists but its identity cannot be verified through /proc; inspect it manually before removing the stale pid file' >&2; exit 1; fi; " +
        "wcmd=\"${'$'}(tr '\\0' ' ' < \"/proc/${'$'}wpid/cmdline\" 2>/dev/null)\"; case \"${'$'}wcmd\" in " +
        "*\"/.opua-worker/worker.py\"*) expected=\"3 pid=${'$'}wpid\"; actual=\"${'$'}(cat $WORKER_DIR/worker.version 2>/dev/null)\"; if [ \"${'$'}actual\" = \"${'$'}expected\" ]; then echo worker_already_running; exit 0; fi; echo 'ERROR: compatible-path worker is already running with an older/unknown version; stop it before starting the new worker' >&2; exit 1;; " +
        "*) echo worker_starting_after_stale_pid;; esac; fi; " +
        "nohup python3 $WORKER_DIR/worker.py > $WORKER_DIR/worker.log 2>&1 & echo ${'$'}! > $WORKER_DIR/worker.pid; echo worker_started"

    fun workerStatusCommand(): String =
        "wpid=\"${'$'}(cat $WORKER_DIR/worker.pid 2>/dev/null)\"; if [ -n \"${'$'}wpid\" ] && kill -0 \"${'$'}wpid\" 2>/dev/null; then " +
        "if [ -r \"/proc/${'$'}wpid/cmdline\" ]; then wcmd=\"${'$'}(tr '\\0' ' ' < \"/proc/${'$'}wpid/cmdline\" 2>/dev/null)\"; case \"${'$'}wcmd\" in " +
        "*\"/.opua-worker/worker.py\"*) expected=\"3 pid=${'$'}wpid\"; actual=\"${'$'}(cat $WORKER_DIR/worker.version 2>/dev/null)\"; if [ \"${'$'}actual\" = \"${'$'}expected\" ]; then echo worker_running_verified pid=${'$'}wpid; else echo worker_running_unverified_version pid=${'$'}wpid; fi;; " +
        "*) echo worker_pid_mismatch_or_reused pid=${'$'}wpid;; esac; else echo worker_pid_present_no_procfs pid=${'$'}wpid; fi; " +
        "else echo worker_stopped; fi; echo queued=${'$'}(find $WORKER_DIR/jobs -type f -name 'job_*.sh' 2>/dev/null | wc -l); echo running=${'$'}(find $WORKER_DIR/jobs -type f -name 'job_*.running' 2>/dev/null | wc -l); echo results=${'$'}(find $WORKER_DIR/results -type f -name 'job_*.json' 2>/dev/null | wc -l); tail -20 $WORKER_DIR/worker.log 2>/dev/null || true"

    fun workerJobsCommand(): String =
        "echo queued_begin; for f in $WORKER_DIR/jobs/job_*.sh; do [ -e \"${'$'}f\" ] || continue; basename \"${'$'}f\" .sh; done; echo queued_end; " +
        "echo running_begin; for f in $WORKER_DIR/jobs/job_*.running; do [ -e \"${'$'}f\" ] || continue; id=\"${'$'}(basename \"${'$'}f\" .running)\"; pid=\"${'$'}(awk 'NR==1 {print ${'$'}1}' $WORKER_DIR/jobs/${'$'}id.pid 2>/dev/null)\"; state=no_pid_metadata; if [ -n \"${'$'}pid\" ]; then state=no_live_process; if [ -r \"/proc/${'$'}pid/cmdline\" ]; then cmdline=\"${'$'}(tr '\\0' ' ' < \"/proc/${'$'}pid/cmdline\" 2>/dev/null)\"; case \"${'$'}cmdline\" in *\"${'$'}id.running\"*) state=running_verified;; *) state=pid_present_unverified;; esac; elif kill -0 \"${'$'}pid\" 2>/dev/null; then state=pid_present_no_procfs; fi; fi; if [ \"${'$'}state\" = no_pid_metadata ] && [ ! -f $WORKER_DIR/jobs/${'$'}id.pid ]; then state=untracked_legacy; fi; echo \"${'$'}id state=${'$'}state pid=${'$'}{pid:-none}\"; done; echo running_end; " +
        "echo orphaned_begin; for f in $WORKER_DIR/jobs/job_*.orphaned; do [ -e \"${'$'}f\" ] || continue; basename \"${'$'}f\" .orphaned; done; echo orphaned_end; " +
        "echo cancellation_requests_begin; for f in $WORKER_DIR/cancel/job_*; do [ -e \"${'$'}f\" ] || continue; basename \"${'$'}f\"; done; echo cancellation_requests_end"

    fun workerOutputCommand(jobId: String, maxBytes: Int = 12_000): String {
        require(JOB_ID.matches(jobId)) { "invalid job id" }
        val cap = maxBytes.coerceIn(1_000, 20_000)
        return "echo output_job_id=$jobId; echo stdout_tail_begin; if [ -f $WORKER_DIR/results/$jobId.stdout ]; then tail -c $cap $WORKER_DIR/results/$jobId.stdout 2>/dev/null; else echo '<stdout file not present yet>'; fi; echo; echo stdout_tail_end; " +
            "echo stderr_tail_begin; if [ -f $WORKER_DIR/results/$jobId.stderr ]; then tail -c $cap $WORKER_DIR/results/$jobId.stderr 2>/dev/null; else echo '<stderr file not present yet>'; fi; echo; echo stderr_tail_end; " +
            "echo output_note='bounded raw tail for live inspection; final JSON from ssh_worker_result remains authoritative'"
    }

    fun workerStopCommand(): String =
        "if [ ! -f $WORKER_DIR/worker.pid ]; then echo worker_not_running; exit 0; fi; wpid=\"${'$'}(cat $WORKER_DIR/worker.pid 2>/dev/null)\"; " +
        "if [ -z \"${'$'}wpid\" ] || ! kill -0 \"${'$'}wpid\" 2>/dev/null; then rm -f $WORKER_DIR/worker.pid; echo worker_not_running_stale_pid_removed; exit 0; fi; " +
        "if [ ! -r \"/proc/${'$'}wpid/cmdline\" ]; then echo 'ERROR: worker pid exists but its identity cannot be verified through /proc; not stopping it' >&2; exit 1; fi; " +
        "wcmd=\"${'$'}(tr '\\0' ' ' < \"/proc/${'$'}wpid/cmdline\" 2>/dev/null)\"; case \"${'$'}wcmd\" in " +
        "*\"/.opua-worker/worker.py\"*) kill \"${'$'}wpid\" 2>/dev/null || true; sleep 2; after=\"${'$'}(tr '\\0' ' ' < \"/proc/${'$'}wpid/cmdline\" 2>/dev/null)\"; if kill -0 \"${'$'}wpid\" 2>/dev/null && [ -n \"${'$'}after\" ]; then echo 'ERROR: worker did not exit after SIGTERM; pid file preserved' >&2; exit 1; fi; rm -f $WORKER_DIR/worker.pid; echo worker_stopped;; " +
        "*) rm -f $WORKER_DIR/worker.pid; echo worker_not_running_stale_pid_removed;; esac"

    fun workerSubmitCommand(jobId: String, script: String): String {
        require(JOB_ID.matches(jobId)) { "invalid job id" }
        require(script.isNotBlank()) { "worker script is required" }
        return "mkdir -p $WORKER_DIR/jobs $WORKER_DIR/results && if [ -e $WORKER_DIR/jobs/$jobId.sh ] || [ -e $WORKER_DIR/jobs/$jobId.running ] || [ -e $WORKER_DIR/jobs/$jobId.orphaned ] || [ -e $WORKER_DIR/results/$jobId.json ]; then echo 'ERROR: worker job already exists:$jobId' >&2; exit 1; fi; printf %s ${base64(script)} | base64 -d > $WORKER_DIR/jobs/$jobId.tmp && chmod 700 $WORKER_DIR/jobs/$jobId.tmp && mv $WORKER_DIR/jobs/$jobId.tmp $WORKER_DIR/jobs/$jobId.sh && echo submitted:$jobId"
    }

    fun workerResultCommand(jobId: String): String {
        require(JOB_ID.matches(jobId)) { "invalid job id" }
        return "if [ -f $WORKER_DIR/results/$jobId.json ]; then cat $WORKER_DIR/results/$jobId.json; elif [ -f $WORKER_DIR/jobs/$jobId.sh ] || [ -f $WORKER_DIR/jobs/$jobId.running ]; then echo '{\"status\":\"queued_or_running\",\"job_id\":\"$jobId\"}'; elif [ -f $WORKER_DIR/jobs/$jobId.orphaned ]; then echo '{\"status\":\"orphaned_unmanaged\",\"job_id\":\"$jobId\"}'; else echo '{\"status\":\"missing\",\"job_id\":\"$jobId\"}'; fi"
    }

    fun workerCancelCommand(jobId: String): String {
        require(JOB_ID.matches(jobId)) { "invalid job id" }
        return "mkdir -p $WORKER_DIR/cancel; " +
            "if ! grep -q 'CANCEL = ' $WORKER_DIR/worker.py 2>/dev/null; then echo 'ERROR: installed worker does not support cancellation; reinstall and restart the worker' >&2; exit 1; fi; " +
            "if [ -f $WORKER_DIR/worker.pid ]; then wpid=\"${'$'}(cat $WORKER_DIR/worker.pid 2>/dev/null)\"; if [ -n \"${'$'}wpid\" ] && kill -0 \"${'$'}wpid\" 2>/dev/null; then expected=\"3 pid=${'$'}wpid\"; actual=\"${'$'}(cat $WORKER_DIR/worker.version 2>/dev/null)\"; if [ \"${'$'}actual\" != \"${'$'}expected\" ]; then echo 'ERROR: running worker is an older process; restart it before cancellation' >&2; exit 1; fi; if [ ! -r \"/proc/${'$'}wpid/cmdline\" ]; then echo 'ERROR: running worker identity cannot be verified through /proc; restart it before cancellation' >&2; exit 1; fi; wcmd=\"${'$'}(tr '\\0' ' ' < \"/proc/${'$'}wpid/cmdline\" 2>/dev/null)\"; case \"${'$'}wcmd\" in *\"/.opua-worker/worker.py\"*) ;; *) echo 'ERROR: worker pid does not match the installed worker; restart it before cancellation' >&2; exit 1;; esac; fi; fi; " +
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
WORKER_PROTOCOL_VERSION = 3
JOBS.mkdir(parents=True, exist_ok=True)
RESULTS.mkdir(parents=True, exist_ok=True)
CANCEL.mkdir(parents=True, exist_ok=True)
(ROOT / "worker.version").write_text(str(WORKER_PROTOCOL_VERSION) + " pid=" + str(os.getpid()), encoding="utf-8")


def remove_quiet(path):
    try:
        path.unlink()
    except FileNotFoundError:
        pass


def rename_quiet(source, target):
    try:
        source.rename(target)
        return True
    except FileNotFoundError:
        return False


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


def signal_pid_group(pid, sig):
    try:
        os.killpg(pid, sig)
        return True
    except (ProcessLookupError, PermissionError, OSError):
        try:
            os.kill(pid, sig)
            return True
        except (ProcessLookupError, PermissionError, OSError):
            return False


def process_group_exists(pgid):
    try:
        os.killpg(pgid, 0)
        return True
    except ProcessLookupError:
        return False
    except PermissionError:
        return True
    except OSError:
        return False


def process_or_group_active(proc):
    proc.poll()
    return process_group_exists(proc.pid)


def terminate_process_group(proc):
    signal_group(proc, signal.SIGTERM)
    deadline = time.time() + 5
    while process_or_group_active(proc) and time.time() < deadline:
        time.sleep(0.1)
    forced = False
    if process_or_group_active(proc):
        forced = True
        signal_group(proc, signal.SIGKILL)
        deadline = time.time() + 3
        while process_or_group_active(proc) and time.time() < deadline:
            time.sleep(0.1)
    return forced, process_or_group_active(proc)


def proc_cmdline(pid):
    try:
        return (pathlib.Path("/proc") / str(pid) / "cmdline").read_bytes()
    except (FileNotFoundError, PermissionError, OSError):
        return b""


def pid_matches_job(pid, job_id):
    return (job_id + ".running").encode() in proc_cmdline(pid)


def pid_state(pid):
    try:
        stat = (pathlib.Path("/proc") / str(pid) / "stat").read_text(encoding="utf-8", errors="replace")
        after_comm = stat.rpartition(") ")[2]
        return after_comm.split()[0] if after_comm else ""
    except (FileNotFoundError, PermissionError, OSError, IndexError):
        return ""


def tracked_process_active(pid, job_id):
    if not pid_matches_job(pid, job_id):
        return False
    if pid_state(pid) == "Z":
        return False
    try:
        os.killpg(pid, 0)
        return True
    except (ProcessLookupError, PermissionError, OSError):
        try:
            os.kill(pid, 0)
            return pid_state(pid) != "Z"
        except (ProcessLookupError, PermissionError, OSError):
            return False


def tracked_or_group_active(pid, job_id):
    if tracked_process_active(pid, job_id):
        return True
    return process_group_exists(pid)


def terminate_tracked_group(pid, job_id):
    if not pid_matches_job(pid, job_id):
        return False, False
    signal_pid_group(pid, signal.SIGTERM)
    deadline = time.time() + 5
    while tracked_or_group_active(pid, job_id) and time.time() < deadline:
        time.sleep(0.1)
    forced = False
    if tracked_or_group_active(pid, job_id):
        forced = True
        signal_pid_group(pid, signal.SIGKILL)
        deadline = time.time() + 3
        while tracked_or_group_active(pid, job_id) and time.time() < deadline:
            time.sleep(0.1)
    return forced, tracked_or_group_active(pid, job_id)


def write_pid_file(path, pid, started):
    tmp = path.with_suffix(path.suffix + ".tmp")
    tmp.write_text(str(pid) + " " + ("%.3f" % started) + "\n", encoding="utf-8")
    tmp.replace(path)


def read_pid_file(path):
    try:
        parts = path.read_text(encoding="utf-8").split()
        pid = int(parts[0])
        started = float(parts[1]) if len(parts) > 1 else time.time()
        if pid < 2:
            return None
        return pid, started
    except (FileNotFoundError, ValueError, IndexError, OSError):
        return None


def read_exit_code(path):
    try:
        return int(path.read_text(encoding="utf-8").strip())
    except (FileNotFoundError, ValueError, OSError):
        return None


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


def finish_job(job_id, running, marker, pid_path, exit_code_path, started, stdout_path, stderr_path,
               cancelled, timed_out, output_overflow, forced, stuck, returncode, recovered=False):
    cap_output_file(stdout_path)
    cap_output_file(stderr_path)
    stdout = tail_text(stdout_path)
    stderr = tail_text(stderr_path)
    notes = []
    if recovered:
        notes.append("worker recovered this running job after restart; process identity was verified through /proc before managing it")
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
    if returncode is None and not (cancelled or timed_out or output_overflow):
        notes.append("job exit code is unavailable because the worker was not its parent when it finished or the wrapper was killed before writing it")
    if cancelled or timed_out or output_overflow or stuck or (returncode is None and recovered):
        stderr = (stderr + "\n" + "\n".join(notes)).strip()[-20000:]
    if cancelled:
        status = "cancelled"
    elif timed_out or output_overflow or stuck:
        status = "failed"
    elif returncode is None:
        status = "interrupted"
    elif returncode == 0:
        status = "completed"
    else:
        status = "failed"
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
    if recovered:
        payload["recovered"] = True
    write_result(job_id, payload)
    remove_quiet(running)
    remove_quiet(pid_path)
    remove_quiet(exit_code_path)
    remove_quiet(marker)


def orphan_legacy_running_job(job_id, running, reason):
    orphaned = running.with_suffix(".orphaned")
    rename_quiet(running, orphaned)
    write_result(job_id, {
        "status": "interrupted",
        "job_id": job_id,
        "exit_code": None,
        "duration_ms": 0,
        "stdout": tail_text(RESULTS / (job_id + ".stdout")),
        "stderr": reason + "; script preserved as " + orphaned.name + " for manual inspection",
    })


def monitor_recovered_job(job_id, running, marker, pid, started):
    stdout_path = RESULTS / (job_id + ".stdout")
    stderr_path = RESULTS / (job_id + ".stderr")
    pid_path = JOBS / (job_id + ".pid")
    exit_code_path = RESULTS / (job_id + ".exitcode")
    cancelled = False
    timed_out = False
    output_overflow = False
    forced = False
    stuck = False
    while tracked_process_active(pid, job_id):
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
        forced, stuck = terminate_tracked_group(pid, job_id)
    returncode = read_exit_code(exit_code_path)
    finish_job(job_id, running, marker, pid_path, exit_code_path, started, stdout_path, stderr_path,
               cancelled, timed_out, output_overflow, forced, stuck, returncode, recovered=True)


def recover_interrupted_jobs():
    for running in sorted(JOBS.glob("job_*.running")):
        job_id = running.stem
        marker = CANCEL / job_id
        pid_path = JOBS / (job_id + ".pid")
        info = read_pid_file(pid_path)
        if info is None:
            orphan_legacy_running_job(
                job_id,
                running,
                "worker restarted but this job has no PID metadata, so it cannot be safely managed or cancelled; it may still be running externally",
            )
            remove_quiet(marker)
            continue
        pid, started = info
        if not pid_matches_job(pid, job_id):
            exit_code_path = RESULTS / (job_id + ".exitcode")
            returncode = read_exit_code(exit_code_path)
            if returncode is not None:
                finish_job(
                    job_id,
                    running,
                    marker,
                    pid_path,
                    exit_code_path,
                    started,
                    RESULTS / (job_id + ".stdout"),
                    RESULTS / (job_id + ".stderr"),
                    cancelled=False,
                    timed_out=False,
                    output_overflow=False,
                    forced=False,
                    stuck=False,
                    returncode=returncode,
                    recovered=True,
                )
            else:
                orphan_legacy_running_job(
                    job_id,
                    running,
                    "worker restarted and the recorded process is no longer verifiably running; final exit code is unavailable",
                )
                remove_quiet(pid_path)
                remove_quiet(exit_code_path)
                remove_quiet(marker)
            continue
        monitor_recovered_job(job_id, running, marker, pid, started)


def run_new_job(path):
    job_id = path.stem
    marker = CANCEL / job_id
    started = time.time()
    if marker.exists():
        remove_quiet(path)
        write_result(job_id, cancelled_payload(job_id, started, before_start=True))
        remove_quiet(marker)
        return

    running = path.with_suffix(".running")
    try:
        path.rename(running)
    except FileNotFoundError:
        return

    if marker.exists():
        remove_quiet(running)
        write_result(job_id, cancelled_payload(job_id, started, before_start=True))
        remove_quiet(marker)
        return

    stdout_path = RESULTS / (job_id + ".stdout")
    stderr_path = RESULTS / (job_id + ".stderr")
    pid_path = JOBS / (job_id + ".pid")
    exit_code_path = RESULTS / (job_id + ".exitcode")
    remove_quiet(stdout_path)
    remove_quiet(stderr_path)
    remove_quiet(exit_code_path)
    cancelled = False
    timed_out = False
    output_overflow = False
    forced = False
    stuck = False
    returncode = None
    proc = None
    try:
        with stdout_path.open("wb") as stdout_file, stderr_path.open("wb") as stderr_file:
            wrapper = "/bin/sh \"${'$'}1\"; code=${'$'}?; printf '%s' \"${'$'}code\" > \"${'$'}2\"; exit \"${'$'}code\""
            proc = subprocess.Popen(
                ["/bin/sh", "-c", wrapper, "opua-worker", str(running), str(exit_code_path)],
                stdout=stdout_file,
                stderr=stderr_file,
                start_new_session=True,
            )
            write_pid_file(pid_path, proc.pid, started)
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
            if returncode is None:
                returncode = read_exit_code(exit_code_path)

        finish_job(job_id, running, marker, pid_path, exit_code_path, started, stdout_path, stderr_path,
                   cancelled, timed_out, output_overflow, forced, stuck, returncode)
    except Exception as exc:
        if proc is not None and proc.poll() is None:
            terminate_process_group(proc)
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
        remove_quiet(pid_path)
        remove_quiet(exit_code_path)
        remove_quiet(marker)


while not STOP.exists():
    found = False
    recover_interrupted_jobs()
    for path in sorted(JOBS.glob("job_*.sh")):
        found = True
        run_new_job(path)
    if not found:
        time.sleep(2)

write_result("worker_shutdown", {"status": "stopped", "job_id": "worker_shutdown", "exit_code": 0, "duration_ms": 0, "stdout": "worker stopped", "stderr": ""})
""".trimIndent() + "\n"
}
