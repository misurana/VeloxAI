package com.velox.ai.voice

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractor
import com.k2fsa.sherpa.onnx.SpeakerEmbeddingExtractorConfig
import kotlinx.coroutines.*
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal object OwnerVoice {
    private const val KEY = "eres2net-v1"
    private var engine: SpeakerEmbeddingExtractor? = null
    private var storage: android.content.SharedPreferences? = null

    @Synchronized private fun prefs(ctx: Context) = storage ?: EncryptedSharedPreferences.create(
        ctx.applicationContext, "jaanu_owner", MasterKey.Builder(ctx.applicationContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    ).also { storage = it }

    fun registered(ctx: Context) = runCatching { prefs(ctx).contains(KEY) }.getOrDefault(false)
    fun save(ctx: Context, v: FloatArray) {
        check(prefs(ctx).edit().putString(KEY, v.joinToString(",")).commit())
    }
    fun forget(ctx: Context) { check(prefs(ctx).edit().remove(KEY).commit()) }

    @Synchronized fun embed(ctx: Context, pcm: ByteArray, rate: Int): FloatArray {
        val model = engine ?: SpeakerEmbeddingExtractor(ctx.assets,
            SpeakerEmbeddingExtractorConfig(model = "owner.onnx", numThreads = 2, debug = false, provider = "cpu")
        ).also { engine = it }
        val shorts = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val samples = FloatArray(shorts.remaining()) { shorts.get() / 32768f }
        val stream = model.createStream()
        try {
            stream.acceptWaveform(samples, rate)
            stream.inputFinished()
            check(model.isReady(stream))
            return SpeakerScore.unit(model.compute(stream))
        } finally { stream.release() }
    }

    fun gate(ctx: Context, rate: Int, out: (ByteArray) -> Unit) = OwnerGate(rate, { clip ->
        val saved = prefs(ctx).getString(KEY, null)
        if (saved == null) false else {
            val reference = saved.split(',').map { it.toFloat() }.toFloatArray()
            // Check overlapping windows so a long introduction cannot unlock the rest of a turn.
            val window = minOf(clip.size, 4 * rate)
            var offset = 0
            var ok = true
            while (ok) {
                ok = SpeakerScore.matches(reference, embed(ctx, clip.copyOfRange(offset, offset + window), rate))
                if (offset + window == clip.size) break
                offset = minOf(offset + 2 * rate, clip.size - window)
            }
            ok && prefs(ctx).getString(KEY, null) == saved
        }
    }, out)

    @android.annotation.SuppressLint("MissingPermission")
    suspend fun capture(seconds: Int = 0, consume: (ByteArray, Int) -> Unit) = withContext(Dispatchers.IO) {
        val rate = 16000
        val channel = AudioFormat.CHANNEL_IN_MONO
        val format = AudioFormat.ENCODING_PCM_16BIT
        val recorder = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, channel, format,
            maxOf(rate * 2, AudioRecord.getMinBufferSize(rate, channel, format)))
        val buf = ByteArray(3200)
        try {
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            var total = 0
            while (seconds == 0 || total < seconds * rate * 2) {
                ensureActive()
                val n = recorder.read(buf, 0, buf.size)
                check(n > 0)
                total += n
                consume(buf, n)
            }
        } finally {
            runCatching { recorder.stop() }
            recorder.release()
            buf.fill(0)
        }
    }

    suspend fun sample(ctx: Context, progress: (Float) -> Unit): FloatArray = withContext(Dispatchers.IO) {
        val pcm = ByteArray(4 * 32000)
        var size = 0
        try {
            capture(4) { b, n ->
                val take = minOf(n, pcm.size - size)
                b.copyInto(pcm, size, 0, take)
                size += take
                progress(size.toFloat() / pcm.size)
            }
            require((0 until 40).count { OwnerGate.loud(pcm, it * 3200, 3200) } >= 12)
            embed(ctx, pcm, 16000)
        } finally { pcm.fill(0) }
    }
}
