package com.velox.ai.voice

import org.junit.Test

class OwnerGateTest {
    @Test fun localChecks() {
        val voice = ByteArray(3200) { 12 }
        val silence = ByteArray(3200)
        var calls = 0
        var accept = false
        var broken = false
        val gate = OwnerGate(16000, { check(!broken); accept }) { calls++ }
        fun say(n: Int) {
            repeat(n) { gate.push(voice, voice.size) }
            repeat(6) { gate.push(silence, silence.size) }
        }
        say(18)
        check(calls == 0)
        accept = true
        say(4)
        say(150)
        check(calls == 0)
        broken = true
        say(15)
        check(calls == 0)
        broken = false
        repeat(20) { gate.push(voice, 1600) }
        check(calls == 0)
        say(0)
        check(calls == 1)
        val a = SpeakerScore.unit(floatArrayOf(3f,4f))
        check(SpeakerScore.matches(a, SpeakerScore.centroid(List(5) { a })))
        check(!SpeakerScore.matches(a, floatArrayOf(-0.8f,0.6f)))
        check(!SpeakerScore.matches(a, floatArrayOf(Float.NaN,1f)))
        check(runCatching { SpeakerScore.unit(floatArrayOf(0f)) }.isFailure)
    }
}
