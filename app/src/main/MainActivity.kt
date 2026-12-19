
package com.samir.tv

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.*

class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 35, 40, 35)
            setBackgroundColor(Color.rgb(13, 18, 30))
        }

        val title = TextView(this).apply {
            text = "SAMIR TV"
            textSize = 34f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(10, 20, 10, 30)
        }

        root.addView(title)

        val subtitle = TextView(this).apply {
            text = "LIVE TV CHANNELS"
            textSize = 18f
            setTextColor(Color.LTGRAY)
            setPadding(10, 15, 10, 20)
        }

        root.addView(subtitle)

        val categories = listOf(
            "All Channels",
            "Sports",
            "News",
            "Entertainment",
            "Movies"
        )

        for (category in categories) {
            val button = Button(this).apply {
                text = category
                textSize = 18f
                isFocusable = true
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.rgb(32, 45, 68))
            }

            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                65
            )
            params.setMargins(5, 6, 5, 6)

            root.addView(button, params)
        }

        val footer = TextView(this).apply {
            text = "Welcome to SAMIR TV"
            textSize = 14f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
            setPadding(10, 30, 10, 10)
        }

        root.addView(footer)

        setContentView(root)
    }
}
