package com.example.voicechanger

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Lightweight real-time DSP voice processor:
 * - Granular circular delay-line pitch shifter (no external libraries required)
 * - Ring modulation for Robot effect
 * - Feedback delay line for Echo
 * - Soft-clipping overdrive for Monster effect
 */
class VoiceProcessor(private val sampleRate: Int = 44100) {

    @Volatile
    var pitchFactor: Float = 1.0f

    @Volatile
    var echoMix: Float = 0.0f

    @Volatile
    var robotFreq: Float = 0.0f

    @Volatile
    var distortion: Float = 0.0f

    // Pitch shifter circular buffer (~90 ms window)
    private val pitchBufSize = 4096
    private val pitchBuf = FloatArray(pitchBufSize)
    private var pitchWritePos = 0
    private var grainPhase = 0.0f
    private val windowSamples = 1024.0f

    // Echo delay buffer (~350 ms)
    private val echoBufSize = (sampleRate * 0.35f).toInt()
    private val echoBuf = FloatArray(echoBufSize)
    private var echoPos = 0

    // Robot ring-mod oscillator phase
    private var oscPhase = 0.0

    fun applyEffect(effect: VoiceEffect) {
        pitchFactor = effect.pitchFactor
        echoMix = effect.echoMix
        robotFreq = effect.robotFreq
        distortion = effect.distortion
    }

    fun reset() {
        pitchBuf.fill(0f)
        echoBuf.fill(0f)
        pitchWritePos = 0
        grainPhase = 0f
        echoPos = 0
        oscPhase = 0.0
    }

    fun process(buffer: ShortArray, count: Int) {
        val localPitch = pitchFactor
        val localEcho = echoMix
        val localRobot = robotFreq
        val localDist = distortion

        val phaseInc = (1.0f - localPitch) / windowSamples
        val twoPiOverSr = 2.0 * PI / sampleRate

        for (i in 0 until count) {
            var sample = buffer[i] / 32768.0f

            // 1. Pitch Shifting (dual-grain crossfaded circular delay line)
            pitchBuf[pitchWritePos] = sample
            if (localPitch != 1.0f) {
                val p1 = grainPhase
                val p2 = (grainPhase + 0.5f) % 1.0f

                val d1 = p1 * windowSamples
                val d2 = p2 * windowSamples

                val s1 = readInterpolated(pitchWritePos - d1)
                val s2 = readInterpolated(pitchWritePos - d2)

                // Triangular crossfade window (0..1..0)
                val w1 = if (p1 < 0.5f) p1 * 2.0f else (1.0f - p1) * 2.0f
                val w2 = 1.0f - w1

                sample = s1 * w1 + s2 * w2

                grainPhase = (grainPhase + phaseInc) % 1.0f
                if (grainPhase < 0f) grainPhase += 1.0f
            }
            pitchWritePos = (pitchWritePos + 1) % pitchBufSize

            // 2. Robot (Ring Modulation)
            if (localRobot > 0.0f) {
                oscPhase += twoPiOverSr * localRobot
                if (oscPhase > 2.0 * PI) oscPhase -= 2.0 * PI
                val carrier = sin(oscPhase).toFloat()
                sample *= (0.4f + 0.6f * carrier)
            }

            // 3. Distortion (soft clipping for Monster voice)
            if (localDist > 0.0f) {
                val drive = 1.0f + localDist * 6.0f
                sample = tanh((sample * drive).toDouble()).toFloat()
            }

            // 4. Echo (feedback delay)
            if (localEcho > 0.0f) {
                val delayed = echoBuf[echoPos]
                echoBuf[echoPos] = sample + delayed * 0.42f
                echoPos = (echoPos + 1) % echoBufSize
                sample = sample * (1.0f - localEcho * 0.3f) + delayed * localEcho
            }

            // Clamp and convert back to PCM 16-bit
            val clamped = max(-1.0f, min(1.0f, sample))
            buffer[i] = (clamped * 32767.0f).toInt().toShort()
        }
    }

    private fun readInterpolated(index: Float): Float {
        var wrapped = index % pitchBufSize
        if (wrapped < 0f) wrapped += pitchBufSize
        val idx0 = wrapped.toInt()
        val idx1 = (idx0 + 1) % pitchBufSize
        val frac = wrapped - idx0
        return pitchBuf[idx0] * (1.0f - frac) + pitchBuf[idx1] * frac
    }
}
