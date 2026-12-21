package com.xeland314.pixeldesk

import android.annotation.SuppressLint
import android.content.Context
import android.view.View

/** El cajón: todas las apps por orden alfabético, con buscador. */
@SuppressLint("ViewConstructor")
class DrawerView(
    context: Context, style: Style, actions: Actions, private val launch: (App, View) -> Unit,
) : SheetView(context, style, R.string.search, actions) {
    private var all: List<App> = emptyList()

    private val grid = AppGrid(context, style, style.cols, launch) { app, v ->
        v.startDragAndDrop(null, v.shadow(), Drag(One(app.key), app, null), 0).also { if (it) actions.closeSheet(this) }
    }

    init { fill(grid) }

    fun setApps(apps: List<App>) {
        all = apps
        filter()
    }

    override fun onSearch(query: String) {
        // Primero las que empiezan por lo escrito; luego, las que lo contienen.
        grid.apps = if (query.isEmpty()) all else all.filter { query in plain(it.label) }.sortedBy { !plain(it.label).startsWith(query) }
    }

    override fun onGo(from: View) { grid.apps.firstOrNull()?.let { launch(it, from) } }
}
