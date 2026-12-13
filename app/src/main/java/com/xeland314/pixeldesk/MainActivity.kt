package com.xeland314.pixeldesk

import android.app.Activity
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/** Sin interfaz: lleva a la vista previa del sistema para poner el fondo. */
class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val direct = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
            WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
            ComponentName(this, PixelDeskWallpaper::class.java),
        )
        if (!open(direct) && !open(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))) {
            Toast.makeText(this, R.string.no_live_wallpapers, Toast.LENGTH_LONG).show()
        }
        finish()
    }

    private fun open(intent: Intent) = try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
