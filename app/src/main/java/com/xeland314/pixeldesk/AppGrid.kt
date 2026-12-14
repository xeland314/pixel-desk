package com.xeland314.pixeldesk

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.GridView

/** Rejilla de apps que se desplaza: la del cajón y la de cada carpeta. */
@SuppressLint("ViewConstructor")
class AppGrid(
    context: Context, style: Style, columns: Int,
    onClick: (App, View) -> Unit, onDrag: (App, IconView) -> Boolean,
) : GridView(context) {
    private val cells = object : BaseAdapter() {
        override fun getCount() = apps.size
        override fun getItem(i: Int) = apps[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val v = old as? IconView ?: IconView(context, style, named = true, halo = false).apply {
                layoutParams = AbsListView.LayoutParams(LayoutParams.MATCH_PARENT, style.cellH)
            }
            val app = apps[i]
            v.show(app)
            v.setOnClickListener { onClick(app, v) }
            v.setOnLongClickListener { onDrag(app, v) }
            return v
        }
    }

    var apps: List<App> = emptyList()
        set(value) {
            field = value
            cells.notifyDataSetChanged()
        }

    init {
        numColumns = columns
        selector = ColorDrawable(0)
        isVerticalScrollBarEnabled = false
        clipToPadding = false
        adapter = cells
    }
}
