package com.example.smartkeyboard.toolbar

import android.view.View
import android.widget.TextView
import com.example.smartkeyboard.R

/** Binds the same fixed, visible keyboard-return affordance in every panel. */
object PanelNavigation {
    fun bind(root: View, title: String, onBack: () -> Unit) {
        val back = root.findViewById<View>(R.id.panel_back)
            ?: throw IllegalArgumentException("Panel is missing its navigation header")
        back.setOnClickListener { onBack() }
        root.findViewById<TextView>(R.id.panel_title)?.text = title
    }
}
