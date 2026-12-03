package com.example.data

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/**
 * Records AAC audio (.m4a) locally in app cache for secure upload to the Cloud Run
 * Speech-to-Text V2 / Gemini backend. Never writes to shared external storage.
 */
class VoiceAudioRecorder(
  private val context: Context,
) {
  private var recorder: MediaRecorder? = null
  private var outputFile: File? = null
  private var startedAtMillis: Long = 0L

  val isRecording: Boolean
    get() = recorder != null

  fun start(): Result<File> = runCatching {
    cancel()
    val file = File(context.cacheDir, "voice_task_${System.currentTimeMillis()}.m4a")
    val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      MediaRecorder(context)
    } else {
      @Suppress("DEPRECATION")
      MediaRecorder()
    }
    mr.apply {
      setAudioSource(MediaRecorder.AudioSource.MIC)
      setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
      setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
      setAudioSamplingRate(16_000)
      setAudioEncodingBitRate(64_000)
      setMaxDuration(120_000)
      setOutputFile(file.absolutePath)
      prepare()
      start()
    }
    recorder = mr
    outputFile = file
    startedAtMillis = System.currentTimeMillis()
    file
  }.onFailure {
    cancel()
  }

  fun stop(): Result<Pair<File, Long>> = runCatching {
    val active = recorder ?: throw IllegalStateException("Recorder is not active.")
    val file = outputFile ?: throw IllegalStateException("No audio file found.")
    val durationMs = (System.currentTimeMillis() - startedAtMillis).coerceAtLeast(0L)
    try {
      active.stop()
    } finally {
      active.release()
      recorder = null
    }
    require(file.exists() && file.length() > 0L) {
      "Recorded audio file is empty. Please speak clearly and try again."
    }
    file to durationMs
  }

  fun cancel() {
    runCatching { recorder?.stop() }
    runCatching { recorder?.release() }
    recorder = null
    outputFile?.let { runCatching { it.delete() } }
    outputFile = null
    startedAtMillis = 0L
  }

  fun release() {
    cancel()
  }
}
