package com.example.voicechanger

enum class VoiceEffect(
    val displayName: String,
    val pitchFactor: Float,
    val echoMix: Float,
    val robotFreq: Float,
    val distortion: Float
) {
    NORMAL("Gốc", 1.0f, 0.0f, 0.0f, 0.0f),
    DEEP("Trầm / Nam", 0.72f, 0.05f, 0.0f, 0.0f),
    FEMALE("Cao / Nữ", 1.32f, 0.0f, 0.0f, 0.0f),
    CHIPMUNK("Sóc chuột", 1.75f, 0.0f, 0.0f, 0.0f),
    ROBOT("Robot", 1.0f, 0.15f, 45.0f, 0.0f),
    ECHO("Vang / Echo", 1.0f, 0.55f, 0.0f, 0.0f),
    MONSTER("Quái vật", 0.58f, 0.25f, 0.0f, 0.35f)
}
