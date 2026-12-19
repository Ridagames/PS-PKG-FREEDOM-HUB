package com.venice.pkgmerger

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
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
 * Écran de conversion Dump Forge intégré à PS PKG Freedom Hub.
 * Les sources peuvent être des fichiers ou des dossiers SAF complets.
 */
class ConverterActivity : Activity() {

    private val worker = Executors.newSingleThreadExecutor()
    private var sourceUri: Uri? = null
    private var sourceIsDirectory = false
    private var destinationUri: Uri? = null
    private var sourceName = ""
    private var basePkgUri: Uri? = null
    private var basePkgName = ""
    private var targetFormat = "ffpfsc"
    private var innerFormat = "exfat"
    private var busy = false

    private lateinit var sourceLabel: TextView
    private lateinit var basePkgLabel: TextView
    private lateinit var destinationLabel: TextView
    private lateinit var formatLabel: TextView
    private lateinit var statusLabel: TextView
    private lateinit var progress: ProgressBar
    private lateinit var startButton: Button
    private lateinit var chooseFileButton: Button
    private lateinit var chooseBasePkgButton: Button
    private lateinit var chooseFolderButton: Button
    private lateinit var chooseDestinationButton: Button
    private lateinit var chooseFormatButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
    }

    private fun buildScreen() {
        val background = Color.rgb(10, 14, 23)
        val panel = Color.rgb(24, 33, 48)
        val accent = Color.rgb(56, 189, 248)
        val muted = Color.rgb(165, 180, 199)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(background)
            setPadding(dp(18), dp(14), dp(18), dp(20))
        }
        val scroll = ScrollView(this).apply { addView(root) }

        val back = Button(this).apply {
            text = "←  RETOUR"
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setOnClickListener { finish() }
        }
        root.addView(back, matchWrap())

        val title = TextView(this).apply {
            text = "⚡ CONVERTISSEUR"
            textSize = 23f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, dp(8), 0, dp(4))
        }
        root.addView(title)

        val subtitle = TextView(this).apply {
            text = "MOTEUR DUMP FORGE • CONVERSION LOCALE ANDROID"
            textSize = 10f
            setTextColor(accent)
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(0, 0, 0, dp(16))
        }
        root.addView(subtitle)

        fun section(text: String) {
            root.addView(TextView(this).apply {
                this.text = text
                textSize = 12f
                setTextColor(accent)
                setTypeface(null, Typeface.BOLD)
                setPadding(0, dp(12), 0, dp(7))
            })
        }

        fun card(): LinearLayout {
            return LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(13), dp(12), dp(13), dp(12))
                this.background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(panel)
                    cornerRadius = dp(11).toFloat()
                    setStroke(dp(1), Color.rgb(55, 75, 100))
                }
            }.also { root.addView(it, matchWrap().apply { bottomMargin = dp(3) }) }
        }

        fun button(label: String, action: () -> Unit): Button {
            return Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(27, 105, 145)))
                setOnClickListener { if (!busy) action() }
            }
        }

        section("1. SOURCE")
        val sourceCard = card()
        chooseFileButton = button("📄  Choisir un fichier source") { pickFile() }
        sourceCard.addView(chooseFileButton, matchWrap())
        chooseFolderButton = button("📁  Choisir un dossier complet") { pickSourceFolder() }
        sourceCard.addView(chooseFolderButton, matchWrap())
        sourceLabel = TextView(this).apply {
            text = "Aucune source sélectionnée"
            textSize = 12f
            setTextColor(muted)
            setPadding(0, dp(8), 0, 0)
        }
        sourceCard.addView(sourceLabel)
        chooseBasePkgButton = button("🎮  Choisir le jeu PS4 de base (pour une mise à jour)") { pickBasePkg() }
        sourceCard.addView(chooseBasePkgButton, matchWrap())
        basePkgLabel = TextView(this).apply {
            text = "Jeu de base PS4 : non sélectionné"
            textSize = 11f
            setTextColor(muted)
            setPadding(0, dp(5), 0, 0)
        }
        sourceCard.addView(basePkgLabel)

        section("2. FORMAT DE SORTIE")
        val formatCard = card()
        chooseFormatButton = button("Choisir le format") { showFormatPicker() }
        formatCard.addView(chooseFormatButton, matchWrap())
        formatLabel = TextView(this).apply {
            text = "FFPFSC (conteneur compressé)"
            textSize = 12f
            setTextColor(muted)
            setPadding(0, dp(7), 0, 0)
        }
        formatCard.addView(formatLabel)

        section("3. DESTINATION")
        val destinationCard = card()
        chooseDestinationButton = button("📂  Choisir le dossier de destination") { pickDestination() }
        destinationCard.addView(chooseDestinationButton, matchWrap())
        destinationLabel = TextView(this).apply {
            text = "Aucun dossier de destination sélectionné"
            textSize = 12f
            setTextColor(muted)
            setPadding(0, dp(8), 0, 0)
        }
        destinationCard.addView(destinationLabel)

        section("4. CONVERSION")
        val actionCard = card()
        progress = ProgressBar(this).apply {
            isIndeterminate = true
            visibility = View.GONE
        }
        actionCard.addView(progress, matchWrap())
        statusLabel = TextView(this).apply {
            text = "Le moteur détectera automatiquement le format de la source."
            textSize = 12f
            setTextColor(muted)
            setPadding(0, dp(8), 0, dp(10))
        }
        actionCard.addView(statusLabel)
        startButton = button("▶  LANCER LA CONVERSION") { startConversion() }
        startButton.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(22, 145, 95)))
        actionCard.addView(startButton, matchWrap())

        val note = TextView(this).apply {
            text = "Les formats dépendent de la source. Pour convertir une mise à jour PS4, sélectionne aussi le PKG du jeu de base. La source originale n'est jamais modifiée."
            textSize = 10f
            setTextColor(muted)
            setPadding(dp(2), dp(14), dp(2), dp(8))
        }
        root.addView(note)
        setContentView(scroll)
    }

    private fun pickFile() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }, REQUEST_SOURCE_FILE)
    }

    private fun pickBasePkg() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }, REQUEST_BASE_PKG)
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

    private fun showFormatPicker() {
        val labels = arrayOf(
            "Dossier de jeu",
            "exFAT",
            "FFPKG",
            "FFPFS",
            "FFPFSC",
            "PKG debug / FPKG (PS4 ou PS5 selon la source)"
        )
        val values = arrayOf("folder", "exfat", "ffpkg", "ffpfs", "ffpfsc", "pkg")
        AlertDialog.Builder(this)
            .setTitle("FORMAT DE DESTINATION")
            .setSingleChoiceItems(labels, values.indexOf(targetFormat)) { dialog, which ->
                targetFormat = values[which]
                dialog.dismiss()
                if (targetFormat == "ffpfsc") showInnerFormatPicker() else updateFormatLabel()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun showInnerFormatPicker() {
        val labels = arrayOf("exFAT", "FFPKG", "FFPFS")
        val values = arrayOf("exfat", "ffpkg", "ffpfs")
        AlertDialog.Builder(this)
            .setTitle("FORMAT INTERNE DU FFPFSC")
            .setSingleChoiceItems(labels, values.indexOf(innerFormat)) { dialog, which ->
                innerFormat = values[which]
                dialog.dismiss()
                updateFormatLabel()
            }
            .setNegativeButton("Garder le choix actuel", null)
            .show()
    }

    private fun updateFormatLabel() {
        val label = when (targetFormat) {
            "folder" -> "Dossier de jeu"
            "exfat" -> "exFAT"
            "ffpkg" -> "FFPKG"
            "ffpfs" -> "FFPFS"
            "ffpfsc" -> "FFPFSC (interne : $innerFormat)"
            "pkg" -> "PKG debug / FPKG (PS4 ou PS5 selon la source)"
            else -> targetFormat
        }
        formatLabel.text = label
        chooseFormatButton.text = "Modifier le format"
    }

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
                statusLabel.text = "Source prête. Détection automatique du format à la conversion."
            }
            REQUEST_BASE_PKG -> {
                basePkgUri = uri
                runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                basePkgName = displayName(uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Jeu PS4 de base"
                basePkgLabel.text = "Jeu de base PS4 : $basePkgName"
                statusLabel.text = "Jeu de base sélectionné. Il sera utilisé pour fusionner une mise à jour PS4."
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
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                }
                destinationLabel.text = "Destination : " + (DocumentFile.fromTreeUri(this, uri)?.name ?: "Dossier sélectionné")
                statusLabel.text = "Dossier de destination prêt."
            }
        }
    }

    private fun startConversion() {
        val selectedSource = sourceUri
        val selectedDestination = destinationUri
        val selectedBasePkg = basePkgUri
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
        statusLabel.text = "Préparation de la source…"

        worker.execute {
            var stagedSource: File? = null
            var stagedBasePkg: File? = null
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

                if (selectedBasePkg != null) {
                    val baseExt = basePkgName.substringAfterLast('.', "pkg").lowercase(Locale.ROOT)
                        .takeIf { it.matches(Regex("[a-z0-9]{1,8}")) } ?: "pkg"
                    stagedBasePkg = File(workDir, "ps4-base-$stamp.$baseExt")
                    contentResolver.openInputStream(selectedBasePkg)?.use { input ->
                        FileOutputStream(stagedBasePkg!!).use { output -> input.copyTo(output) }
                    } ?: error("Impossible de lire le package PS4 de base.")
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
                val baseName = sourceName.substringBeforeLast('.', sourceName).ifBlank { "dump-converti" }
                    .replace(Regex("[^A-Za-z0-9._ -]"), "_")
                generatedOutput = if (targetFormat == "folder") File(workDir, "output-$stamp")
                    else File(workDir, "output-$stamp$extensionOut")

                val result = NativeEngine.convert(
                    stagedSource!!.absolutePath,
                    generatedOutput!!.absolutePath,
                    targetFormat,
                    innerFormat,
                    stagedBasePkg?.absolutePath ?: ""
                )
                if (result.startsWith("ERROR:")) error(result.removePrefix("ERROR:").trim())
                val valid = if (targetFormat == "folder") generatedOutput!!.isDirectory
                    else generatedOutput!!.isFile && generatedOutput!!.length() > 0L
                if (!valid) error("Dump Forge n'a pas produit une sortie valide.")

                runOnUiThread { statusLabel.text = "Conversion terminée. Export du résultat…" }
                val destinationRoot = DocumentFile.fromTreeUri(this, selectedDestination)
                    ?: error("Impossible d'ouvrir le dossier de destination.")
                if (!destinationRoot.isDirectory || !destinationRoot.canWrite()) {
                    error("Le dossier de destination n'est pas accessible en écriture.")
                }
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
                stagedBasePkg?.let { deleteRecursivelyQuietly(it) }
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
            val safe = File(name).name
            val output = File(target, safe)
            if (child.isDirectory) {
                copyDocumentTree(child, output)
            } else {
                contentResolver.openInputStream(child.uri)?.use { input ->
                    FileOutputStream(output).use { stream -> input.copyTo(stream) }
                } ?: error("Lecture impossible : $name")
            }
        }
    }

    private fun copyLocalTreeToDocument(source: File, target: DocumentFile) {
        val children = source.listFiles() ?: error("Impossible de lire le dossier de sortie.")
        for (child in children) {
            if (child.isDirectory) {
                val dir = target.createDirectory(child.name ?: "dossier")
                    ?: error("Création impossible : ${child.name}")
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

    private fun displayName(uri: Uri): String? {
        return contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }

    private fun deleteRecursivelyQuietly(file: File) {
        runCatching { file.deleteRecursively() }
    }

    private fun setControlsEnabled(enabled: Boolean) {
        chooseFileButton.isEnabled = enabled
        chooseBasePkgButton.isEnabled = enabled
        chooseFolderButton.isEnabled = enabled
        chooseDestinationButton.isEnabled = enabled
        chooseFormatButton.isEnabled = enabled
        startButton.isEnabled = enabled
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun matchWrap() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(5) }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    companion object {
        private const val REQUEST_SOURCE_FILE = 4101
        private const val REQUEST_SOURCE_FOLDER = 4102
        private const val REQUEST_DESTINATION = 4103
        private const val REQUEST_BASE_PKG = 4104
    }
}
