package com.example.voicechanger

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Process
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var btnToggle: MaterialButton
    private lateinit var tvStatus: TextView
    private lateinit var chipGroupEffects: ChipGroup
    private lateinit var seekPitch: SeekBar
    private lateinit var seekEcho: SeekBar
    private lateinit var tvPitchLabel: TextView
    private lateinit var tvEchoLabel: TextView

    private val sampleRate = 44100
    private val processor = VoiceProcessor(sampleRate)

    @Volatile
    private var isRunning = false
    private var audioThread: Thread? = null

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startVoiceChanger()
        } else {
            Toast.makeText(
                this,
                "Cần cấp quyền Micro để đổi giọng trực tiếp.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        btnToggle = findViewById(R.id.btnToggle)
        tvStatus = findViewById(R.id.tvStatus)
        chipGroupEffects = findViewById(R.id.chipGroupEffects)
        seekPitch = findViewById(R.id.seekPitch)
        seekEcho = findViewById(R.id.seekEcho)
        tvPitchLabel = findViewById(R.id.tvPitchLabel)
        tvEchoLabel = findViewById(R.id.tvEchoLabel)

        setupEffectChips()
        setupSliders()

        btnToggle.setOnClickListener {
            if (isRunning) {
                stopVoiceChanger()
            } else {
                ensurePermissionAndStart()
            }
        }
    }

    private fun setupEffectChips() {
        VoiceEffect.entries.forEachIndexed { index, effect ->
            val chip = Chip(this).apply {
                text = effect.displayName
                isCheckable = true
                id = index + 100
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                chipBackgroundColor = ColorStateList.valueOf(
                    ContextCompat.getColor(this@MainActivity, R.color.card_dark)
                )
                setOnClickListener {
                    processor.applyEffect(effect)
                    syncSliders(effect.pitchFactor, effect.echoMix)
                }
            }
            chipGroupEffects.addView(chip)
            if (effect == VoiceEffect.NORMAL) {
                chip.isChecked = true
            }
        }
    }

    private fun setupSliders() {
        // Pitch range: 0.50x .. 2.00x (progress 0..150)
        seekPitch.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val factor = 0.50f + progress / 100.0f
                if (fromUser) processor.pitchFactor = factor
                tvPitchLabel.text = String.format(Locale.US, "Cao độ (Pitch): %.2fx", factor)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        // Echo range: 0% .. 100%
        seekEcho.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val mix = progress / 100.0f
                if (fromUser) processor.echoMix = mix
                tvEchoLabel.text = "Độ vang (Echo): $progress%"
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }

    private fun syncSliders(pitch: Float, echo: Float) {
        val pitchProgress = ((pitch - 0.50f) * 100).toInt().coerceIn(0, 150)
        val echoProgress = (echo * 100).toInt().coerceIn(0, 100)
        seekPitch.progress = pitchProgress
        seekEcho.progress = echoProgress
    }

    private fun ensurePermissionAndStart() {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (granted) {
            startVoiceChanger()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startVoiceChanger() {
        if (isRunning) return
        processor.reset()
        isRunning = true

        btnToggle.text = getString(R.string.btn_stop)
        btnToggle.backgroundTintList = ColorStateList.valueOf(
            ContextCompat.getColor(this, R.color.accent_active)
        )
        tvStatus.text = getString(R.string.status_running)

        audioThread = Thread {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)

            val minRecBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val minPlayBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val chunkSamples = 512

            val recorder = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minRecBuf, chunkSamples * 4)
            )

            val player = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(maxOf(minPlayBuf, chunkSamples * 4))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            val buffer = ShortArray(chunkSamples)

            try {
                recorder.startRecording()
                player.play()

                while (isRunning) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        processor.process(buffer, read)
                        player.write(buffer, 0, read)
                    }
                }
            } finally {
                try {
                    recorder.stop()
                } catch (_: IllegalStateException) {
                }
                recorder.release()

                try {
                    player.stop()
                } catch (_: IllegalStateException) {
                }
                player.release()
            }
        }.apply {
            name = "VoiceChangerAudioThread"
            start()
        }
    }

    private fun stopVoiceChanger() {
        isRunning = false
        audioThread?.join(500)
        audioThread = null

        btnToggle.text = getString(R.string.btn_start)
        btnToggle.backgroundTintList = ColorStateList.valueOf(
            ContextCompat.getColor(this, R.color.accent)
        )
        tvStatus.text = getString(R.string.status_idle)
    }

    override fun onDestroy() {
        stopVoiceChanger()
        super.onDestroy()
    }
}
