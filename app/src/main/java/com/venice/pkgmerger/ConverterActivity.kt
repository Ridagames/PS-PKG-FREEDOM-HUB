package com.venice.pkgmerger

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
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
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Écran Dump Forge intégré au style visuel de PS PKG Freedom Hub.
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
    private val worker = Executors.newSingleThreadExecutor()
    private var sourceUri: Uri? = null
    private var sourceIsDirectory = false
    private var destinationUri: Uri? = null
    private var sourceName = ""
    private var targetFormat = "ffpfsc"
    private var innerFormat = "exfat"
    private var busy = false

    private lateinit var rootFrame: FrameLayout
    private lateinit var sourceLabel: TextView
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
        val currentTheme = if (BuildConfig.FLAVOR == "lite") "CLASSIC"
            else prefs.getString("theme", "CLASSIC") ?: "CLASSIC"
        theme = when (currentTheme) {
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
        buildScreen()
    }

    private fun buildScreen() {
        rootFrame = FrameLayout(this)
        val scroll = ScrollView(this).apply { setBackgroundColor(Color.TRANSPARENT) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
            setBackgroundColor(Color.TRANSPARENT)
        }
        scroll.addView(root)
        rootFrame.setBackgroundColor(theme.bg)
        rootFrame.addView(scroll, FrameLayout.LayoutParams(-1, -1))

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
            text = "UNIVERS : CONVERTISSEUR DUMP FORGE"
            textSize = 9f
            typeface = Typeface.MONOSPACE
            setTextColor(theme.secondary)
            setPadding(0, dp(2), 0, 0)
        })
        header.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        menuButton = customButton("⚙️ MENU", theme.menu.first, theme.menu.second) { openMainMenu() }
        header.addView(menuButton, LinearLayout.LayoutParams(-2, -2))
        root.addView(header)

        addSection(root, "1. SOURCE")
        val sourceCard = createCard(root)
        chooseFileButton = customButton("📄  CHOISIR UN FICHIER", theme.pick.first, theme.pick.second) { pickFile() }
        sourceCard.addView(chooseFileButton, lp())
        chooseFolderButton = customButton("📁  CHOISIR UN DOSSIER COMPLET", theme.folder.first, theme.folder.second) { pickSourceFolder() }
        sourceCard.addView(chooseFolderButton, lp())
        sourceLabel = bodyText("Aucune source sélectionnée")
        sourceCard.addView(sourceLabel)

        addSection(root, "2. FORMAT DE SORTIE")
        val formatCard = createCard(root)
        chooseFormatButton = customButton("CHOISIR LE FORMAT", theme.output.first, theme.output.second) { showFormatPicker() }
        formatCard.addView(chooseFormatButton, lp())
        formatLabel = bodyText("FFPFSC (interne : exFAT)")
        formatCard.addView(formatLabel)

        addSection(root, "3. DESTINATION")
        val destinationCard = createCard(root)
        chooseDestinationButton = customButton("📂  CHOISIR LE DOSSIER DE DESTINATION", theme.output.first, theme.output.second) { pickDestination() }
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
        startButton = customButton("▶  LANCER LA CONVERSION", theme.action.first, theme.action.second) { startConversion() }
        actionCard.addView(startButton, lp())

        root.addView(TextView(this).apply {
            text = "Dump Forge 0.7.0 • La source originale n'est jamais modifiée."
            textSize = 10f
            setTextColor(theme.dim)
            setPadding(dp(2), dp(12), dp(2), dp(8))
        })
        setContentView(rootFrame)
    }

    private fun openMainMenu() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("open_main_menu", true)
        }
        startActivity(intent)
        finish()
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

    private fun customButton(label: String, bg: String, border: String, action: () -> Unit): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        val content = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.parseColor(bg))
                cornerRadius = dp(6).toFloat()
                setStroke(dp(2), Color.parseColor(border))
            }
        }
        content.addView(TextView(this).apply {
            text = label
            textSize = 12f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
        })
        container.addView(content, LinearLayout.LayoutParams(0, -2, 1f))
        val normal = content.background
        val pressed = GradientDrawable().apply {
            setColor(Color.parseColor(theme.press))
            cornerRadius = dp(6).toFloat()
            setStroke(dp(3), Color.WHITE)
        }
        content.setOnClickListener {
            if (busy) return@setOnClickListener
            runCatching {
                (getSystemService(VIBRATOR_SERVICE) as? Vibrator)?.vibrate(
                    VibrationEffect.createOneShot(80, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            }
            action()
        }
        content.setOnTouchListener { view, event ->
            if (busy) return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(60).start()
                    view.background = pressed
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.animate().scaleX(1f).scaleY(1f).setDuration(80).start()
                    view.background = normal
                }
            }
            false
        }
        return container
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
                sourceIsDirectory = false
                runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                sourceName = displayName(uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Fichier source"
                sourceLabel.text = "Fichier : $sourceName"
                statusLabel.text = "Source prête. Détection automatique du format."
            }
            REQUEST_SOURCE_FOLDER -> {
                sourceUri = uri
                sourceIsDirectory = true
                runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                sourceName = DocumentFile.fromTreeUri(this, uri)?.name ?: "Dossier source"
                sourceLabel.text = "Dossier complet : $sourceName"
                statusLabel.text = "Dossier source prêt."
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
                val workDir = getExternalFilesDir("dump-forge") ?: cacheDir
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

                runOnUiThread { statusLabel.text = "Dump Forge 0.7.0 convertit la source… Vérification complète activée." }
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
                    ""
                )
                if (result.startsWith("ERROR:")) error(result.removePrefix("ERROR:").trim())
                val valid = if (targetFormat == "folder") generatedOutput!!.isDirectory
                    else generatedOutput!!.isFile && generatedOutput!!.length() > 0L
                if (!valid) error("Dump Forge n'a pas produit une sortie valide.")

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
        listOf(chooseFileButton, chooseFolderButton, chooseDestinationButton, chooseFormatButton, startButton, menuButton)
            .forEach { it.isEnabled = enabled }
        listOf(chooseFileButton, chooseFolderButton, chooseDestinationButton, chooseFormatButton, startButton, menuButton)
            .forEach { view ->
                if (!enabled) view.alpha = 0.5f else view.alpha = 1f
            }
    }

    private fun lp() = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(3) }
    private fun lpCard() = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_SOURCE_FILE = 4101
        private const val REQUEST_SOURCE_FOLDER = 4102
        private const val REQUEST_DESTINATION = 4103
    }
}
