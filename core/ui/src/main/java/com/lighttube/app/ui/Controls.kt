package com.lighttube.app.ui

import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import kotlin.math.roundToInt

fun View.dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

fun LinearLayout.actionButton(label: String, action: (Button) -> Unit): Button {
    val button = MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
        text = label
        isAllCaps = false
        minimumHeight = dp(56)
        setSingleLine(false)
        setOnClickListener { action(this) }
    }
    addView(button, LinearLayout.LayoutParams(-1, -2))
    return button
}

fun LinearLayout.entryField(label: String, value: String = "", uri: Boolean = false, submit: (String) -> Unit): EditText {
    val field = EditText(context).apply {
        id = View.generateViewId()
        isSaveEnabled = false
        minimumHeight = dp(48)
        inputType = InputType.TYPE_CLASS_TEXT or if (uri) InputType.TYPE_TEXT_VARIATION_URI else 0
        setSingleLine()
        setText(value)
        setSelection(length())
        imeOptions = if (uri) EditorInfo.IME_ACTION_GO else EditorInfo.IME_ACTION_SEARCH
        setOnEditorActionListener { _, action, event ->
            if (action == imeOptions || action == EditorInfo.IME_NULL) {
                if (event == null || event.action == android.view.KeyEvent.ACTION_UP) submit(text.toString().trim())
                true
            } else false
        }
    }
    addView(TextView(context).apply {
        text = label
        textSize = 16f
        labelFor = field.id
        setPadding(0, dp(12), 0, 0)
    })
    addView(field, LinearLayout.LayoutParams(-1, -2))
    return field
}
