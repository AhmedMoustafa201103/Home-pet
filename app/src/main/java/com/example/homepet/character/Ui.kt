package com.example.homepet.character

import android.content.Context
import android.graphics.Typeface
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView

/** Tiny view helpers, same plain-widget style as MainActivity. */
internal class Ui(val ctx: Context) {
    private val d = ctx.resources.displayMetrics.density
    fun dp(v: Int) = (v * d).toInt()

    fun text(s: String, size: Float = 14f, bold: Boolean = false) = TextView(ctx).apply {
        text = s; textSize = size; if (bold) setTypeface(typeface, Typeface.BOLD)
    }
    fun section(s: String) = text(s, 16f, true).apply { setPadding(0, dp(18), 0, dp(6)) }
    fun column() = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    fun row() = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
    fun button(s: String, onClick: () -> Unit) = Button(ctx).apply { text = s; setOnClickListener { onClick() } }
    fun small(s: String, onClick: () -> Unit) = Button(ctx).apply {
        text = s; textSize = 11f; isAllCaps = false; minWidth = 0; minimumWidth = 0
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        setOnClickListener { onClick() }
    }
    fun spinner(options: List<String>, selected: Int, onSel: (Int) -> Unit) = Spinner(ctx).apply {
        adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_dropdown_item, options)
        setSelection(selected)
        var last = selected
        onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (pos != last) { last = pos; onSel(pos) }
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
    }
}
