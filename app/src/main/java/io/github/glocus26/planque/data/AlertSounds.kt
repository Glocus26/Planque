package io.github.glocus26.planque.data

import android.media.AudioManager
import android.media.ToneGenerator
import io.github.glocus26.planque.domain.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Sons du système, au volume de la musique. Éteints par défaut : ils trahiraient un fugitif caché. */
@Singleton
class AlertSounds @Inject constructor(settings: SettingsRepository) {

    private val enabled = settings.settings.map { it.soundsEnabled }
        .stateIn(CoroutineScope(SupervisorJob() + Dispatchers.Default), SharingStarted.Eagerly, false)
    private val tones by lazy {
        try {
            ToneGenerator(AudioManager.STREAM_MUSIC, VOLUME)
        } catch (_: RuntimeException) {
            // Plus de sortie audio libre : la vibration suffit.
            null
        }
    }

    fun play(tone: Int) {
        if (enabled.value) tones?.startTone(tone, DURATION_MILLIS)
    }

    companion object {
        const val INFO = ToneGenerator.TONE_PROP_ACK
        const val ATTENTION = ToneGenerator.TONE_PROP_BEEP2
        const val DANGER = ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD
        private const val VOLUME = 80
        private const val DURATION_MILLIS = 600
    }
}
