package com.venice.pkgmerger

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout

/**
 * Menu et sélecteur d'univers communs aux écrans Fusionneur/Splitter et Convertisseur.
 * Les écrans fournissent leurs actions, mais le rendu et les libellés restent uniques.
 */
internal object HubSharedMenu {
    data class Labels(
        val title: String,
        val mode: String,
        val converter: String,
        val universe: String,
        val language: String,
        val updates: String,
        val bug: String,
        val about: String
    )

    fun show(
        activity: Activity,
        cardColor: Int,
        borderColor: String,
        primaryColor: Int,
        labels: Labels,
        includeUniverse: Boolean,
        onMode: () -> Unit,
        onConverter: () -> Unit,
        onUniverse: () -> Unit,
        onLanguage: () -> Unit,
        onUpdates: () -> Unit,
        onBug: () -> Unit,
        onAbout: () -> Unit
    ) {
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 16), dp(activity, 16), dp(activity, 16), dp(activity, 16))
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(activity, 10).toFloat()
                setStroke(dp(activity, 2), Color.parseColor(borderColor))
            }
        }
        panel.addView(android.widget.TextView(activity).apply {
            text = labels.title
            textSize = 14f
            setTextColor(primaryColor)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(activity, 12))
        })
        val dialog = AlertDialog.Builder(activity).setView(panel).create()
        fun item(label: String, action: () -> Unit) {
            panel.addView(Button(activity).apply {
                text = label
                setTextColor(Color.WHITE)
                textSize = 12f
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setBackgroundColor(Color.TRANSPARENT)
                setOnClickListener { dialog.dismiss(); action() }
            }, LinearLayout.LayoutParams(-1, dp(activity, 40)))
        }
        item(labels.mode, onMode)
        item(labels.converter, onConverter)
        if (includeUniverse) item(labels.universe, onUniverse)
        item(labels.language, onLanguage)
        item(labels.updates, onUpdates)
        item(labels.bug, onBug)
        item(labels.about, onAbout)
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
    }

    fun showUniversePicker(
        activity: Activity,
        cardColor: Int,
        borderColor: String,
        primaryColor: Int,
        currentTheme: String,
        onSelect: (String) -> Unit
    ) {
        val names = arrayOf(
            "🔵 Sombre Classique",
            "⚡ Fortnite Battle Royale",
            "🪓 God of War Ragnarök",
            "🌿 The Last of Us Part II (En cours)",
            "🌌 Genshin Impact Teyvat (En cours)",
            "🚗 GTA V Los Santos (En cours)",
            "🌐 Cyberpunk Neo Hub (En cours)",
            "🌴 GTA VI Vice City (En cours)"
        )
        val keys = arrayOf("CLASSIC", "FORTNITE", "GOW", "TLOU", "GENSHIN", "GTA", "CYBERPUNK", "GTA6")
        val enabled = booleanArrayOf(true, true, true, false, false, false, false, false)
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 16), dp(activity, 16), dp(activity, 16), dp(activity, 16))
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(activity, 10).toFloat()
                setStroke(dp(activity, 2), Color.parseColor(borderColor))
            }
        }
        panel.addView(android.widget.TextView(activity).apply {
            text = "🌟 CHOISIS TON UNIVERS GAMING"
            textSize = 14f
            setTextColor(primaryColor)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(activity, 8))
        })
        val dialog = AlertDialog.Builder(activity).setView(panel).create()
        names.forEachIndexed { index, name ->
            panel.addView(Button(activity).apply {
                text = if (keys[index] == currentTheme) "▶ $name" else "   $name"
                setTextColor(if (enabled[index]) Color.WHITE else Color.parseColor("#64748B"))
                textSize = 12f
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setBackgroundColor(Color.TRANSPARENT)
                setOnClickListener {
                    if (enabled[index]) {
                        dialog.dismiss()
                        onSelect(keys[index])
                    } else {
                        android.widget.Toast.makeText(activity, "⚠️ Bientôt disponible (En cours de développement)", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }, LinearLayout.LayoutParams(-1, dp(activity, 38)))
        }
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
    }

    fun showLanguagePicker(
        activity: Activity,
        cardColor: Int,
        borderColor: String,
        primaryColor: Int,
        currentLanguage: String,
        onSelect: (String) -> Unit
    ) {
        val names = arrayOf("Français 🇫🇷", "English 🇺🇸", "Español 🇪🇸", "Português 🇧🇷", "Deutsch 🇩🇪")
        val codes = arrayOf("fr", "en", "es", "pt", "de")
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 16), dp(activity, 16), dp(activity, 16), dp(activity, 16))
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(activity, 10).toFloat()
                setStroke(dp(activity, 2), Color.parseColor(borderColor))
            }
        }
        panel.addView(android.widget.TextView(activity).apply {
            text = "🌐 CHOISIR LA LANGUE / LANGUAGE"
            textSize = 14f
            setTextColor(primaryColor)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(activity, 8))
        })
        val dialog = AlertDialog.Builder(activity).setView(panel).create()
        names.forEachIndexed { index, name ->
            panel.addView(Button(activity).apply {
                text = if (codes[index] == currentLanguage) "▶ $name" else "   $name"
                setTextColor(Color.WHITE)
                textSize = 12f
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setBackgroundColor(Color.TRANSPARENT)
                setOnClickListener {
                    dialog.dismiss()
                    onSelect(codes[index])
                }
            }, LinearLayout.LayoutParams(-1, dp(activity, 38)))
        }
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
    }

    private fun dp(activity: Activity, value: Int) =
        (value * activity.resources.displayMetrics.density).toInt()
}
