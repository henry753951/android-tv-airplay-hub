package io.github.henry753951.airplayremote.audiooutput

import kotlin.math.PI
import kotlin.math.sin

internal class TestTone(private val stereo: Boolean = false) {
    private var frame = 0L

    fun next(frames: Int = 441): ShortArray {
        require(frames in 1..44100)
        return ShortArray(frames * 2).also { pcm ->
            repeat(frames) { i ->
                // A bounded 440 Hz reference tone, audible at the default 25% speaker volume.
                val right = stereo && frame / 44100 % 2 == 1L
                val hz = if (right) 660 else 440
                val sample = (sin(2 * PI * hz * frame++ / 44100) * 8000).toInt().toShort()
                if (!right) pcm[i * 2] = sample
                if (!stereo || right) pcm[i * 2 + 1] = sample
            }
        }
    }
}
