package com.xeland314.pixeldesk

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent

/** Si suena música y los botones para manejarla. No necesita permisos. */
class Music private constructor(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)

    var playing = isMedia(audio.activePlaybackConfigurations)
        private set

    init {
        audio.registerAudioPlaybackCallback(object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) { playing = isMedia(configs) }
        }, Handler(Looper.getMainLooper()))
    }

    fun play() = press(KeyEvent.KEYCODE_MEDIA_PLAY)
    fun pause() = press(KeyEvent.KEYCODE_MEDIA_PAUSE)
    fun next() = press(KeyEvent.KEYCODE_MEDIA_NEXT)

    private fun press(code: Int) {
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    private fun isMedia(configs: List<AudioPlaybackConfiguration>) = configs.any { it.audioAttributes.usage == AudioAttributes.USAGE_MEDIA }

    companion object {
        private var instance: Music? = null

        /** Solo desde el hilo principal. */
        fun get(context: Context) = instance ?: Music(context.applicationContext).also { instance = it }
    }
}
