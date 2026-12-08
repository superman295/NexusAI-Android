package com.nexusai.studio

import kotlinx.serialization.Serializable
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

@Serializable
data class StudioAsset(
    val name: String,
    val kind: String, // image, audio, subtitle, video
    val path: String,
    val bytes: Long,
)

@Serializable
data class SubtitleCue(
    val startSec: Double,
    val endSec: Double,
    val text: String,
)

/**
 * Integrated Creative Studio Engine:
 * - Generates real SVG vector artwork/thumbnails
 * - Generates real SRT subtitle tracks
 * - Generates real PCM WAV audio narration/beds
 * - Produces real playable MP4 videos using FFmpeg (via Termux or local runtime shell)
 * - Manages all generated studio assets on disk.
 */
class CreativeStudioEngine(
    private val workspaceDir: File,
    private val commandRunner: suspend (command: String, workdir: File) -> Pair<Int, String>,
) {
    init {
        workspaceDir.mkdirs()
    }

    fun generateSvgImage(
        filename: String,
        title: String,
        subtitle: String = "",
        bgHex: String = "#0F172A",
        accentHex: String = "#22D3EE",
        width: Int = 1280,
        height: Int = 720,
    ): StudioAsset {
        val safeName = sanitizeName(filename, ".svg")
        val out = File(workspaceDir, safeName)
        val escTitle = xmlEscape(title)
        val escSub = xmlEscape(subtitle)
        val svg = """
            |<svg xmlns="http://www.w3.org/2000/svg" width="$width" height="$height" viewBox="0 0 $width $height">
            |  <defs>
            |    <linearGradient id="bg" x1="0%" y1="0%" x2="100%" y2="100%">
            |      <stop offset="0%" stop-color="$bgHex"/>
            |      <stop offset="100%" stop-color="#1E1B4B"/>
            |    </linearGradient>
            |  </defs>
            |  <rect width="100%" height="100%" fill="url(#bg)"/>
            |  <rect x="64" y="64" width="${width - 128}" height="${height - 128}" rx="28" fill="none" stroke="$accentHex" stroke-width="4" opacity="0.6"/>
            |  <text x="110" y="${height / 2 - 20}" fill="#F8FAFC" font-family="sans-serif" font-size="64" font-weight="bold">$escTitle</text>
            |  <text x="110" y="${height / 2 + 56}" fill="$accentHex" font-family="sans-serif" font-size="34">$escSub</text>
            |</svg>
        """.trimMargin()
        out.writeText(svg)
        return StudioAsset(out.name, "image", out.absolutePath, out.length())
    }

    fun generateSubtitlesSrt(filename: String, cues: List<SubtitleCue>): StudioAsset {
        val safeName = sanitizeName(filename, ".srt")
        val out = File(workspaceDir, safeName)
        val body = buildString {
            cues.forEachIndexed { idx, cue ->
                append(idx + 1).append('\n')
                append(formatSrtTime(cue.startSec)).append(" --> ").append(formatSrtTime(cue.endSec)).append('\n')
                append(cue.text.trim()).append("\n\n")
            }
        }
        out.writeText(body)
        return StudioAsset(out.name, "subtitle", out.absolutePath, out.length())
    }

    /** Generates a real 16-bit PCM WAV audio file (usable as narration bed or tone cue without external deps). */
    fun generateAudioWav(filename: String, durationSec: Double = 3.0, frequencyHz: Double = 440.0, sampleRate: Int = 16000): StudioAsset {
        val safeName = sanitizeName(filename, ".wav")
        val out = File(workspaceDir, safeName)
        val clampedDur = durationSec.coerceIn(0.5, 60.0)
        val numSamples = (clampedDur * sampleRate).toInt()
        val dataBytes = numSamples * 2
        val baos = ByteArrayOutputStream(44 + dataBytes)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + dataBytes)
            put("WAVE".toByteArray())
            put("fmt ".toByteArray())
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(1) // mono
            putInt(sampleRate)
            putInt(sampleRate * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray())
            putInt(dataBytes)
        }
        baos.write(header.array())
        val sampleBuf = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until numSamples) {
            val env = if (i < 800) i / 800.0 else if (i > numSamples - 800) (numSamples - i) / 800.0 else 1.0
            val v = (sin(2.0 * PI * frequencyHz * i / sampleRate) * 12000.0 * env).toInt().toShort()
            sampleBuf.clear()
            sampleBuf.putShort(v)
            baos.write(sampleBuf.array())
        }
        out.writeBytes(baos.toByteArray())
        return StudioAsset(out.name, "audio", out.absolutePath, out.length())
    }

    /**
     * Produces a real playable MP4 video using FFmpeg (combining visual frames, generated or supplied WAV audio,
     * and optional SRT subtitle track muxed as mov_text).
     */
    suspend fun produceVideoMp4(
        filename: String,
        durationSec: Int = 3,
        width: Int = 640,
        height: Int = 360,
        bgColor: String = "0x0F172A",
        audioFile: File? = null,
        subtitleFile: File? = null,
    ): Pair<StudioAsset?, String> {
        val safeName = sanitizeName(filename, ".mp4")
        val outFile = File(workspaceDir, safeName)
        val dur = durationSec.coerceIn(1, 120)
        val safeW = (width.coerceIn(64, 3840) / 2) * 2
        val safeH = (height.coerceIn(64, 2160) / 2) * 2
        val safeColor = bgColor.trim()
        if (!BG_COLOR_REGEX.matches(safeColor)) {
            return null to "ERROR: invalid bg_color '$bgColor'; expected hex (0xRRGGBB or #RRGGBB) or color name."
        }
        val wav = audioFile ?: File(generateAudioWav(safeName.removeSuffix(".mp4") + "_audio.wav", dur.toDouble()).path)

        val lavfiInput = "color=c=$safeColor:s=${safeW}x${safeH}:d=$dur"
        val cmd = buildString {
            append("ffmpeg -y -f lavfi -i ").append(shellQuote(lavfiInput))
                .append(" -i ").append(shellQuote(wav.absolutePath))
            if (subtitleFile != null && subtitleFile.isFile) {
                append(" -i ").append(shellQuote(subtitleFile.absolutePath))
                append(" -c:v libx264 -pix_fmt yuv420p -c:a aac -c:s mov_text -shortest ")
            } else {
                append(" -c:v libx264 -pix_fmt yuv420p -c:a aac -shortest ")
            }
            append(shellQuote(outFile.absolutePath))
        }
        val (exitCode, out) = commandRunner(cmd, workspaceDir)
        if (exitCode != 0 || !outFile.isFile || outFile.length() == 0L) {
            return null to "ERROR: ffmpeg failed (exit=$exitCode): ${out.take(500)}"
        }
        val asset = StudioAsset(outFile.name, "video", outFile.absolutePath, outFile.length())
        return asset to "Created MP4 video ${asset.name} (${asset.bytes} bytes) at ${asset.path}"
    }

    /** Extracts a real JPEG frame with FFmpeg; fails honestly instead of returning a placeholder. */
    suspend fun extractVideoThumbnail(inputVideo: String, outputName: String, timeSec: Double = 1.0): Pair<StudioAsset?, String> {
        val input = File(inputVideo)
        if (!input.isFile) return null to "ERROR: input video not found: $inputVideo"
        val outFile = File(workspaceDir, sanitizeName(outputName, ".jpg"))
        val cmd = "ffmpeg -y -ss ${timeSec.coerceIn(0.0, 3600.0)} -i ${shellQuote(input.absolutePath)} -frames:v 1 -q:v 3 ${shellQuote(outFile.absolutePath)}"
        val (exit, log) = commandRunner(cmd, workspaceDir)
        if (exit != 0 || !outFile.isFile || outFile.length() == 0L) return null to "ERROR: ffmpeg thumbnail failed (exit=$exit): ${log.take(400)}"
        val asset = StudioAsset(outFile.name, "image", outFile.absolutePath, outFile.length())
        return asset to "Created thumbnail ${asset.name} (${asset.bytes} bytes) at ${asset.path}"
    }

    /** Cuts a real video segment and re-encodes it so the requested start is accurate even between keyframes. */
    suspend fun cutVideoClip(inputVideo: String, outputName: String, startSec: Double, durationSec: Double): Pair<StudioAsset?, String> {
        val input = File(inputVideo)
        if (!input.isFile) return null to "ERROR: input video not found: $inputVideo"
        val duration = durationSec.coerceIn(0.2, 600.0)
        val outFile = File(workspaceDir, sanitizeName(outputName, ".mp4"))
        val cmd = "ffmpeg -y -i ${shellQuote(input.absolutePath)} -ss ${startSec.coerceIn(0.0, 3600.0)} -t $duration -c:v libx264 -pix_fmt yuv420p -c:a aac -movflags +faststart ${shellQuote(outFile.absolutePath)}"
        val (exit, log) = commandRunner(cmd, workspaceDir)
        if (exit != 0 || !outFile.isFile || outFile.length() == 0L) return null to "ERROR: ffmpeg cut failed (exit=$exit): ${log.take(400)}"
        val asset = StudioAsset(outFile.name, "video", outFile.absolutePath, outFile.length())
        return asset to "Created cut clip ${asset.name} (${asset.bytes} bytes) at ${asset.path}"
    }

    /** Converts a horizontal/long-form segment into a real vertical 9:16 short using FFmpeg crop+scale. */
    suspend fun createVerticalShort(inputVideo: String, outputName: String, startSec: Double, durationSec: Double = 30.0, width: Int = 720, height: Int = 1280): Pair<StudioAsset?, String> {
        val input = File(inputVideo)
        if (!input.isFile) return null to "ERROR: input video not found: $inputVideo"
        val w = (width.coerceIn(240, 1080) / 2) * 2
        val h = (height.coerceIn(426, 1920) / 2) * 2
        val duration = durationSec.coerceIn(1.0, 180.0)
        val outFile = File(workspaceDir, sanitizeName(outputName, ".mp4"))
        val vf = "crop=in_h*9/16:in_h,scale=$w:$h"
        val cmd = "ffmpeg -y -i ${shellQuote(input.absolutePath)} -ss ${startSec.coerceIn(0.0, 3600.0)} -t $duration -vf ${shellQuote(vf)} -c:v libx264 -pix_fmt yuv420p -c:a aac -movflags +faststart ${shellQuote(outFile.absolutePath)}"
        val (exit, log) = commandRunner(cmd, workspaceDir)
        if (exit != 0 || !outFile.isFile || outFile.length() == 0L) return null to "ERROR: ffmpeg vertical short failed (exit=$exit): ${log.take(400)}"
        val asset = StudioAsset(outFile.name, "video", outFile.absolutePath, outFile.length())
        return asset to "Created vertical short ${asset.name} (${asset.bytes} bytes) at ${asset.path}"
    }

    fun listAssets(): List<StudioAsset> = workspaceDir.listFiles()
        ?.filter { it.isFile }
        ?.sortedByDescending { it.lastModified() }
        ?.map { f ->
            val kind = when (f.extension.lowercase()) {
                "mp4", "mkv", "webm" -> "video"
                "wav", "mp3", "m4a" -> "audio"
                "srt", "vtt" -> "subtitle"
                else -> "image"
            }
            StudioAsset(f.name, kind, f.absolutePath, f.length())
        }
        .orEmpty()

    private fun sanitizeName(name: String, ext: String): String {
        val clean = name.replace(Regex("[^a-zA-Z0-9._-]"), "_").trim('_').ifEmpty { "asset" }
        return if (clean.endsWith(ext, ignoreCase = true)) clean else clean + ext
    }

    private fun xmlEscape(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun formatSrtTime(sec: Double): String {
        val totalMs = (sec.coerceAtLeast(0.0) * 1000).toLong()
        val h = totalMs / 3_600_000
        val m = (totalMs % 3_600_000) / 60_000
        val s = (totalMs % 60_000) / 1000
        val ms = totalMs % 1000
        return String.format("%02d:%02d:%02d,%03d", h, m, s, ms)
    }

    private fun shellQuote(s: String): String = "'" + s.replace("'", "'\"'\"'") + "'"

    companion object {
        private val BG_COLOR_REGEX = Regex("""^(0x[0-9A-Fa-f]{6}|#[0-9A-Fa-f]{6}|[A-Za-z]{3,20})$""")
    }
}
