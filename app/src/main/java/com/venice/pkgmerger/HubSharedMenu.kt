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
import android.widget.ScrollView

/**
 * Menu et sélecteur d'univers partagés par les quatre outils de l'application.
 * Les écrans fournissent leurs actions, mais le rendu et les libellés restent uniques.
 */
internal object HubSharedMenu {
    data class Labels(
        val title: String,
        val mode: String,
        val converter: String,
        val inspector: String,
        val universe: String,
        val language: String,
        val updates: String,
        val bug: String,
        val about: String,
        val modeMerge: String? = null,
        val modeSplit: String? = null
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
        onInspector: () -> Unit,
        onUniverse: () -> Unit,
        onLanguage: () -> Unit,
        onUpdates: () -> Unit,
        onBug: () -> Unit,
        onAbout: () -> Unit,
        onModeMerge: (() -> Unit)? = null,
        onModeSplit: (() -> Unit)? = null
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
        val scroll = ScrollView(activity).apply {
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            layoutParams = LinearLayout.LayoutParams(-1, dp(activity, if (includeUniverse) 280 else 240))
        }
        val items = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(items)
        panel.addView(scroll)
        fun item(label: String, action: () -> Unit) {
            items.addView(Button(activity).apply {
                text = label
                setTextColor(Color.WHITE)
                textSize = 12f
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setBackgroundColor(Color.TRANSPARENT)
                setOnClickListener { dialog.dismiss(); action() }
            }, LinearLayout.LayoutParams(-1, dp(activity, 40)))
        }
        if (labels.modeMerge != null && labels.modeSplit != null &&
            onModeMerge != null && onModeSplit != null) {
            item(labels.modeMerge, onModeMerge)
            item(labels.modeSplit, onModeSplit)
        } else {
            item(labels.mode, onMode)
        }
        item(labels.converter, onConverter)
        item(labels.inspector, onInspector)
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
        currentLanguage: String = "fr",
        onSelect: (String) -> Unit
    ) {
        val languageIndex = when (currentLanguage) { "en" -> 1; "es" -> 2; "pt" -> 3; "de" -> 4; else -> 0 }
        val namesByLanguage = arrayOf(
            arrayOf("🔵 Sombre Classique", "⚡ Fortnite Battle Royale", "🪓 God of War Ragnarök", "🌿 The Last of Us Part II (En cours)", "🌌 Genshin Impact Teyvat (En cours)", "🚗 GTA V Los Santos (En cours)", "🌐 Cyberpunk Neo Hub (En cours)", "🌴 GTA VI Vice City (En cours)"),
            arrayOf("🔵 Dark Classic", "⚡ Fortnite Battle Royale", "🪓 God of War Ragnarök", "🌿 The Last of Us Part II (In development)", "🌌 Genshin Impact Teyvat (In development)", "🚗 GTA V Los Santos (In development)", "🌐 Cyberpunk Neo Hub (In development)", "🌴 GTA VI Vice City (In development)"),
            arrayOf("🔵 Clásico oscuro", "⚡ Fortnite Battle Royale", "🪓 God of War Ragnarök", "🌿 The Last of Us Part II (En desarrollo)", "🌌 Genshin Impact Teyvat (En desarrollo)", "🚗 GTA V Los Santos (En desarrollo)", "🌐 Cyberpunk Neo Hub (En desarrollo)", "🌴 GTA VI Vice City (En desarrollo)"),
            arrayOf("🔵 Clássico escuro", "⚡ Fortnite Battle Royale", "🪓 God of War Ragnarök", "🌿 The Last of Us Part II (Em desenvolvimento)", "🌌 Genshin Impact Teyvat (Em desenvolvimento)", "🚗 GTA V Los Santos (Em desenvolvimento)", "🌐 Cyberpunk Neo Hub (Em desenvolvimento)", "🌴 GTA VI Vice City (Em desenvolvimento)"),
            arrayOf("🔵 Dunkler Klassiker", "⚡ Fortnite Battle Royale", "🪓 God of War Ragnarök", "🌿 The Last of Us Part II (In Entwicklung)", "🌌 Genshin Impact Teyvat (In Entwicklung)", "🚗 GTA V Los Santos (In Entwicklung)", "🌐 Cyberpunk Neo Hub (In Entwicklung)", "🌴 GTA VI Vice City (In Entwicklung)")
        )
        val names = namesByLanguage[languageIndex]
        val titles = arrayOf("🌟 CHOISIS TON UNIVERS GAMING", "🌟 CHOOSE YOUR GAMING UNIVERSE", "🌟 ELIGE TU UNIVERSO GAMING", "🌟 ESCOLHA SEU UNIVERSO GAMING", "🌟 WÄHLE DEIN GAMING-UNIVERSUM")
        val comingSoon = arrayOf("⚠️ Bientôt disponible (En cours de développement)", "⚠️ Coming soon (In development)", "⚠️ Próximamente (En desarrollo)", "⚠️ Em breve (Em desenvolvimento)", "⚠️ Demnächst verfügbar (In Entwicklung)")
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
            text = titles[languageIndex]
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
                        android.widget.Toast.makeText(activity, comingSoon[languageIndex], android.widget.Toast.LENGTH_SHORT).show()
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
        val languageTitles = arrayOf("🌐 CHOISIR LA LANGUE", "🌐 CHOOSE LANGUAGE", "🌐 ELEGIR IDIOMA", "🌐 ESCOLHER IDIOMA", "🌐 SPRACHE WÄHLEN")
        val languageIndex = when (currentLanguage) { "en" -> 1; "es" -> 2; "pt" -> 3; "de" -> 4; else -> 0 }
        panel.addView(android.widget.TextView(activity).apply {
            text = languageTitles[languageIndex]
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
