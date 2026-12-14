package com.xeland314.pixeldesk

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Pone en marcha x314 music, aunque esté cerrada, para que siga por donde iba.
 *
 * Se conecta solo mientras arranca: una vez suena se mantiene sola, y dejarla
 * enganchada la tendría siempre en memoria.
 */
class Player(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private var browser: MediaBrowser? = null
    private var controller: MediaController? = null
    private var open: (() -> Unit)? = null
    private var until = 0L                         // hasta cuándo insistir; 0 = parado

    private val ready = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = playIfReady()
    }

    /**
     * [open] debe mostrar la app. Se usa si no hay otra forma de arrancarla (algunos
     * fabricantes, como ZTE, no dejan que una app despierte a otra) o si no tiene cola.
     */
    fun resume(open: () -> Unit) {
        if (until != 0L) return                    // ya está arrancando
        this.open = open
        until = SystemClock.elapsedRealtime() + TIMEOUT_MS
        handler.postDelayed({ show(); cancel() }, TIMEOUT_MS)
        connect()
    }

    fun cancel() {
        handler.removeCallbacksAndMessages(null)
        release()
        open = null
        until = 0
    }

    private fun connect() {
        browser = MediaBrowser(context, ComponentName(PACKAGE, SERVICE), object : MediaBrowser.ConnectionCallback() {
            override fun onConnected() {
                val token = browser?.sessionToken ?: return
                controller = MediaController(context, token).also { it.registerCallback(ready, handler) }
                playIfReady()
            }
            override fun onConnectionFailed() = retry()
            override fun onConnectionSuspended() = retry()
        }, null).also { it.connect() }
    }

    /** Con la app ya en pantalla, la conexión se admite en cuanto termina de abrirse. */
    private fun retry() {
        release()
        show()
        if (SystemClock.elapsedRealtime() < until) handler.postDelayed(::connect, RETRY_MS)
    }

    private fun show() {
        open?.invoke()
        open = null                                // una sola vez
    }

    /** Recién abierta aún no ha cargado la cola: hay canción cuando hay metadatos. */
    private fun playIfReady() {
        val c = controller ?: return
        if (c.metadata == null) return
        c.unregisterCallback(ready)
        controller = null
        c.transportControls.play()
        // Margen para que arranque su servicio antes de soltarla.
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed(::cancel, RELEASE_MS)
    }

    private fun release() {
        controller?.unregisterCallback(ready)
        controller = null
        browser?.disconnect()
        browser = null
    }

    companion object {
        const val PACKAGE = "com.xeland314.x314_music"
        private const val SERVICE = "com.ryanheise.audioservice.AudioService"
        private const val TIMEOUT_MS = 10_000L
        private const val RETRY_MS = 700L
        private const val RELEASE_MS = 3_000L
    }
}
