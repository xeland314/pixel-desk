package com.xeland314.pixeldesk

import android.Manifest
import android.app.Activity
import android.app.WallpaperManager
import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast

/** El icono de la app: poner el fondo y elegirla como pantalla de inicio. */
class MainActivity : Activity() {
    private lateinit var style: Style
    private lateinit var homeButton: Button
    private lateinit var agendaButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        style = Style(this)
        val u = style.u
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(16 * u, 0, 16 * u, 0)
        }
        box.addView(ImageView(this).apply { setImageResource(R.drawable.ic_cat) })
        box.addView(button(R.string.set_wallpaper) { setWallpaper() })
        homeButton = button(R.string.set_home) { setHome() }
        box.addView(homeButton)
        agendaButton = button(R.string.show_agenda) { requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), 2) }
        box.addView(agendaButton)
        setContentView(box)
    }

    override fun onResume() {
        super.onResume()
        val mine = isHome()
        homeButton.isEnabled = !mine
        agendaButton.visibility = if (Agenda.get(this).allowed) View.GONE else View.VISIBLE
        homeButton.setText(if (mine) R.string.is_home else R.string.set_home)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        Agenda.get(this).refresh(force = true)
    }

    private fun button(text: Int, action: () -> Unit) = Button(this, null, 0).apply {
        val u = style.u
        setText(text)
        typeface = style.display
        paint.isAntiAlias = false
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_PX, style.displaySize)
        setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf(android.R.attr.state_pressed), intArrayOf()),
            intArrayOf(style.muted, style.accent, style.ink)))
        background = LayerDrawable(arrayOf(ColorDrawable(style.accent), InsetDrawable(ColorDrawable(style.panel), u)))
        setPadding(4 * u, 6 * u, 4 * u, 6 * u)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = 6 * u }
        setOnClickListener { action() }
    }

    private fun setWallpaper() {
        val direct = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
            WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
            ComponentName(this, PixelDeskWallpaper::class.java),
        )
        if (!open(direct) && !open(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))) {
            Toast.makeText(this, R.string.no_live_wallpapers, Toast.LENGTH_LONG).show()
        }
    }

    private fun isHome(): Boolean {
        // Desde Android 11 no se ven los otros inicios: hay que preguntar por el rol.
        if (Build.VERSION.SDK_INT >= 29) return getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return packageManager.resolveActivity(home, 0)?.activityInfo?.packageName == packageName
    }

    private fun setHome() {
        if (Build.VERSION.SDK_INT >= 29) {
            val roles = getSystemService(RoleManager::class.java)
            if (roles.isRoleAvailable(RoleManager.ROLE_HOME)) {
                @Suppress("DEPRECATION")       // sin AndroidX; el resultado se mira en onResume
                startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_HOME), 1)
                return
            }
        }
        open(Intent(Settings.ACTION_HOME_SETTINGS))
    }

    private fun open(intent: Intent) = try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
