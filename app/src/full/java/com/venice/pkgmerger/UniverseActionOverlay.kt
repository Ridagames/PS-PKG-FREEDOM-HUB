package com.venice.pkgmerger

import android.content.Context
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.VideoView

/**
 * Full-only media player for real gameplay footage.
 *
 * It deliberately contains no Canvas drawing, vector characters, generated
 * artwork, or simulated combat. The clip is loaded from a bundled Full-only
 * raw resource when the project owner adds the licensed recording.
 */
fun createUniverseOverlay(context: Context, themeKey: () -> String): View? {
    val resourceName = when (themeKey()) {
        "FORTNITE" -> "fn_action"
        "GOW" -> "gow_action"
        else -> return null
    }

    val resourceId = context.resources.getIdentifier(
        resourceName,
        "raw",
        context.packageName
    )

    // No action footage bundled yet: keep the original background video clean.
    if (resourceId == 0) return null

    val density = context.resources.displayMetrics.density
    val clipHeight = (196f * density).toInt()
    val horizontalMargin = (14f * density).toInt()

    return FrameLayout(context).apply {
        isClickable = false
        isFocusable = false
        setBackgroundColor(android.graphics.Color.TRANSPARENT)

        val clip = VideoView(context).apply {
            isClickable = false
            isFocusable = false
            setVideoURI(
                Uri.parse("android.resource://${context.packageName}/$resourceId")
            )
            setOnPreparedListener { player ->
                player.isLooping = true
                player.setVolume(0f, 0f)
                start()
            }
            setOnErrorListener { _, _, _ -> true }
        }

        addView(
            clip,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                clipHeight,
                Gravity.CENTER
            ).apply {
                leftMargin = horizontalMargin
                rightMargin = horizontalMargin
            }
        )
    }
}
