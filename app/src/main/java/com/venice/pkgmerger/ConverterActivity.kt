package com.venice.pkgmerger

import android.app.Activity
import android.animation.ValueAnimator
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.media.MediaPlayer
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Écran du convertisseur intégré au style visuel de PS PKG Freedom Hub.
 */
class ConverterActivity : Activity() {

    private data class ConverterTheme(
        val bg: Int, val card: Int, val border: String,
        val primary: Int, val secondary: Int, val dim: Int,
        val press: String, val pick: Pair<String, String>,
        val folder: Pair<String, String>, val output: Pair<String, String>,
        val action: Pair<String, String>, val cancel: Pair<String, String>,
        val menu: Pair<String, String>
    )

    private lateinit var theme: ConverterTheme
    private lateinit var currentTheme: String
    private val worker = Executors.newSingleThreadExecutor()
    private var clickPlayer: MediaPlayer? = null
    private var universeBusPlayer: MediaPlayer? = null
    private var sourceUri: Uri? = null
    private var sourceIsDirectory = false
    private var destinationUri: Uri? = null
    private var sourceName = ""
    private var targetFormat = "ffpfsc"
    private var innerFormat = "exfat"
    private var busy = false

    private lateinit var rootFrame: FrameLayout
    private lateinit var sourceLabel: TextView
    private lateinit var sourceCover: ImageView
    private lateinit var sourceCoverFrame: FrameLayout
    private var coverGlowAnimator: ValueAnimator? = null
    private var sourceCoverBitmap: Bitmap? = null
    private var universeVideo: AspectRatioVideoView? = null
    private var universeBus: ImageView? = null
    private val universeHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val universeRandom = java.util.Random()
    private var selectedSourceIsPkg = false
    private lateinit var destinationLabel: TextView
    private lateinit var formatLabel: TextView
    private lateinit var statusLabel: TextView
    private lateinit var progress: ProgressBar
    private lateinit var startButton: View
    private lateinit var chooseFileButton: View
    private lateinit var chooseFolderButton: View
    private lateinit var chooseDestinationButton: View
    private lateinit var chooseFormatButton: View
    private lateinit var menuButton: View
    private val cards = ArrayList<LinearLayout>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("pkg_prefs", MODE_PRIVATE)
        currentTheme = if (BuildConfig.FLAVOR == "lite") "CLASSIC"
            else prefs.getString("theme", "CLASSIC") ?: "CLASSIC"
        theme = resolveTheme(currentTheme)
        buildScreen()
    }


    private fun resolveTheme(key: String): ConverterTheme = when (key) {
        "FORTNITE" -> ConverterTheme(
            Color.rgb(12, 8, 38), Color.argb(133, 22, 36, 71), "#00D9FF",
            Color.rgb(255, 230, 0), Color.rgb(0, 217, 255), Color.rgb(157, 178, 245),
            "#FFE600", Pair("#1E2D6E", "#00D9FF"), Pair("#1E2D6E", "#00D9FF"),
            Pair("#0F5E6B", "#00FFF0"), Pair("#198038", "#00FF66"), Pair("#801935", "#FF0055"),
            Pair("#4B1E6E", "#B800FF")
        )
        "GOW" -> ConverterTheme(
            Color.rgb(18, 10, 10), Color.argb(128, 36, 18, 18), "#FF4500",
            Color.rgb(255, 215, 0), Color.rgb(255, 69, 0), Color.rgb(184, 134, 11),
            "#FF0000", Pair("#3D1414", "#FF4500"), Pair("#3D1414", "#FF4500"),
            Pair("#291321", "#FF1493"), Pair("#1C3D14", "#32CD32"), Pair("#5E0F0F", "#FF0000"),
            Pair("#4A3B12", "#FFD700")
        )
        else -> ConverterTheme(
            Color.rgb(15, 23, 42), Color.rgb(30, 41, 59), "#334155",
            Color.WHITE, Color.rgb(56, 189, 248), Color.rgb(148, 163, 184),
            "#38BDF8", Pair("#0284C7", "#38BDF8"), Pair("#0369A1", "#38BDF8"),
            Pair("#0D9488", "#14B8A6"), Pair("#16A34A", "#22C55E"), Pair("#DC2626", "#EF4444"),
            Pair("#334155", "#64748B")
        )
    }

    private fun buildScreen() {
        cards.clear()
        rootFrame = FrameLayout(this)
        val scroll = ScrollView(this).apply { setBackgroundColor(Color.TRANSPARENT) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
            setBackgroundColor(Color.TRANSPARENT)
        }
        scroll.addView(root)
        rootFrame.setBackgroundColor(theme.bg)
        setupUniverseBackground()
        rootFrame.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        universeBus?.bringToFront()

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(10))
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(TextView(this).apply {
            text = "⚡ PS PKG FREEDOM HUB"
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            setTextColor(theme.primary)
        })
        titles.addView(TextView(this).apply {
            text = "CONVERTISSEUR • UNIVERS : " + when (currentTheme) { "FORTNITE" -> "FORTNITE"; "GOW" -> "GOD OF WAR"; else -> "SOMBRE CLASSIQUE" }
            textSize = 9f
            typeface = Typeface.MONOSPACE
            setTextColor(theme.secondary)
            setPadding(0, dp(2), 0, 0)
        })
        header.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        menuButton = customButton("⚙️ MENU", theme.menu.first, theme.menu.second, 0) { openMainMenu() }
        header.addView(menuButton, LinearLayout.LayoutParams(-2, -2))
        root.addView(header)

        addSection(root, "1. SOURCE")
        val sourceCard = createCard(root)
        chooseFileButton = customButton("CHOISIR LES FICHIERS", theme.pick.first, theme.pick.second, 1) { pickFile() }
        sourceCard.addView(chooseFileButton, lp())
        chooseFolderButton = customButton("📁  CHOISIR UN DOSSIER COMPLET", theme.folder.first, theme.folder.second, 2) { pickSourceFolder() }
        sourceCard.addView(chooseFolderButton, lp())
        sourceLabel = bodyText("Aucune source sélectionnée")
        sourceCard.addView(sourceLabel)
        sourceCoverFrame = FrameLayout(this).apply {
            visibility = View.GONE
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = GradientDrawable().apply {
                setColor(theme.card)
                cornerRadius = dp(12).toFloat()
                setStroke(dp(2), Color.parseColor(theme.border))
            }
            elevation = dp(5).toFloat()
        }
        sourceCover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                cornerRadius = dp(9).toFloat()
            }
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        sourceCoverFrame.addView(sourceCover, FrameLayout.LayoutParams(dp(96), dp(96), Gravity.CENTER))
        sourceCard.addView(sourceCoverFrame, LinearLayout.LayoutParams(dp(102), dp(102)).apply { topMargin = dp(8) })
        startCoverGlow()

        addSection(root, "2. FORMAT DE SORTIE")
        val formatCard = createCard(root)
        chooseFormatButton = customButton("CHOISIR LE FORMAT", theme.output.first, theme.output.second, 2) { showFormatPicker() }
        formatCard.addView(chooseFormatButton, lp())
        formatLabel = bodyText("FFPFSC (interne : exFAT)")
        formatCard.addView(formatLabel)

        addSection(root, "3. DESTINATION")
        val destinationCard = createCard(root)
        chooseDestinationButton = customButton("📂  CHOISIR LE DOSSIER DE DESTINATION", theme.output.first, theme.output.second, 2) { pickDestination() }
        chooseDestinationButton.isEnabled = false
        chooseDestinationButton.alpha = 0.45f
        destinationCard.addView(chooseDestinationButton, lp())
        destinationLabel = bodyText("Aucun dossier de destination sélectionné")
        destinationCard.addView(destinationLabel)

        addSection(root, "4. CONVERSION")
        val actionCard = createCard(root)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                progressTintList = ColorStateList.valueOf(theme.secondary)
            }
        }
        actionCard.addView(progress, lp())
        statusLabel = bodyText("Le moteur détectera automatiquement le format de la source.")
        actionCard.addView(statusLabel)
        startButton = customButton("▶  LANCER LA CONVERSION", theme.action.first, theme.action.second, 0) { startConversion() }
        actionCard.addView(startButton, lp())

        root.addView(TextView(this).apply {
            text = "Version du moteur : 0.7.0 • La source originale n'est jamais modifiée."
            textSize = 10f
            setTextColor(theme.dim)
            setPadding(dp(2), dp(12), dp(2), dp(8))
        })
        setContentView(rootFrame)
    }


    private fun rebuildForUniverseChange() {
        universeHandler.removeCallbacksAndMessages(null)
        universeVideo?.stopPlayback()
        universeVideo = null
        universeBus?.animate()?.cancel()
        universeBus = null
        buildScreen()
        sourceLabel.text = when {
            sourceUri == null -> "Aucune source sélectionnée"
            sourceIsDirectory -> "Dossier complet : " + sourceName
            else -> "Fichier : " + sourceName
        }
        destinationLabel.text = if (destinationUri == null) "Aucun dossier de destination sélectionné"
            else "Destination : " + (DocumentFile.fromTreeUri(this, destinationUri!!)?.name ?: "Dossier sélectionné")
        chooseDestinationButton.isEnabled = sourceUri != null
        chooseDestinationButton.alpha = if (sourceUri != null) 1f else 0.45f
        updateFormatLabel()
        sourceCoverBitmap?.let {
            sourceCover.setImageBitmap(it)
            sourceCoverFrame.visibility = View.VISIBLE
        }
        setContentView(rootFrame)
        scheduleUniverseBus()
    }

    private fun setupUniverseBackground() {
        val videoName = when (currentTheme) {
            "FORTNITE" -> "fn_bg"
            "GOW" -> "gow_bg"
            else -> null
        }
        if (videoName != null) {
            val videoId = resources.getIdentifier(videoName, "raw", packageName)
            if (videoId != 0) {
                val video = AspectRatioVideoView(this).apply {
                    setVideoURI(Uri.parse("android.resource://" + packageName + "/" + videoId))
                    setOnPreparedListener { player ->
                        player.isLooping = true
                        player.setVolume(0f, 0f)
                        setVideoSize(player.videoWidth, player.videoHeight)
                        start()
                    }
                }
                universeVideo = video
                rootFrame.addView(video, FrameLayout.LayoutParams(-1, -1))
            }
        }
        if (currentTheme == "FORTNITE") {
            val busRes = listOf("fn_bus", "img_fn_bus", "bus").firstNotNullOfOrNull { name ->
                resources.getIdentifier(name, "drawable", packageName).takeIf { it != 0 }
            }
            if (busRes != null) {
                val bus = ImageView(this).apply {
                    setImageResource(busRes)
                    visibility = View.GONE
                }
                universeBus = bus
                rootFrame.addView(bus, FrameLayout.LayoutParams(dp(170), dp(105), Gravity.TOP or Gravity.START))
            }
        }
    }

    private fun scheduleUniverseBus() {
        if (currentTheme != "FORTNITE" || universeBus == null) return
        universeHandler.postDelayed({
            val bus = universeBus ?: return@postDelayed
            val width = rootFrame.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
            val height = rootFrame.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
            val right = universeRandom.nextBoolean()
            bus.translationX = if (right) -dp(190).toFloat() else width.toFloat()
            bus.translationY = dp(25) + universeRandom.nextFloat() * (height * 0.4f)
            bus.scaleX = if (right) 1.2f else -1.2f
            bus.visibility = View.VISIBLE
            if (BuildConfig.FLAVOR != "lite") {
                runCatching {
                    universeBusPlayer?.release()
                    val soundId = resources.getIdentifier("bus_sound", "raw", packageName)
                    if (soundId != 0) {
                        universeBusPlayer = MediaPlayer.create(this, soundId)?.apply { start() }
                    }
                }
            }
            bus.animate().translationX(if (right) width + dp(190).toFloat() else -dp(190).toFloat())
                .setDuration(5500L).withEndAction {
                    bus.visibility = View.GONE
                    scheduleUniverseBus()
                }.start()
        }, 800L)
    }

    private fun startCoverGlow() {
        val base = Color.parseColor(theme.border)
        val bright = Color.WHITE
        coverGlowAnimator?.cancel()
        coverGlowAnimator = ValueAnimator.ofArgb(base, bright).apply {
            duration = 950L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            addUpdateListener { animator ->
                val color = animator.animatedValue as Int
                (sourceCoverFrame.background as? GradientDrawable)?.setStroke(dp(2), color)
                sourceCoverFrame.invalidate()
            }
            start()
        }
    }

    override fun onStart() {
        super.onStart()
        getSharedPreferences("pkg_prefs", MODE_PRIVATE).edit().putBoolean("converter_active", true).apply()
        MainActivity.setConverterMediaVisible(true)
        scheduleUniverseBus()
    }

    override fun onStop() {
        getSharedPreferences("pkg_prefs", MODE_PRIVATE).edit().putBoolean("converter_active", false).apply()
        universeHandler.removeCallbacksAndMessages(null)
        universeBus?.animate()?.cancel()
        universeBus?.visibility = View.GONE
        runCatching { universeBusPlayer?.stop(); universeBusPlayer?.release() }
        universeBusPlayer = null
        MainActivity.setConverterMediaVisible(false)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (universeVideo != null) universeVideo?.start()
    }

    override fun onPause() {
        universeVideo?.pause()
        super.onPause()
    }

    private fun fmt(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var index = -1
        do {
            value /= 1024.0
            index++
        } while (value >= 1024.0 && index < units.lastIndex)
        return String.format(Locale.FRANCE, "%.2f %s", value, units[index])
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }


    private fun openMainMenu() {
        if (busy) { toast("⚠️ Traitement en cours !"); return }
        val prefs = getSharedPreferences("pkg_prefs", MODE_PRIVATE)
        val mode = if (prefs.getString("app_mode", "MERGE") == "SPLIT") "SPLIT" else "MERGE"
        HubSharedMenu.show(
            activity = this,
            cardColor = theme.card,
            borderColor = theme.border,
            primaryColor = theme.primary,
            labels = HubSharedMenu.Labels(
                title = "⚙️ OPTIONS & MENU",
                mode = if (mode == "MERGE") "📂 Basculer en Mode Splitter" else "🔗 Basculer en Mode Fusion",
                converter = "🔄 Convertisseur",
                universe = "🎨 Changer d'Univers",
                language = "🌐 Changer la Langue / Language",
                updates = "🔄 Vérifier les mises à jour",
                bug = "🐞 Signaler un bug",
                about = "ℹ️ À propos (V2.2.0)"
            ),
            includeUniverse = BuildConfig.FLAVOR != "lite",
            onMode = {
                val next = if (mode == "MERGE") "SPLIT" else "MERGE"
                prefs.edit().putString("app_mode", next).apply()
                // Retourne réellement à l'écran principal ; MainActivity relit le mode dans onResume().
                finish()
            },
            onConverter = { toast("Tu es déjà dans le convertisseur.") },
            onUniverse = { showConverterUniversePicker() },
            onLanguage = { showConverterLanguagePicker() },
            onUpdates = {
                startActivity(Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra("open_update_check", true)
                    putExtra("return_to_converter", true)
                })
            },
            onBug = {
                startActivity(Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra("open_bug_report", true)
                    putExtra("return_to_converter", true)
                })
            },
            onAbout = { toast("PS PKG Freedom Hub v2.2.0") }
        )
    }

    private fun showConverterUniversePicker() {
        HubSharedMenu.showUniversePicker(this, theme.card, theme.border, theme.primary, currentTheme) { selected ->
            if (selected != currentTheme) {
                currentTheme = selected
                getSharedPreferences("pkg_prefs", MODE_PRIVATE).edit().putString("theme", selected).apply()
                MainActivity.applyThemeFromConverter(selected)
                theme = resolveTheme(selected)
                rebuildForUniverseChange()
                toast("Univers modifié : " + selected)
            }
        }
    }

    private fun showConverterLanguagePicker() {
        val prefs = getSharedPreferences("pkg_prefs", MODE_PRIVATE)
        val currentLanguage = prefs.getString("lang", "fr") ?: "fr"
        HubSharedMenu.showLanguagePicker(
            activity = this,
            cardColor = theme.card,
            borderColor = theme.border,
            primaryColor = theme.primary,
            currentLanguage = currentLanguage
        ) { selected ->
            prefs.edit().putString("lang", selected).apply()
            toast("Langue enregistrée.")
        }
    }

    private fun addSection(parent: LinearLayout, label: String) {
        parent.addView(TextView(this).apply {
            text = label
            textSize = 12f
            setTextColor(theme.secondary)
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(0, dp(12), 0, dp(7))
        })
    }

    private fun createCard(parent: LinearLayout): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                setColor(theme.card)
                cornerRadius = dp(8).toFloat()
                setStroke(dp(2), Color.parseColor(theme.border))
            }
        }
        cards.add(card)
        parent.addView(card, lpCard())
        return card
    }

    private fun bodyText(value: String) = TextView(this).apply {
        text = value
        textSize = 11f
        setTextColor(theme.dim)
        typeface = Typeface.MONOSPACE
        setPadding(0, dp(7), 0, dp(4))
    }

    private fun customButton(labelText: String, bgHex: String, borderHexStr: String, treeSide: Int = 0, action: () -> Unit): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        if (currentTheme == "FORTNITE" && (treeSide == 1 || treeSide == 3)) {
            val treeRes = getResId("fn_tree1")
            if (treeRes != 0) container.addView(ImageView(this).apply {
                setImageResource(treeRes); scaleType = ImageView.ScaleType.FIT_CENTER
            }, LinearLayout.LayoutParams(dp(54), dp(78)).apply { rightMargin = dp(8) })
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val normalBg = GradientDrawable().apply {
            setColor(Color.parseColor(bgHex)); cornerRadius = dp(6).toFloat()
            setStroke(dp(2), Color.parseColor(borderHexStr))
        }
        val pressedBg = GradientDrawable().apply {
            setColor(Color.parseColor(theme.press)); cornerRadius = dp(6).toFloat()
            setStroke(dp(3), Color.WHITE)
        }
        content.background = normalBg
        content.addView(TextView(this).apply {
            text = labelText; setTextColor(Color.WHITE); textSize = 13f
            setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(-2, -2))
        container.addView(content, LinearLayout.LayoutParams(0, -2, 1f))
        if (currentTheme == "FORTNITE" && (treeSide == 2 || treeSide == 3)) {
            val treeRes = getResId("fn_tree2")
            if (treeRes != 0) container.addView(ImageView(this).apply {
                setImageResource(treeRes); scaleType = ImageView.ScaleType.FIT_CENTER
            }, LinearLayout.LayoutParams(dp(54), dp(78)).apply { leftMargin = dp(8) })
        }
        content.setOnClickListener {
            if (busy) { toast("⚠️ Traitement en cours, veuillez patienter..."); return@setOnClickListener }
            runCatching { (getSystemService(VIBRATOR_SERVICE) as? Vibrator)?.vibrate(
                VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE)) }
            if (currentTheme == "GOW") playClickSound("gow_click")
            else if (currentTheme == "FORTNITE") playClickSound("fn_click")
            action()
        }
        content.setOnTouchListener { view, event ->
            if (busy) return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> { view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(60).start(); view.background = pressedBg }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { view.animate().scaleX(1f).scaleY(1f).setDuration(80).start(); view.background = normalBg }
            }
            false
        }
        return container
    }


private fun getResId(name: String): Int {
        var id = resources.getIdentifier(name, "drawable", packageName)
        if (id == 0) id = resources.getIdentifier("img_$name", "drawable", packageName)
        return id
    }

private fun playClickSound(soundName: String) {
        try {
            var resId = resources.getIdentifier(soundName, "raw", packageName)
            if (resId == 0) resId = resources.getIdentifier("img_$soundName", "raw", packageName)
            if (resId != 0) {
                clickPlayer?.release()
                clickPlayer = MediaPlayer.create(this, resId)
                clickPlayer?.start()
            }
        } catch (_: Exception) {}
    }

private fun extractPkgIcon(u: Uri): Bitmap? {
        val pngSignature = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val pngEnd = byteArrayOf(0, 0, 0, 0, 0x49, 0x45, 0x4E, 0x44, 0xAE.toByte(), 0x42, 0x60, 0x82.toByte())
        val maxImageBytes = 8 * 1024 * 1024

        fun decodeCandidate(bytes: ByteArray): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth !in 48..8192 || bounds.outHeight !in 48..8192 ||
                bounds.outWidth.toLong() * bounds.outHeight.toLong() > 16_000_000L
            ) return null

            val options = BitmapFactory.Options()
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 512) sample *= 2
            options.inSampleSize = sample
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }

        return try {
            contentResolver.openInputStream(u)?.use { input ->
                val buffer = ByteArray(64 * 1024)
                val window = ByteArray(12)
                val tail = ByteArray(12)
                var windowCount = 0
                var tailCount = 0
                var capture: ByteArrayOutputStream? = null
                var format = ""
                var expectedLength = -1

                fun hasSuffix(vararg values: Int): Boolean {
                    if (windowCount < values.size) return false
                    val offset = windowCount - values.size
                    for (i in values.indices) {
                        if ((window[offset + i].toInt() and 0xFF) != values[i]) return false
                    }
                    return true
                }

                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (n == 0) continue

                    for (i in 0 until n) {
                        val value = buffer[i]
                        val activeCapture = capture
                        if (activeCapture != null) {
                            activeCapture.write(value.toInt() and 0xFF)
                            if (tailCount < tail.size) tail[tailCount++] = value
                            else {
                                System.arraycopy(tail, 1, tail, 0, tail.size - 1)
                                tail[tail.size - 1] = value
                            }

                            val complete = when (format) {
                                "PNG" -> tailCount == pngEnd.size && tail.contentEquals(pngEnd)
                                "JPEG" -> tailCount >= 2 &&
                                    (tail[tailCount - 2].toInt() and 0xFF) == 0xFF &&
                                    (tail[tailCount - 1].toInt() and 0xFF) == 0xD9
                                "WEBP" -> expectedLength > 0 && activeCapture.size() >= expectedLength
                                else -> false
                            }

                            if (complete) {
                                decodeCandidate(activeCapture.toByteArray())?.let { return@use it }
                                capture = null
                                format = ""
                                expectedLength = -1
                                windowCount = 0
                                tailCount = 0
                            } else if (activeCapture.size() > maxImageBytes) {
                                capture = null
                                format = ""
                                expectedLength = -1
                                windowCount = 0
                                tailCount = 0
                            }
                        } else {
                            if (windowCount < window.size) window[windowCount++] = value
                            else {
                                System.arraycopy(window, 1, window, 0, window.size - 1)
                                window[window.size - 1] = value
                            }

                            when {
                                windowCount >= pngSignature.size &&
                                    hasSuffix(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> {
                                    capture = ByteArrayOutputStream().apply { write(pngSignature) }
                                    format = "PNG"
                                    tailCount = 0
                                }
                                hasSuffix(0xFF, 0xD8, 0xFF) -> {
                                    val header = window.copyOfRange(windowCount - 3, windowCount)
                                    capture = ByteArrayOutputStream().apply { write(header) }
                                    format = "JPEG"
                                    tailCount = 0
                                }
                                windowCount >= 12 && hasSuffix(0x52, 0x49, 0x46, 0x46,
                                    window[windowCount - 8].toInt() and 0xFF,
                                    window[windowCount - 7].toInt() and 0xFF,
                                    window[windowCount - 6].toInt() and 0xFF,
                                    window[windowCount - 5].toInt() and 0xFF,
                                    0x57, 0x45, 0x42, 0x50) -> {
                                    val header = window.copyOfRange(windowCount - 12, windowCount)
                                    val riffSize = (header[4].toLong() and 0xFF) or
                                        ((header[5].toLong() and 0xFF) shl 8) or
                                        ((header[6].toLong() and 0xFF) shl 16) or
                                        ((header[7].toLong() and 0xFF) shl 24)
                                    val totalLength = riffSize + 8
                                    if (totalLength in 12..maxImageBytes.toLong()) {
                                        capture = ByteArrayOutputStream().apply { write(header) }
                                        format = "WEBP"
                                        expectedLength = totalLength.toInt()
                                        tailCount = 0
                                        if (expectedLength == 12) {
                                            decodeCandidate(header)?.let { return@use it }
                                            capture = null
                                            format = ""
                                            expectedLength = -1
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                null
            }
        } catch (_: Exception) { null }
    }
    private fun showThemedChoice(title: String, labels: List<String>, selected: Int, onChoose: (Int) -> Unit) {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(12))
            background = GradientDrawable().apply {
                setColor(theme.card)
                cornerRadius = dp(10).toFloat()
                setStroke(dp(2), Color.parseColor(theme.border))
            }
        }
        panel.addView(TextView(this).apply {
            text = title
            textSize = 14f
            setTextColor(theme.primary)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(10))
        })
        val dialog = AlertDialog.Builder(this).setView(panel).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        labels.forEachIndexed { index, label ->
            panel.addView(customButton((if (index == selected) "▶  " else "    ") + label,
                if (index == selected) theme.action.first else theme.pick.first,
                if (index == selected) theme.action.second else theme.pick.second) {
                dialog.dismiss()
                onChoose(index)
            }, lp())
        }
        panel.addView(customButton("ANNULER", theme.cancel.first, theme.cancel.second) { dialog.dismiss() }, lp())
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
    }

    private fun showFormatPicker() {
        val labels = listOf("Dossier de jeu", "exFAT", "FFPKG", "FFPFS", "FFPFSC (conteneur compressé)", "PKG debug / FPKG")
        val values = listOf("folder", "exfat", "ffpkg", "ffpfs", "ffpfsc", "pkg")
        showThemedChoice("FORMAT DE DESTINATION", labels, values.indexOf(targetFormat)) { index ->
            targetFormat = values[index]
            if (targetFormat == "ffpfsc") {
                val innerLabels = listOf("exFAT", "FFPKG", "FFPFS")
                val innerValues = listOf("exfat", "ffpkg", "ffpfs")
                showThemedChoice("FORMAT INTERNE DU FFPFSC", innerLabels, innerValues.indexOf(innerFormat)) { innerIndex ->
                    innerFormat = innerValues[innerIndex]
                    updateFormatLabel()
                }
            } else updateFormatLabel()
        }
    }

    private fun updateFormatLabel() {
        val label = when (targetFormat) {
            "folder" -> "Dossier de jeu"
            "exfat" -> "exFAT"
            "ffpkg" -> "FFPKG"
            "ffpfs" -> "FFPFS"
            "ffpfsc" -> "FFPFSC (interne : $innerFormat)"
            "pkg" -> "PKG debug / FPKG"
            else -> targetFormat
        }
        formatLabel.text = label
        (chooseFormatButton as? View)?.contentDescription = "Modifier le format : $label"
    }

    private fun pickFile() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }, REQUEST_SOURCE_FILE)
    }

    private fun pickSourceFolder() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }, REQUEST_SOURCE_FOLDER)
    }

    private fun pickDestination() {
        if (sourceUri == null) { statusLabel.text = "Sélectionne d’abord une source."; return }
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }, REQUEST_DESTINATION)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            REQUEST_SOURCE_FILE -> {
                sourceUri = uri
                destinationUri = null
                destinationLabel.text = "Aucun dossier de destination sélectionné"
                sourceIsDirectory = false
                runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                sourceName = displayName(uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Fichier source"
                selectedSourceIsPkg = sourceName.endsWith(".pkg", true)
                sourceLabel.text = "Fichier : $sourceName"
                chooseDestinationButton.isEnabled = true
                chooseDestinationButton.alpha = 1f
                sourceCoverBitmap = null
                sourceCover.setImageDrawable(null)
                sourceCoverFrame.visibility = View.VISIBLE
                statusLabel.text = "Source prête. Lecture de la jaquette…"
                worker.execute {
                    val bitmap = extractPkgIcon(uri)
                    runOnUiThread {
                        if (sourceUri == uri && bitmap != null) {
                            sourceCoverBitmap = bitmap
                            sourceCover.setImageBitmap(bitmap)
                            statusLabel.text = "PKG sélectionné • jaquette détectée."
                        } else if (sourceUri == uri) statusLabel.text = "PKG sélectionné • aucune jaquette intégrée détectée."
                    }
                }
            }
            REQUEST_SOURCE_FOLDER -> {
                sourceUri = uri
                destinationUri = null
                destinationLabel.text = "Aucun dossier de destination sélectionné"
                sourceIsDirectory = true
                runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                sourceName = DocumentFile.fromTreeUri(this, uri)?.name ?: "Dossier source"
                selectedSourceIsPkg = false
                sourceCoverFrame.visibility = View.VISIBLE
                sourceCoverBitmap = null
                sourceCover.setImageDrawable(null)
                sourceLabel.text = "Dossier complet : $sourceName"
                chooseDestinationButton.isEnabled = true
                chooseDestinationButton.alpha = 1f
                statusLabel.text = "Recherche de la jaquette du dump…"
                worker.execute {
                    val bitmap = findFolderCover(uri)
                    runOnUiThread {
                        if (sourceUri == uri && bitmap != null) {
                            sourceCoverBitmap = bitmap
                            sourceCover.setImageBitmap(bitmap)
                            statusLabel.text = "Jaquette du dump détectée."
                        } else if (sourceUri == uri) {
                            sourceCoverFrame.visibility = View.GONE
                            statusLabel.text = "Dossier source prêt. Aucune jaquette trouvée."
                        }
                    }
                }
            }
            REQUEST_DESTINATION -> {
                destinationUri = uri
                runCatching {
                    contentResolver.takePersistableUriPermission(uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }
                destinationLabel.text = "Destination : " + (DocumentFile.fromTreeUri(this, uri)?.name ?: "Dossier sélectionné")
                statusLabel.text = "Dossier de destination prêt."
            }
        }
    }

    private fun startConversion() {
        val selectedSource = sourceUri
        val selectedDestination = destinationUri
        if (selectedSource == null) {
            statusLabel.text = "Sélectionne un fichier ou un dossier source."
            return
        }
        if (selectedDestination == null) {
            statusLabel.text = "Sélectionne un dossier de destination."
            return
        }

        busy = true
        setControlsEnabled(false)
        progress.visibility = View.VISIBLE
        progress.isIndeterminate = true
        statusLabel.text = "Préparation de la source…"

        worker.execute {
            var stagedSource: File? = null
            var generatedOutput: File? = null
            try {
                val workDir = getExternalFilesDir("converter-work") ?: cacheDir
                if (!workDir.exists() && !workDir.mkdirs()) error("Impossible de créer le dossier de travail.")
                val stamp = System.currentTimeMillis()
                val extension = sourceName.substringAfterLast('.', "bin").lowercase(Locale.ROOT)
                    .takeIf { !sourceIsDirectory && it.matches(Regex("[a-z0-9]{1,8}")) } ?: "bin"
                stagedSource = if (sourceIsDirectory) File(workDir, "source-$stamp")
                    else File(workDir, "source-$stamp.$extension")

                if (sourceIsDirectory) {
                    val tree = DocumentFile.fromTreeUri(this, selectedSource)
                        ?: error("Android n'a pas pu ouvrir le dossier source.")
                    copyDocumentTree(tree, stagedSource!!)
                    if (stagedSource!!.listFiles().isNullOrEmpty()) error("Le dossier source est vide ou inaccessible.")
                } else {
                    contentResolver.openInputStream(selectedSource)?.use { input ->
                        FileOutputStream(stagedSource!!).use { output -> input.copyTo(output) }
                    } ?: error("Impossible de lire le fichier source.")
                }

                runOnUiThread { statusLabel.text = "Le moteur 0.7.0 convertit la source… Vérification complète activée." }
                val extensionOut = when (targetFormat) {
                    "folder" -> ""
                    "exfat" -> ".exfat"
                    "ffpkg" -> ".ffpkg"
                    "ffpfs" -> ".ffpfs"
                    "ffpfsc" -> ".ffpfsc"
                    "pkg" -> ".pkg"
                    else -> error("Format de sortie non pris en charge.")
                }
                val baseName = (if (sourceIsDirectory) sourceName else sourceName.substringBeforeLast('.', sourceName))
                    .ifBlank { "dump-converti" }.replace(Regex("[^A-Za-z0-9._ -]"), "_")
                generatedOutput = if (targetFormat == "folder") File(workDir, "output-$stamp")
                    else File(workDir, "output-$stamp$extensionOut")

                val result = NativeEngine.convert(
                    stagedSource!!.absolutePath,
                    generatedOutput!!.absolutePath,
                    targetFormat,
                    innerFormat,
                    "",
                    object : NativeProgressCallback {
                        override fun onProgress(stage: String, done: Long, total: Long) {
                            runOnUiThread {
                                statusLabel.text = if (total > 0L) "$stage : ${fmt(done)} / ${fmt(total)} (${(done * 100L / total).coerceIn(0L, 100L)}%)" else stage
                                progress.isIndeterminate = total <= 0L
                                if (total > 0L) progress.progress = ((done.toDouble() / total.toDouble()) * 1000.0).toInt().coerceIn(0, 1000)
                            }
                        }
                    }
                )
                if (result.startsWith("ERROR:")) error(result.removePrefix("ERROR:").trim())
                val valid = if (targetFormat == "folder") generatedOutput!!.isDirectory
                    else generatedOutput!!.isFile && generatedOutput!!.length() > 0L
                if (!valid) error("Le moteur n'a pas produit une sortie valide.")

                runOnUiThread { statusLabel.text = "Conversion terminée. Export du résultat…" }
                val destinationRoot = DocumentFile.fromTreeUri(this, selectedDestination)
                    ?: error("Impossible d'ouvrir le dossier de destination.")
                if (!destinationRoot.isDirectory || !destinationRoot.canWrite()) error("Le dossier de destination n'est pas accessible en écriture.")
                val outputName = if (targetFormat == "folder") baseName else baseName + extensionOut
                if (targetFormat == "folder") {
                    val targetFolder = destinationRoot.createDirectory(uniqueName(destinationRoot, outputName))
                        ?: error("Impossible de créer le dossier de sortie.")
                    copyLocalTreeToDocument(generatedOutput!!, targetFolder)
                } else {
                    val targetFile = destinationRoot.createFile("application/octet-stream", uniqueName(destinationRoot, outputName))
                        ?: error("Impossible de créer le fichier de sortie.")
                    contentResolver.openOutputStream(targetFile.uri, "w")?.use { output ->
                        FileInputStream(generatedOutput!!).use { input -> input.copyTo(output) }
                    } ?: error("Impossible d'écrire le résultat dans la destination.")
                }

                runOnUiThread {
                    statusLabel.text = "✓ Conversion et export terminés : $outputName"
                    Toast.makeText(this, "Conversion terminée avec succès.", Toast.LENGTH_LONG).show()
                }
            } catch (error: Exception) {
                runOnUiThread {
                    statusLabel.text = "Échec : " + (error.message ?: error.javaClass.simpleName)
                    Toast.makeText(this, "Échec de la conversion.", Toast.LENGTH_LONG).show()
                }
            } finally {
                stagedSource?.let { deleteRecursivelyQuietly(it) }
                generatedOutput?.let { deleteRecursivelyQuietly(it) }
                runOnUiThread {
                    progress.visibility = View.GONE
                    busy = false
                    setControlsEnabled(true)
                }
            }
        }
    }

    private fun copyDocumentTree(source: DocumentFile, target: File) {
        if (!source.isDirectory) error("La source sélectionnée n'est pas un dossier.")
        if (!target.mkdirs() && !target.isDirectory) error("Impossible de créer le dossier temporaire.")
        for (child in source.listFiles()) {
            val name = child.name ?: continue
            val output = File(target, File(name).name)
            if (child.isDirectory) copyDocumentTree(child, output)
            else contentResolver.openInputStream(child.uri)?.use { input ->
                FileOutputStream(output).use { stream -> input.copyTo(stream) }
            } ?: error("Lecture impossible : $name")
        }
    }

    /**
     * Recherche la jaquette d'un dump uniquement dans le convertisseur.
     * Priorité aux emplacements habituels des dumps PS4, puis aux autres
     * images présentes dans l'arborescence.
     */
    private fun findFolderCover(treeUri: Uri): Bitmap? {
        data class Candidate(val file: DocumentFile, val priority: Int)

        val candidates = ArrayList<Candidate>()
        var visited = 0
        val maxEntries = 3000
        val maxDepth = 12

        fun priority(file: DocumentFile, relativePath: String): Int {
            val name = file.name?.lowercase(Locale.ROOT) ?: return Int.MAX_VALUE
            val path = relativePath.lowercase(Locale.ROOT)
            val isImage = name.endsWith(".png") || name.endsWith(".jpg") ||
                name.endsWith(".jpeg") || name.endsWith(".webp")
            if (!isImage) return Int.MAX_VALUE

            return when {
                name == "icon0.png" && (path.contains("sce_sys") || path.contains("ps4_game")) -> 0
                name == "icon0.png" -> 1
                name == "icon0.jpg" || name == "icon0.jpeg" || name == "icon0.webp" -> 2
                name in setOf("cover.png", "cover.jpg", "cover.jpeg", "cover.webp",
                    "game.png", "game.jpg", "game.jpeg", "game.webp") -> 3
                name.startsWith("icon0.") -> 4
                else -> 10
            }
        }

        fun scan(folder: DocumentFile, relativePath: String, depth: Int) {
            if (depth > maxDepth || visited >= maxEntries) return
            val children = runCatching { folder.listFiles() }.getOrNull() ?: return
            for (child in children) {
                if (visited++ >= maxEntries) break
                val name = child.name ?: continue
                val childPath = if (relativePath.isEmpty()) name else "$relativePath/$name"
                if (child.isDirectory) {
                    scan(child, childPath, depth + 1)
                } else {
                    val rank = priority(child, childPath)
                    if (rank != Int.MAX_VALUE) candidates.add(Candidate(child, rank))
                }
            }
        }

        fun decode(file: DocumentFile): Bitmap? {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            runCatching {
                contentResolver.openInputStream(file.uri)?.use {
                    BitmapFactory.decodeStream(it, null, bounds)
                }
            }.getOrNull()
            if (bounds.outWidth !in 48..8192 || bounds.outHeight !in 48..8192 ||
                bounds.outWidth.toLong() * bounds.outHeight.toLong() > 16_000_000L
            ) return null

            val options = BitmapFactory.Options()
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 768) sample *= 2
            options.inSampleSize = sample
            return runCatching {
                contentResolver.openInputStream(file.uri)?.use {
                    BitmapFactory.decodeStream(it, null, options)
                }
            }.getOrNull()
        }

        return runCatching {
            val root = DocumentFile.fromTreeUri(this, treeUri) ?: return@runCatching null
            scan(root, "", 0)
            candidates.sortBy { it.priority }
            for (candidate in candidates) {
                val bitmap = decode(candidate.file)
                if (bitmap != null) return@runCatching bitmap
            }
            null
        }.getOrNull()
    }

    private fun copyLocalTreeToDocument(source: File, target: DocumentFile) {
        val children = source.listFiles() ?: error("Impossible de lire le dossier de sortie.")
        for (child in children) {
            if (child.isDirectory) {
                val dir = target.createDirectory(child.name ?: "dossier") ?: error("Création impossible : ${child.name}")
                copyLocalTreeToDocument(child, dir)
            } else {
                val file = target.createFile("application/octet-stream", child.name ?: "fichier.bin")
                    ?: error("Création impossible : ${child.name}")
                contentResolver.openOutputStream(file.uri, "w")?.use { output ->
                    FileInputStream(child).use { input -> input.copyTo(output) }
                } ?: error("Écriture impossible : ${child.name}")
            }
        }
    }

    private fun uniqueName(parent: DocumentFile, wanted: String): String {
        if (parent.findFile(wanted) == null) return wanted
        val dot = wanted.lastIndexOf('.')
        val stem = if (dot > 0) wanted.substring(0, dot) else wanted
        val ext = if (dot > 0) wanted.substring(dot) else ""
        var index = 2
        while (parent.findFile("$stem ($index)$ext") != null) index++
        return "$stem ($index)$ext"
    }

    private fun displayName(uri: Uri): String? =
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    private fun deleteRecursivelyQuietly(file: File) { runCatching { file.deleteRecursively() } }

    private fun setControlsEnabled(enabled: Boolean) {
        listOf(chooseFileButton, chooseFolderButton, chooseFormatButton, startButton, menuButton)
            .forEach { it.isEnabled = enabled }
        chooseDestinationButton.isEnabled = enabled && sourceUri != null
        listOf(chooseFileButton, chooseFolderButton, chooseFormatButton, startButton, menuButton)
            .forEach { view -> view.alpha = if (enabled) 1f else 0.5f }
        chooseDestinationButton.alpha = if (enabled && sourceUri != null) 1f else 0.45f
    }

    private fun lp() = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(3) }
    private fun lpCard() = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        worker.shutdownNow()
        getSharedPreferences("pkg_prefs", MODE_PRIVATE).edit().putBoolean("converter_active", false).apply()
        universeHandler.removeCallbacksAndMessages(null)
        universeVideo?.stopPlayback()
        universeBus?.animate()?.cancel()
        runCatching { universeBusPlayer?.stop(); universeBusPlayer?.release() }
        universeBusPlayer = null
        coverGlowAnimator?.cancel()
        coverGlowAnimator = null
        runCatching { clickPlayer?.release() }
        clickPlayer = null
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_SOURCE_FILE = 4101
        private const val REQUEST_SOURCE_FOLDER = 4102
        private const val REQUEST_DESTINATION = 4103
    }
}
