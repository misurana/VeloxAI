package com.velox.ai.voice

import kotlin.math.sqrt

internal object SpeakerScore {
    // Provisional operating point. Calibrate with held-out owner and impostor samples.
    const val MIN = 0.60f
    fun unit(v: FloatArray): FloatArray {
        val norm = sqrt(v.sumOf { it.toDouble() * it })
        require(v.isNotEmpty() && norm.isFinite() && norm > 1e-8)
        return FloatArray(v.size) { (v[it] / norm).toFloat() }
    }
    fun matches(a: FloatArray, b: FloatArray): Boolean =
        a.isNotEmpty() && a.size == b.size &&
            a.indices.sumOf { a[it].toDouble() * b[it] } >= MIN
    fun centroid(samples: List<FloatArray>): FloatArray {
        require(samples.size == 5 && samples.all { it.size == samples.first().size })
        return unit(FloatArray(samples.first().size) { i -> samples.sumOf { it[i].toDouble() }.toFloat() })
    }
}

/** One instance per microphone session. Accept only complete 100 ms frames.
 * No partial transcript, amplitude callback, or network event before acceptance. */
internal class OwnerGate(
    private val rate: Int,
    private val verify: (ByteArray) -> Boolean,
    private val accepted: (ByteArray) -> Unit
) {
    private val frame = rate / 5
    private val data = ByteArray(frame * 125)
    private var count = 0
    private var voiced = 0
    private var quiet = 0
    private var overflow = false
    private var tail = 0

    fun reset() {
        data.fill(0)
        count = 0
        quiet = 0
        voiced = 0
        tail = 0
        overflow = false
    }

    fun push(bytes: ByteArray, length: Int) {
        require(length in 0..bytes.size)
        var offset = 0
        while (offset < length) {
            val n = minOf(frame - tail, length - offset)
            bytes.copyInto(data, count * frame + tail, offset, offset + n)
            offset += n
            tail += n
            if (tail < frame) continue
            tail = 0
            val speech = loud(data, count * frame, frame)
            if (!speech && count == 0 && !overflow) continue
            if (speech) { voiced++; quiet = 0 } else quiet++
            if (overflow) {
                if (quiet >= 6) reset()
                continue
            }
            count++
            if (quiet >= 6) {
                val clip = if (voiced >= 6) data.copyOf((count - quiet) * frame) else null
                reset()
                if (clip != null && runCatching { verify(clip) }.getOrDefault(false)) accepted(clip)
            } else if (count == 125) {
                reset()
                overflow = true // discard until silence, never accept a suffix
            }
        }
    }

    companion object {
        fun loud(b: ByteArray, start: Int, size: Int): Boolean {
            var sum = 0L
            for (i in start until start + size step 2) {
                val s = (b[i].toInt() and 255) or (b[i + 1].toInt() shl 8)
                sum += s * s
            }
            return sum > 240L * 240 * (size / 2)
        }
    }
}
