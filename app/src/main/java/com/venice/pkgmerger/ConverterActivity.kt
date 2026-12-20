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
import android.os.StatFs
import android.os.ParcelFileDescriptor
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
open class ConverterActivity : Activity() {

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
    private var currentLang: String = "fr"
    private val worker = Executors.newSingleThreadExecutor()
    private var clickPlayer: MediaPlayer? = null
    private var universeBusPlayer: MediaPlayer? = null
    private var sourceUri: Uri? = null
    private var sourceIsDirectory = false
    private var destinationUri: Uri? = null
    private var sourceName = ""
    private var targetFormat = "ffpfsc"
    private var innerFormat = "exfat"
    @Volatile private var busy = false
    @Volatile private var cancelRequested = false
    private var lastConverterNotifTime = 0L
    private var converterScreenVisible = false

    private lateinit var rootFrame: FrameLayout
    private lateinit var sourceLabel: TextView
    private lateinit var sourceInfoLabel: TextView
    private lateinit var removeSourceButton: View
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
    private lateinit var cancelConversionButton: View
    private lateinit var chooseFileButton: View
    private lateinit var chooseFolderButton: View
    private lateinit var chooseDestinationButton: View
    private lateinit var chooseFormatButton: View
    private lateinit var menuButton: View
    private val cards = ArrayList<LinearLayout>()

    protected fun showConverterScreen() {
        if (busy) return
        cleanupStaleConverterFiles()
        val prefs = getSharedPreferences("pkg_prefs", MODE_PRIVATE)
        currentTheme = if (BuildConfig.FLAVOR == "lite") "CLASSIC"
            else prefs.getString("theme", "CLASSIC") ?: "CLASSIC"
        currentLang = prefs.getString("lang", "fr") ?: "fr"
        theme = resolveTheme(currentTheme)
        converterScreenVisible = true
        prefs.edit().putBoolean("converter_active", true).apply()
        if (sourceUri != null) rebuildForUniverseChange() else {
            buildScreen()
            scheduleUniverseBus()
        }
        (this as? MainActivity)?.setConverterScreenMediaVisible(true)
    }

    protected fun isConverterScreenVisible(): Boolean = converterScreenVisible

    protected fun hideConverterScreen() {
        if (busy) { toast(tr("busy")); return }
        converterScreenVisible = false
        getSharedPreferences("pkg_prefs", MODE_PRIVATE).edit().putBoolean("converter_active", false).apply()
        universeHandler.removeCallbacksAndMessages(null)
        runCatching { universeVideo?.stopPlayback() }
        universeVideo = null
        universeBus?.animate()?.cancel()
        universeBus?.clearAnimation()
        universeBus?.visibility = View.GONE
        universeBus = null
        runCatching { universeBusPlayer?.stop(); universeBusPlayer?.release() }
        universeBusPlayer = null
        coverGlowAnimator?.cancel()
        coverGlowAnimator = null
        (this as? MainActivity)?.returnFromConverterScreen()
    }


    private fun tr(key: String): String {
        val translations = mapOf(
            "choose_format" to listOf("CHOISIR LE FORMAT", "CHOOSE FORMAT", "ELEGIR FORMATO", "ESCOLHER FORMATO", "FORMAT WÄHLEN"),
            "start_conversion" to listOf("▶  LANCER LA CONVERSION", "▶  START CONVERSION", "▶  INICIAR CONVERSIÓN", "▶  INICIAR CONVERSÃO", "▶  KONVERTIERUNG STARTEN"),
            "inner_exfat" to listOf("FFPFSC (interne : exFAT)", "FFPFSC (inner: exFAT)", "FFPFSC (interno: exFAT)", "FFPFSC (interno: exFAT)", "FFPFSC (intern: exFAT)"),
            "about_toast" to listOf("PS PKG Freedom Hub v2.2.0", "PS PKG Freedom Hub v2.2.0", "PS PKG Freedom Hub v2.2.0", "PS PKG Freedom Hub v2.2.0", "PS PKG Freedom Hub v2.2.0"),
            "source_file" to listOf("Fichier source", "Source file", "Archivo de origen", "Arquivo de origem", "Quelldatei"),
            "source_file_ready" to listOf("Fichier source prêt. Choisis le format de sortie.", "Source file ready. Choose an output format.", "Archivo de origen listo. Elige el formato de salida.", "Arquivo de origem pronto. Escolha o formato de saída.", "Quelldatei bereit. Ausgabeformat auswählen."),
            "source_folder" to listOf("Dossier source", "Source folder", "Carpeta de origen", "Pasta de origem", "Quellordner"),
            "err_work_dir" to listOf("Impossible de créer le dossier de travail.", "Could not create the work folder.", "No se pudo crear la carpeta de trabajo.", "Não foi possível criar a pasta de trabalho.", "Arbeitsordner konnte nicht erstellt werden."),
            "err_open_source_folder" to listOf("Android n'a pas pu ouvrir le dossier source.", "Android could not open the source folder.", "Android no pudo abrir la carpeta de origen.", "O Android não conseguiu abrir a pasta de origem.", "Android konnte den Quellordner nicht öffnen."),
            "err_empty_source" to listOf("Le dossier source est vide ou inaccessible.", "The source folder is empty or inaccessible.", "La carpeta de origen está vacía o no es accesible.", "A pasta de origem está vazia ou inacessível.", "Der Quellordner ist leer oder nicht zugänglich."),
            "err_read_source" to listOf("Impossible de lire le fichier source.", "Could not read the source file.", "No se pudo leer el archivo de origen.", "Não foi possível ler o arquivo de origem.", "Quelldatei konnte nicht gelesen werden."),
            "err_format" to listOf("Format de sortie non pris en charge.", "Unsupported output format.", "Formato de salida no compatible.", "Formato de saída não suportado.", "Nicht unterstütztes Ausgabeformat."),
            "err_invalid_output" to listOf("Le moteur n'a pas produit une sortie valide.", "The engine did not produce a valid output.", "El motor no generó una salida válida.", "O motor não produziu uma saída válida.", "Die Engine hat keine gültige Ausgabe erzeugt."),
            "err_open_destination" to listOf("Impossible d'ouvrir le dossier de destination.", "Could not open the destination folder.", "No se pudo abrir la carpeta de destino.", "Não foi possível abrir a pasta de destino.", "Zielordner konnte nicht geöffnet werden."),
            "err_destination_write" to listOf("Le dossier de destination n'est pas accessible en écriture.", "The destination folder is not writable.", "No se puede escribir en la carpeta de destino.", "A pasta de destino não permite gravação.", "Der Zielordner ist nicht beschreibbar."),
            "err_create_output_folder" to listOf("Impossible de créer le dossier de sortie.", "Could not create the output folder.", "No se pudo crear la carpeta de salida.", "Não foi possível criar a pasta de saída.", "Ausgabeordner konnte nicht erstellt werden."),
            "err_create_output_file" to listOf("Impossible de créer le fichier de sortie.", "Could not create the output file.", "No se pudo crear el archivo de salida.", "Não foi possível criar o arquivo de saída.", "Ausgabedatei konnte nicht erstellt werden."),
            "err_write_output" to listOf("Impossible d'écrire le résultat dans la destination.", "Could not write the result to the destination.", "No se pudo escribir el resultado en el destino.", "Não foi possível gravar o resultado no destino.", "Ergebnis konnte nicht im Ziel gespeichert werden."),
            "err_not_folder" to listOf("La source sélectionnée n'est pas un dossier.", "The selected source is not a folder.", "La fuente seleccionada no es una carpeta.", "A origem selecionada não é uma pasta.", "Die ausgewählte Quelle ist kein Ordner."),
            "err_temp_folder" to listOf("Impossible de créer le dossier temporaire.", "Could not create the temporary folder.", "No se pudo crear la carpeta temporal.", "Não foi possível criar a pasta temporária.", "Temporärer Ordner konnte nicht erstellt werden."),
            "err_read_output_folder" to listOf("Impossible de lire le dossier de sortie.", "Could not read the output folder.", "No se pudo leer la carpeta de salida.", "Não foi possível ler a pasta de saída.", "Ausgabeordner konnte nicht gelesen werden."),
            "converter" to listOf("CONVERTISSEUR", "CONVERTER", "CONVERTIDOR", "CONVERSOR", "KONVERTER"),
            "source" to listOf("1. SOURCE", "1. SOURCE", "1. ORIGEN", "1. ORIGEM", "1. QUELLE"),
            "choose_files" to listOf("CHOISIR LES FICHIERS", "CHOOSE FILES", "ELEGIR ARCHIVOS", "ESCOLHER ARQUIVOS", "DATEIEN AUSWÄHLEN"),
            "choose_folder" to listOf("📁  CHOISIR UN DOSSIER COMPLET", "📁  CHOOSE ENTIRE FOLDER", "📁  ELEGIR CARPETA COMPLETA", "📁  ESCOLHER UMA PASTA COMPLETA", "📁  GANZEN ORDNER WÄHLEN"),
            "no_source" to listOf("Aucune source sélectionnée", "No source selected", "Ninguna fuente seleccionada", "Nenhuma origem selecionada", "Keine Quelle ausgewählt"),
            "output_format" to listOf("2. FORMAT DE SORTIE", "2. OUTPUT FORMAT", "2. FORMATO DE SALIDA", "2. FORMATO DE SAÍDA", "2. AUSGABEFORMAT"),
            "destination" to listOf("3. DESTINATION", "3. DESTINATION", "3. DESTINO", "3. DESTINO", "3. ZIEL"),
            "choose_destination" to listOf("📂  CHOISIR LE DOSSIER DE DESTINATION", "📂  CHOOSE DESTINATION FOLDER", "📂  ELEGIR CARPETA DE DESTINO", "📂  ESCOLHER PASTA DE DESTINO", "📂  ZIELORDNER WÄHLEN"),
            "no_destination" to listOf("Aucun dossier de destination sélectionné", "No destination folder selected", "Ninguna carpeta de destino seleccionada", "Nenhuma pasta de destino selecionada", "Kein Zielordner ausgewählt"),
            "conversion" to listOf("4. CONVERSION", "4. CONVERSION", "4. CONVERSIÓN", "4. CONVERSÃO", "4. KONVERTIERUNG"),
            "auto_detect" to listOf("Le moteur détectera automatiquement le format de la source.", "The engine will automatically detect the source format.", "El motor detectará automáticamente el formato de origen.", "O motor detectará automaticamente o formato de origem.", "Die Engine erkennt das Quellformat automatisch."),
            "version" to listOf("Version du moteur : 0.7.0 • La source originale n'est jamais modifiée.", "Engine version: 0.7.0 • The original source is never modified.", "Versión del motor: 0.7.0 • La fuente original nunca se modifica.", "Versão do motor: 0.7.0 • A origem original nunca é modificada.", "Engine-Version: 0.7.0 • Die Originalquelle wird nie verändert."),
            "menu" to listOf("⚙️ MENU", "⚙️ MENU", "⚙️ MENÚ", "⚙️ MENU", "⚙️ MENÜ"),
            "menu_title" to listOf("⚙️ OPTIONS & MENU", "⚙️ OPTIONS & MENU", "⚙️ OPCIONES Y MENÚ", "⚙️ OPÇÕES E MENU", "⚙️ OPTIONEN & MENÜ"),
            "switch_split" to listOf("📂 Basculer en Mode Splitter", "📂 Switch to Splitter Mode", "📂 Cambiar al modo Splitter", "📂 Mudar para o modo Splitter", "📂 Zum Splitter-Modus wechseln"),
            "switch_merge" to listOf("🔗 Basculer en Mode Fusion", "🔗 Switch to Merger Mode", "🔗 Cambiar al modo Fusion", "🔗 Mudar para o modo Fusion", "🔗 Zum Fusion-Modus wechseln"),
            "menu_converter" to listOf("🔄 Convertisseur", "🔄 Converter", "🔄 Convertidor", "🔄 Conversor", "🔄 Konverter"),
            "menu_universe" to listOf("🎨 Changer d'Univers", "🎨 Change Universe", "🎨 Cambiar de universo", "🎨 Mudar de universo", "🎨 Universum wechseln"),
            "menu_language" to listOf("🌐 Changer la Langue / Language", "🌐 Change Language", "🌐 Cambiar idioma", "🌐 Mudar idioma", "🌐 Sprache ändern"),
            "menu_updates" to listOf("🔄 Vérifier les mises à jour", "🔄 Check for updates", "🔄 Buscar actualizaciones", "🔄 Verificar atualizações", "🔄 Nach Updates suchen"),
            "menu_bug" to listOf("🐞 Signaler un bug", "🐞 Report a bug", "🐞 Informar de un error", "🐞 Relatar um erro", "🐞 Fehler melden"),
            "menu_about" to listOf("ℹ️ À propos (v2.2.0)", "ℹ️ About (v2.2.0)", "ℹ️ Acerca de (v2.2.0)", "ℹ️ Sobre (v2.2.0)", "ℹ️ Über (v2.2.0)"),
            "busy" to listOf("⚠️ Traitement en cours !", "⚠️ Processing in progress!", "⚠️ ¡Proceso en curso!", "⚠️ Processamento em andamento!", "⚠️ Verarbeitung läuft!"),
            "already_converter" to listOf("Tu es déjà dans le convertisseur.", "You are already in the converter.", "Ya estás en el convertidor.", "Você já está no conversor.", "Du bist bereits im Konverter."),
            "language_saved" to listOf("Langue enregistrée.", "Language saved.", "Idioma guardado.", "Idioma salvo.", "Sprache gespeichert."),
            "choose_destination_first" to listOf("Sélectionne d’abord une source.", "Select a source first.", "Primero selecciona una fuente.", "Selecione uma origem primeiro.", "Wähle zuerst eine Quelle aus."),
            "select_source" to listOf("Sélectionne un fichier ou un dossier source.", "Select a source file or folder.", "Selecciona un archivo o carpeta de origen.", "Selecione um arquivo ou pasta de origem.", "Wähle eine Quelldatei oder einen Quellordner."),
            "select_destination" to listOf("Sélectionne un dossier de destination.", "Select a destination folder.", "Selecciona una carpeta de destino.", "Selecione uma pasta de destino.", "Wähle einen Zielordner."),
            "prepare_source" to listOf("Préparation de la source…", "Preparing source…", "Preparando el origen…", "Preparando a origem…", "Quelle wird vorbereitet…"),
            "converting" to listOf("Conversion en cours avec le moteur 0.7.0… Vérification complète activée.", "Engine 0.7.0 is converting the source… Full verification enabled.", "El motor 0.7.0 está convirtiendo el origen… Verificación completa activada.", "O motor 0.7.0 está convertendo a origem… Verificação completa ativada.", "Engine 0.7.0 konvertiert die Quelle… Vollständige Prüfung aktiviert."),
            "exporting" to listOf("Conversion terminée. Exportation du résultat…", "Conversion complete. Exporting result…", "Conversión terminada. Exportando el resultado…", "Conversão concluída. Exportando o resultado…", "Konvertierung abgeschlossen. Ergebnis wird exportiert…"),
            "success" to listOf("✓ Conversion et export terminés : ", "✓ Conversion and export complete: ", "✓ Conversión y exportación completadas: ", "✓ Conversão e exportação concluídas: ", "✓ Konvertierung und Export abgeschlossen: "),
            "success_toast" to listOf("Conversion terminée avec succès.", "Conversion completed successfully.", "Conversión completada correctamente.", "Conversão concluída com sucesso.", "Konvertierung erfolgreich abgeschlossen."),
            "failed" to listOf("Échec : ", "Failed: ", "Error: ", "Falha: ", "Fehler: "),
            "failed_toast" to listOf("La conversion a échoué.", "Conversion failed.", "La conversión ha fallado.", "Falha na conversão.", "Konvertierung fehlgeschlagen."),
            "choose_output_title" to listOf("FORMAT DE DESTINATION", "OUTPUT FORMAT", "FORMATO DE DESTINO", "FORMATO DE DESTINO", "AUSGABEFORMAT"),
            "choose_inner_title" to listOf("FORMAT INTERNE DU FFPFSC", "FFPFSC INNER FORMAT", "FORMATO INTERNO DE FFPFSC", "FORMATO INTERNO DO FFPFSC", "FFPFSC-INNENFORMAT"),
            "game_folder" to listOf("Dossier du jeu", "Game folder", "Carpeta del juego", "Pasta do jogo", "Spielordner"),
            "compressed_container" to listOf("FFPFSC (conteneur compressé)", "FFPFSC (compressed container)", "FFPFSC (contenedor comprimido)", "FFPFSC (contêiner compactado)", "FFPFSC (komprimierter Container)"),
            "pkg_debug" to listOf("PKG debug / FPKG", "Debug PKG / FPKG", "PKG de depuración / FPKG", "PKG de depuração / FPKG", "Debug-PKG / FPKG"),
            "cancel" to listOf("ANNULER", "CANCEL", "CANCELAR", "CANCELAR", "ABBRECHEN"),
            "modify_format" to listOf("Modifier le format : ", "Change format: ", "Modificar formato: ", "Alterar formato: ", "Format ändern: "),
            "file" to listOf("Fichier : ", "File: ", "Archivo: ", "Arquivo: ", "Datei: "),
            "folder" to listOf("Dossier complet : ", "Full folder: ", "Carpeta completa: ", "Pasta completa: ", "Vollständiger Ordner: "),
            "destination_prefix" to listOf("Destination : ", "Destination: ", "Destino: ", "Destino: ", "Ziel: "),
            "selected_folder" to listOf("Dossier sélectionné", "Selected folder", "Carpeta seleccionada", "Pasta selecionada", "Ausgewählter Ordner"),
            "source_ready_cover" to listOf("Source prête. Lecture de la jaquette…", "Source ready. Reading cover art…", "Fuente lista. Leyendo la portada…", "Origem pronta. Lendo a capa…", "Quelle bereit. Cover wird gelesen…"),
            "pkg_cover_found" to listOf("PKG sélectionné • jaquette détectée.", "PKG selected • cover art detected.", "PKG seleccionado • portada detectada.", "PKG selecionado • capa detectada.", "PKG ausgewählt • Cover gefunden."),
            "pkg_cover_missing" to listOf("PKG sélectionné • aucune jaquette intégrée trouvée.", "PKG selected • no embedded cover art found.", "PKG seleccionado • no se encontró portada integrada.", "PKG selecionado • nenhuma capa incorporada encontrada.", "PKG ausgewählt • kein eingebettetes Cover gefunden."),
            "dump_cover_search" to listOf("Recherche de la jaquette du dump…", "Searching for dump cover art…", "Buscando la portada del dump…", "Procurando a capa do dump…", "Suche nach Dump-Cover…"),
            "dump_cover_found" to listOf("Jaquette du dump détectée.", "Dump cover art detected.", "Portada del dump detectada.", "Capa do dump detectada.", "Dump-Cover gefunden."),
            "folder_cover_missing" to listOf("Dossier source prêt. Aucune jaquette trouvée.", "Source folder ready. No cover art found.", "Carpeta de origen lista. No se encontró portada.", "Pasta de origem pronta. Nenhuma capa encontrada.", "Quellordner bereit. Kein Cover gefunden."),
            "destination_ready" to listOf("Dossier de destination prêt.", "Destination folder ready.", "Carpeta de destino lista.", "Pasta de destino pronta.", "Zielordner bereit."),
            "stage_working" to listOf("Traitement en cours", "Processing", "Procesando", "Processando", "Verarbeitung läuft"),
            "stage_scan" to listOf("Analyse de la source", "Scanning source", "Analizando el origen", "Analisando a origem", "Quelle wird analysiert"),
            "stage_preflight" to listOf("Vérification préalable", "Preflight checks", "Comprobaciones previas", "Verificações preliminares", "Vorabprüfungen"),
            "stage_check" to listOf("Contrôle du contenu", "Checking contents", "Comprobando el contenido", "Verificando o conteúdo", "Inhalt wird geprüft"),
            "stage_plan" to listOf("Préparation du paquet", "Planning package", "Preparando el paquete", "Preparando o pacote", "Paket wird vorbereitet"),
            "stage_compress" to listOf("Compression", "Compressing", "Comprimiendo", "Comprimindo", "Komprimierung"),
            "stage_write" to listOf("Écriture du résultat", "Writing output", "Escribiendo el resultado", "Gravando o resultado", "Ausgabe wird geschrieben"),
            "stage_measure" to listOf("Mesure de l'image", "Measuring image", "Midiendo la imagen", "Medindo a imagem", "Image wird vermessen"),
            "stage_pack" to listOf("Empaquetage", "Packing", "Empaquetando", "Empacotando", "Paketierung"),
            "stage_verify" to listOf("Vérification complète", "Full verification", "Verificación completa", "Verificação completa", "Vollständige Prüfung"),
            "stage_finalize" to listOf("Finalisation", "Finalizing", "Finalizando", "Finalizando", "Abschluss"),
            "inner_label" to listOf("interne", "inner", "interno", "interno", "intern"),
            "err_read_named_file" to listOf("Lecture impossible : ", "Could not read: ", "No se pudo leer: ", "Não foi possível ler: ", "Lesen fehlgeschlagen: "),
            "err_create_named_folder" to listOf("Création impossible : ", "Could not create: ", "No se pudo crear: ", "Não foi possível criar: ", "Erstellen fehlgeschlagen: "),
            "err_create_named_file" to listOf("Création impossible : ", "Could not create: ", "No se pudo crear: ", "Não foi possível criar: ", "Erstellen fehlgeschlagen: "),
            "err_write_named_file" to listOf("Écriture impossible : ", "Could not write: ", "No se pudo escribir: ", "Não foi possível gravar: ", "Schreiben fehlgeschlagen: "),
            "universe_changed" to listOf("Univers modifié : ", "Universe changed: ", "Universo cambiado: ", "Universo alterado: ", "Universum geändert: ")
        )
        val index = when (currentLang) { "en" -> 1; "es" -> 2; "pt" -> 3; "de" -> 4; else -> 0 }
        return translations[key]?.get(index) ?: translations[key]?.firstOrNull() ?: key
    }

    private fun translateEngineStage(stage: String): String {
        val key = when (stage.trim().lowercase(Locale.ROOT)) {
            "scan" -> "stage_scan"
            "preflight" -> "stage_preflight"
            "check" -> "stage_check"
            "plan" -> "stage_plan"
            "compress" -> "stage_compress"
            "write" -> "stage_write"
            "measure" -> "stage_measure"
            "pack" -> "stage_pack"
            "verify" -> "stage_verify"
            "finalize" -> "stage_finalize"
            else -> "stage_working"
        }
        return tr(key)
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
            text = tr("converter") + " • " + when (currentTheme) { "FORTNITE" -> "FORTNITE"; "GOW" -> "GOD OF WAR"; else -> "CLASSIC" }
            textSize = 9f
            typeface = Typeface.MONOSPACE
            setTextColor(theme.secondary)
            setPadding(0, dp(2), 0, 0)
        })
        header.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        menuButton = customButton(tr("menu"), theme.menu.first, theme.menu.second, 0) { openMainMenu() }
        header.addView(menuButton, LinearLayout.LayoutParams(-2, -2))
        root.addView(header)

        addSection(root, tr("source"))
        val sourceCard = createCard(root)
        chooseFileButton = customButton(tr("choose_files"), theme.pick.first, theme.pick.second, 1) { pickFile() }
        sourceCard.addView(chooseFileButton, lp())
        chooseFolderButton = customButton(tr("choose_folder"), theme.folder.first, theme.folder.second, 2) { pickSourceFolder() }
        sourceCard.addView(chooseFolderButton, lp())
        sourceLabel = bodyText(tr("no_source"))
        sourceCard.addView(sourceLabel)
        val sourceDetailsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            setPadding(0, dp(8), 0, 0)
        }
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
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                cornerRadius = dp(9).toFloat()
            }
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        sourceCoverFrame.addView(sourceCover, FrameLayout.LayoutParams(dp(96), dp(96), Gravity.CENTER))
        sourceDetailsRow.addView(sourceCoverFrame, LinearLayout.LayoutParams(dp(102), dp(102)))
        sourceInfoLabel = bodyText("").apply {
            typeface = Typeface.MONOSPACE
            textSize = 10f
            setPadding(dp(10), 0, dp(4), 0)
        }
        sourceDetailsRow.addView(sourceInfoLabel, LinearLayout.LayoutParams(0, -2, 1f))
        removeSourceButton = TextView(this).apply {
            text = "🗑️"
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#334155"), Color.parseColor("#1E293B"))
            ).apply {
                cornerRadius = dp(9).toFloat()
                setStroke(dp(1), Color.parseColor(theme.border))
            }
            setPadding(dp(10), dp(8), dp(10), dp(8))
            setOnClickListener { clearSource() }
        }
        sourceDetailsRow.addView(removeSourceButton, LinearLayout.LayoutParams(dp(48), dp(48)))
        sourceCard.addView(sourceDetailsRow, lp())

        addSection(root, tr("output_format"))
        val formatCard = createCard(root)
        chooseFormatButton = customButton(tr("choose_format"), theme.output.first, theme.output.second, 2) { showFormatPicker() }
        formatCard.addView(chooseFormatButton, lp())
        formatLabel = bodyText(tr("inner_exfat"))
        formatCard.addView(formatLabel)

        addSection(root, tr("destination"))
        val destinationCard = createCard(root)
        chooseDestinationButton = customButton(tr("choose_destination"), theme.output.first, theme.output.second, 2) { pickDestination() }
        chooseDestinationButton.isEnabled = false
        chooseDestinationButton.alpha = 0.45f
        destinationCard.addView(chooseDestinationButton, lp())
        destinationLabel = bodyText(tr("no_destination"))
        destinationCard.addView(destinationLabel)

        addSection(root, tr("conversion"))
        val actionCard = createCard(root)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                progressTintList = ColorStateList.valueOf(theme.secondary)
            }
        }
        progress.max = 1000
        actionCard.addView(progress, lp())
        statusLabel = bodyText(tr("auto_detect"))
        actionCard.addView(statusLabel)
        startButton = customButton(tr("start_conversion"), theme.action.first, theme.action.second, 0) { startConversion() }
        actionCard.addView(startButton, lp())
        cancelConversionButton = TextView(this).apply {
            text = "✖  ${tr("cancel")}"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.parseColor(theme.cancel.first))
                cornerRadius = dp(7).toFloat()
                setStroke(dp(2), Color.parseColor(theme.cancel.second))
            }
            setPadding(dp(16), dp(14), dp(16), dp(14))
            visibility = View.GONE
            setOnClickListener { cancelConversion() }
        }
        actionCard.addView(cancelConversionButton, lp())

        root.addView(TextView(this).apply {
            text = tr("version")
            textSize = 10f
            setTextColor(theme.dim)
            setPadding(dp(2), dp(12), dp(2), dp(8))
        })
        setContentView(rootFrame)
    }


    private fun rebuildForUniverseChange() {
        // Détruire complètement les médias et animations de l'ancien univers.
        universeHandler.removeCallbacksAndMessages(null)
        coverGlowAnimator?.cancel()
        coverGlowAnimator = null
        universeBus?.animate()?.cancel()
        universeBus?.clearAnimation()
        universeBus?.visibility = View.GONE
        runCatching { universeVideo?.stopPlayback() }
        universeVideo = null
        runCatching { universeBusPlayer?.stop(); universeBusPlayer?.release() }
        universeBusPlayer = null
        universeBus = null
        buildScreen()
        sourceLabel.text = when {
            sourceUri == null -> tr("no_source")
            sourceIsDirectory -> tr("folder") + sourceName
            else -> tr("file") + sourceName
        }
        destinationLabel.text = if (destinationUri == null) tr("no_destination")
            else tr("destination_prefix") + (DocumentFile.fromTreeUri(this, destinationUri!!)?.name ?: tr("selected_folder"))
        chooseDestinationButton.isEnabled = sourceUri != null
        chooseDestinationButton.alpha = if (sourceUri != null) 1f else 0.45f
        updateFormatLabel()
        sourceCoverBitmap?.let {
            sourceCover.setImageBitmap(it)
            sourceCoverFrame.visibility = View.VISIBLE
            startCoverGlow()
        } ?: run { sourceCoverFrame.visibility = View.GONE }
        updateSourceDetails()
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
        if (converterScreenVisible) {
            getSharedPreferences("pkg_prefs", MODE_PRIVATE).edit().putBoolean("converter_active", true).apply()
            (this as? MainActivity)?.setConverterScreenMediaVisible(true)
            scheduleUniverseBus()
        }
    }

    override fun onStop() {
        if (converterScreenVisible) {
            getSharedPreferences("pkg_prefs", MODE_PRIVATE).edit().putBoolean("converter_active", false).apply()
            universeHandler.removeCallbacksAndMessages(null)
            coverGlowAnimator?.cancel()
            coverGlowAnimator = null
            universeBus?.animate()?.cancel()
            universeBus?.clearAnimation()
            universeBus?.visibility = View.GONE
            runCatching { universeBusPlayer?.stop(); universeBusPlayer?.release() }
            universeBusPlayer = null
        }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (converterScreenVisible && universeVideo != null) universeVideo?.start()
        if (converterScreenVisible && ::sourceCoverFrame.isInitialized && sourceCoverFrame.visibility == View.VISIBLE) startCoverGlow()
    }

    override fun onPause() {
        if (converterScreenVisible) universeVideo?.pause()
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
        if (busy) { toast(tr("busy")); return }
        val prefs = getSharedPreferences("pkg_prefs", MODE_PRIVATE)
        val mode = if (prefs.getString("app_mode", "MERGE") == "SPLIT") "SPLIT" else "MERGE"
        HubSharedMenu.show(
            activity = this,
            cardColor = theme.card,
            borderColor = theme.border,
            primaryColor = theme.primary,
            labels = HubSharedMenu.Labels(
                title = tr("menu_title"),
                mode = if (mode == "MERGE") tr("switch_split") else tr("switch_merge"),
                converter = tr("menu_converter"),
                universe = tr("menu_universe"),
                language = tr("menu_language"),
                updates = tr("menu_updates"),
                bug = tr("menu_bug"),
                about = tr("menu_about")
            ),
            includeUniverse = BuildConfig.FLAVOR != "lite",
            onMode = {
                val next = if (mode == "MERGE") "SPLIT" else "MERGE"
                prefs.edit().putString("app_mode", next).apply()
                hideConverterScreen()
            },
            onConverter = { toast(tr("already_converter")) },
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
            onAbout = { toast(tr("about_toast")) }
        )
    }

    private fun showConverterUniversePicker() {
        HubSharedMenu.showUniversePicker(
            activity = this,
            cardColor = theme.card,
            borderColor = theme.border,
            primaryColor = theme.primary,
            currentTheme = currentTheme,
            currentLanguage = currentLang
        ) { selected ->
            if (selected != currentTheme) {
                currentTheme = selected
                getSharedPreferences("pkg_prefs", MODE_PRIVATE).edit().putString("theme", selected).apply()
                (this as? MainActivity)?.applyThemeFromConverterInSameActivity(selected)
                theme = resolveTheme(selected)
                rebuildForUniverseChange()
                toast(tr("universe_changed") + selected)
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
            currentLang = selected
            rebuildForUniverseChange()
            toast(tr("language_saved"))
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
            if (busy) { toast(tr("busy")); return@setOnClickListener }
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

                // Parcourt le PKG entier, sans limite de taille ni troncature.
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
        panel.addView(customButton(tr("cancel"), theme.cancel.first, theme.cancel.second) { dialog.dismiss() }, lp())
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
    }

    private fun showFormatPicker() {
        val labels = listOf(tr("game_folder"), "exFAT", "FFPKG", "FFPFS", tr("compressed_container"), tr("pkg_debug"))
        val values = listOf("folder", "exfat", "ffpkg", "ffpfs", "ffpfsc", "pkg")
        showThemedChoice(tr("choose_output_title"), labels, values.indexOf(targetFormat)) { index ->
            if (values[index] == "ffpfsc") {
                val innerLabels = listOf("exFAT", "FFPKG", "FFPFS")
                val innerValues = listOf("exfat", "ffpkg", "ffpfs")
                showThemedChoice(tr("choose_inner_title"), innerLabels, innerValues.indexOf(innerFormat)) { innerIndex ->
                    innerFormat = innerValues[innerIndex]
                    targetFormat = "ffpfsc"
                    updateFormatLabel()
                }
            } else {
                targetFormat = values[index]
                updateFormatLabel()
            }
        }
    }

    private fun updateFormatLabel() {
        val label = when (targetFormat) {
            "folder" -> tr("game_folder")
            "exfat" -> "exFAT"
            "ffpkg" -> "FFPKG"
            "ffpfs" -> "FFPFS"
            "ffpfsc" -> "FFPFSC (${tr("inner_label")}: $innerFormat)"
            "pkg" -> tr("pkg_debug")
            else -> targetFormat
        }
        formatLabel.text = label
        (chooseFormatButton as? View)?.contentDescription = tr("modify_format") + label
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
        if (sourceUri == null) { statusLabel.text = tr("choose_destination_first"); return }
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
                destinationLabel.text = tr("no_destination")
                sourceIsDirectory = false
                runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                sourceName = displayName(uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: tr("source_file")
                selectedSourceIsPkg = sourceName.endsWith(".pkg", true)
                sourceLabel.text = tr("file") + sourceName
                updateSourceDetails()
                chooseDestinationButton.isEnabled = true
                chooseDestinationButton.alpha = 1f
                sourceCoverBitmap = null
                sourceCover.setImageDrawable(null)
                sourceCoverFrame.visibility = View.GONE
                if (selectedSourceIsPkg) {
                    statusLabel.text = tr("source_ready_cover")
                    worker.execute {
                        val bitmap = extractPkgIcon(uri)
                        runOnUiThread {
                            if (sourceUri == uri && bitmap != null) {
                                sourceCoverBitmap = bitmap
                                sourceCover.setImageBitmap(bitmap)
                                sourceCoverFrame.visibility = View.VISIBLE
                                startCoverGlow()
                                updateSourceDetails()
                                statusLabel.text = tr("pkg_cover_found")
                            } else if (sourceUri == uri) {
                                sourceCoverFrame.visibility = View.GONE
                                updateSourceDetails()
                                statusLabel.text = tr("pkg_cover_missing")
                            }
                        }
                    }
                } else {
                    statusLabel.text = tr("source_file_ready")
                }
            }
            REQUEST_SOURCE_FOLDER -> {
                sourceUri = uri
                destinationUri = null
                destinationLabel.text = tr("no_destination")
                sourceIsDirectory = true
                runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                sourceName = DocumentFile.fromTreeUri(this, uri)?.name ?: tr("source_folder")
                selectedSourceIsPkg = false
                sourceCoverFrame.visibility = View.GONE
                sourceCoverBitmap = null
                sourceCover.setImageDrawable(null)
                sourceLabel.text = tr("folder") + sourceName
                updateSourceDetails()
                chooseDestinationButton.isEnabled = true
                chooseDestinationButton.alpha = 1f
                statusLabel.text = tr("dump_cover_search")
                worker.execute {
                    val bitmap = findFolderCover(uri)
                    runOnUiThread {
                        if (sourceUri == uri && bitmap != null) {
                            sourceCoverBitmap = bitmap
                            sourceCover.setImageBitmap(bitmap)
                            sourceCoverFrame.visibility = View.VISIBLE
                            startCoverGlow()
                            updateSourceDetails()
                            statusLabel.text = tr("dump_cover_found")
                        } else if (sourceUri == uri) {
                            sourceCoverFrame.visibility = View.GONE
                            updateSourceDetails()
                            statusLabel.text = tr("folder_cover_missing")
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
                destinationLabel.text = tr("destination_prefix") + (DocumentFile.fromTreeUri(this, uri)?.name ?: tr("selected_folder"))
                statusLabel.text = tr("destination_ready")
            }
        }
    }


    private data class ConverterPkgInfo(val platform: String, val contentId: String, val region: String, val valid: Boolean)

    private fun inspectConverterPkg(uri: Uri): ConverterPkgInfo {
        return try {
            val data = ByteArray(4 * 1024 * 1024)
            var count = 0
            contentResolver.openInputStream(uri)?.use { input ->
                while (count < data.size) {
                    val n = input.read(data, count, data.size - count)
                    if (n < 0) break
                    if (n > 0) count += n
                }
            } ?: throw IllegalStateException("Lecture impossible")
            if (count < 128) return ConverterPkgInfo("Inconnu", "", "Inconnue", false)
            val magic = data[0] == 0x7F.toByte() && (
                (data[1] == 'P'.code.toByte() && data[2] == 'K'.code.toByte() && data[3] == 'G'.code.toByte()) ||
                (data[1] == 'C'.code.toByte() && data[2] == 'N'.code.toByte() && data[3] == 'T'.code.toByte()) ||
                (data[1] == 'F'.code.toByte() && data[2] == 'I'.code.toByte() && data[3] == 'H'.code.toByte())
            )
            val raw = String(data, 0, count, Charsets.ISO_8859_1)
            val idPattern = Regex("""(?:CUSA|PPSA|LAPY|BLES|BLUS|BLJM|BLAS|BCES|BCUS|NPEA|NPEB|NPEJ|NPJA|NPUB|NPUA)\d{5}""", RegexOption.IGNORE_CASE)
            val cid = idPattern.find(raw)?.value?.uppercase(Locale.ROOT).orEmpty()
            val platform = when {
                cid.startsWith("PPSA") -> "PS5"
                cid.startsWith("CUSA") || cid.startsWith("LAPY") -> "PS4"
                cid.isNotEmpty() -> "PS3"
                else -> "Inconnue"
            }
            val prefix = Regex("""([A-Z]{2}\d{4})-(?:CUSA|PPSA|LAPY|BLES|BLUS|BLJM|BLAS|BCES|BCUS|NPEA|NPEB|NPEJ|NPJA|NPUB|NPUA)\d{5}""", RegexOption.IGNORE_CASE)
                .find(raw)?.groupValues?.getOrNull(1)?.take(2)?.uppercase(Locale.ROOT)
            val region = when (prefix) {
                "EP", "BP" -> "Europe"
                "UP", "HP" -> "États-Unis"
                "JP", "AP" -> "Japon / Asie"
                else -> "Inconnue"
            }
            ConverterPkgInfo(platform, cid, region, magic)
        } catch (_: Exception) {
            ConverterPkgInfo("Inconnue", "", "Inconnue", false)
        }
    }

    private fun updateSourceDetails() {
        if (!::sourceInfoLabel.isInitialized) return
        val selected = sourceUri
        val row = sourceInfoLabel.parent as? LinearLayout
        if (selected == null) { row?.visibility = View.GONE; return }
        val details = if (sourceIsDirectory) {
            val id = Regex("""(?:CUSA|PPSA|LAPY|BLES|BLUS|BLJM|BLAS|BCES|BCUS|NPEA|NPEB|NPEJ|NPJA|NPUB|NPUA)\d{5}""", RegexOption.IGNORE_CASE)
                .find(sourceName)?.value?.uppercase(Locale.ROOT).orEmpty()
            val platform = when {
                id.startsWith("PPSA") -> "PS5"
                id.startsWith("CUSA") || id.startsWith("LAPY") -> "PS4"
                id.isNotEmpty() -> "PS3"
                else -> "DUMP"
            }
            buildString {
                append("► ").append(platform).append(" • DUMP")
                if (id.isNotEmpty()) append("\n• ID: ").append(id)
                append("\n• REGION: —")
            }
        } else if (selectedSourceIsPkg) {
            val info = inspectConverterPkg(selected)
            if (info.valid) buildString {
                append("► PKG ").append(info.platform).append(" DETECTED")
                if (info.contentId.isNotEmpty()) append("\n• CID: ").append(info.contentId)
                append("\n• REGION: ").append(info.region)
                val pkgSize = runCatching { DocumentFile.fromSingleUri(this@ConverterActivity, selected)?.length() ?: 0L }.getOrDefault(0L)
                if (pkgSize > 0L) append("\n• SIZE: ").append(fmt(pkgSize))
            } else "► PKG • EN-TÊTE NON RECONNU"
        } else "► FICHIER SOURCE\n• " + sourceName
        sourceInfoLabel.text = details
        row?.visibility = View.VISIBLE
    }

    private fun clearSource() {
        if (busy) {
            Toast.makeText(this, tr("busy"), Toast.LENGTH_SHORT).show()
            return
        }
        sourceUri = null
        destinationUri = null
        sourceName = ""
        sourceIsDirectory = false
        selectedSourceIsPkg = false
        sourceCoverBitmap = null
        sourceCover.setImageDrawable(null)
        sourceCoverFrame.visibility = View.GONE
        sourceLabel.text = tr("no_source")
        destinationLabel.text = tr("no_destination")
        chooseDestinationButton.isEnabled = false
        chooseDestinationButton.alpha = 0.45f
        statusLabel.text = tr("auto_detect")
        updateSourceDetails()
        coverGlowAnimator?.cancel()
        coverGlowAnimator = null
    }

    private fun startConversion() {
        val selectedSource = sourceUri
        val selectedDestination = destinationUri
        if (selectedSource == null) {
            statusLabel.text = tr("select_source")
            return
        }
        if (selectedDestination == null) {
            statusLabel.text = tr("select_destination")
            return
        }

        busy = true
        cancelRequested = false
        cancelConversionButton.visibility = View.VISIBLE
        cancelConversionButton.isEnabled = true
        cancelConversionButton.alpha = 1f
        setControlsEnabled(false)
        progress.visibility = View.VISIBLE
        progress.progress = 0
        progress.isIndeterminate = true
        statusLabel.text = tr("prepare_source")
        (this as? MainActivity)?.updateConverterProgressNotification(tr("prepare_source"), 0)

        worker.execute {
            var stagedSource: File? = null
            var generatedOutput: File? = null
            var directSourcePfd: ParcelFileDescriptor? = null
            val directTreePfds = ArrayList<ParcelFileDescriptor>()
            var directOutputPfd: ParcelFileDescriptor? = null
            var directTargetFile: DocumentFile? = null
            var directTargetPath: String? = null
            var directOutputCommitted = false
            try {
                checkConversionCancelled()
                val stamp = System.currentTimeMillis()
                val extensionOut = when (targetFormat) {
                    "folder" -> ""
                    "exfat" -> ".exfat"
                    "ffpkg" -> ".ffpkg"
                    "ffpfs" -> ".ffpfs"
                    "ffpfsc" -> ".ffpfsc"
                    "pkg" -> ".pkg"
                    else -> error(tr("err_format"))
                }
                val baseName = (if (sourceIsDirectory) sourceName else sourceName.substringBeforeLast('.', sourceName))
                    .ifBlank { "dump-converti" }.replace(Regex("[^A-Za-z0-9._ -]"), "_")
                val outputName = if (targetFormat == "folder") baseName else baseName + extensionOut
                val destinationRoot = DocumentFile.fromTreeUri(this, selectedDestination)
                    ?: error(tr("err_open_destination"))
                if (!destinationRoot.isDirectory || !destinationRoot.canWrite()) error(tr("err_destination_write"))

                // Toutes les sources sont lues directement depuis SAF : aucun dump complet
                // n'est recopié dans le stockage privé. La sortie dossier reste temporaire
                // jusqu'à ce que le moteur sache écrire un arbre directement via SAF.
                val directFileMode = !sourceIsDirectory
                val directTreeSourceMode = sourceIsDirectory
                val directOutputMode = targetFormat != "folder"
                val sourcePath: String
                val outputPath: String
                if (directFileMode) {
                    directSourcePfd = contentResolver.openFileDescriptor(selectedSource, "r")
                        ?: error(tr("err_read_source"))
                    sourcePath = "/proc/self/fd/${directSourcePfd!!.fd}"
                    if (directOutputMode) {
                        directTargetFile = destinationRoot.createFile("application/octet-stream", uniqueName(destinationRoot, outputName))
                            ?: error(tr("err_create_output_file"))
                        directOutputPfd = contentResolver.openFileDescriptor(directTargetFile!!.uri, "rwt")
                            ?: error(tr("err_write_output"))
                        directTargetPath = "/proc/self/fd/${directOutputPfd!!.fd}"
                        outputPath = directTargetPath!!
                    } else {
                        generatedOutput = File(getExternalFilesDir("converter-work") ?: cacheDir, "output-$stamp")
                        outputPath = generatedOutput!!.absolutePath
                    }
                } else if (directTreeSourceMode) {
                    val workRoot = File(cacheDir, "converter-links-$stamp")
                    if (!workRoot.mkdirs()) error(tr("err_work_dir"))
                    stagedSource = workRoot
                    val tree = DocumentFile.fromTreeUri(this, selectedSource)
                        ?: error(tr("err_open_source_folder"))
                    createDescriptorTree(tree, workRoot, directTreePfds)
                    if (workRoot.listFiles().isNullOrEmpty()) error(tr("err_empty_source"))
                    if (directOutputMode) {
                        directTargetFile = destinationRoot.createFile("application/octet-stream", uniqueName(destinationRoot, outputName))
                            ?: error(tr("err_create_output_file"))
                        directOutputPfd = contentResolver.openFileDescriptor(directTargetFile!!.uri, "rwt")
                            ?: error(tr("err_write_output"))
                        outputPath = "/proc/self/fd/${directOutputPfd!!.fd}"
                    } else {
                        generatedOutput = File(getExternalFilesDir("converter-work") ?: cacheDir, "output-$stamp")
                        outputPath = generatedOutput!!.absolutePath
                    }
                    sourcePath = workRoot.absolutePath
                } else {
                    val sourceBytes = estimateSourceBytes(selectedSource, sourceIsDirectory)
                    val required = if (sourceBytes > 0L) sourceBytes.coerceAtMost((Long.MAX_VALUE - 512L * 1024L * 1024L) / 3L) * 3L + 512L * 1024L * 1024L else 0L
                    val workDirs = getExternalFilesDirs("converter-work").filterNotNull()
                    val removable = workDirs.drop(1).maxByOrNull { runCatching { StatFs(it.absolutePath).availableBytes }.getOrDefault(0L) }
                    val primary = workDirs.firstOrNull()
                    val candidates = listOfNotNull(removable, primary)
                    val workDir = candidates.firstOrNull { required == 0L || runCatching { StatFs(it.absolutePath).availableBytes >= required }.getOrDefault(false) }
                        ?: candidates.maxByOrNull { runCatching { StatFs(it.absolutePath).availableBytes }.getOrDefault(0L) }
                        ?: File(cacheDir, "converter-work")
                    val available = runCatching { StatFs(workDir.absolutePath).availableBytes }.getOrDefault(0L)
                    if (required > 0L && available < required) error("Espace insuffisant : environ ${fmt(required)} libres nécessaires, ${fmt(available)} disponibles.")
                    if (!workDir.exists() && !workDir.mkdirs()) error(tr("err_work_dir"))
                    val extension = sourceName.substringAfterLast('.', "bin").lowercase(Locale.ROOT)
                        .takeIf { !sourceIsDirectory && it.matches(Regex("[a-z0-9]{1,8}")) } ?: "bin"
                    stagedSource = if (sourceIsDirectory) File(workDir, "source-$stamp") else File(workDir, "source-$stamp.$extension")
                    if (sourceIsDirectory) {
                        val tree = DocumentFile.fromTreeUri(this, selectedSource) ?: error(tr("err_open_source_folder"))
                        copyDocumentTree(tree, stagedSource!!)
                        if (stagedSource!!.listFiles().isNullOrEmpty()) error(tr("err_empty_source"))
                    } else {
                        contentResolver.openInputStream(selectedSource)?.use { input ->
                            FileOutputStream(stagedSource!!).buffered(1024 * 1024).use { output -> copyCancellable(input, output) }
                        } ?: error(tr("err_read_source"))
                    }
                    generatedOutput = if (targetFormat == "folder") File(workDir, "output-$stamp") else File(workDir, "output-$stamp$extensionOut")
                    sourcePath = stagedSource!!.absolutePath
                    outputPath = generatedOutput!!.absolutePath
                }

                runOnUiThread {
                    statusLabel.text = tr("converting")
                    (this as? MainActivity)?.updateConverterProgressNotification(tr("converting"), 0)
                }
                checkConversionCancelled()
                val result = NativeEngine.convert(
                    sourcePath,
                    outputPath,
                    targetFormat,
                    innerFormat,
                    "",
                    object : NativeProgressCallback {
                        override fun onProgress(stage: String, done: Long, total: Long) {
                            val translatedStage = translateEngineStage(stage)
                            val pct = if (total > 0L) (done.toDouble() * 100.0 / total.toDouble()).toInt().coerceIn(0, 100) else 0
                            runOnUiThread {
                                statusLabel.text = if (total > 0L) translatedStage + " : " + fmt(done) + " / " + fmt(total) + " (" + pct + "%)" else translatedStage
                                progress.isIndeterminate = total <= 0L
                                if (total > 0L) progress.progress = ((done.toDouble() / total.toDouble()) * 1000.0).toInt().coerceIn(0, 1000)
                                val now = System.currentTimeMillis()
                                if (now - lastConverterNotifTime >= 2000L || pct == 100) {
                                    lastConverterNotifTime = now
                                    (this@ConverterActivity as? MainActivity)?.updateConverterProgressNotification(translatedStage, pct)
                                }
                            }
                        }
                    }
                )
                if (cancelRequested || result.contains("cancelled", ignoreCase = true)) throw InterruptedException("Conversion annulée")
                if (result.startsWith("ERROR:")) error(result.removePrefix("ERROR:").trim())
                val valid = if (directOutputMode) (directTargetFile?.length() ?: 0L) > 0L
                    else if (targetFormat == "folder") generatedOutput!!.isDirectory
                    else generatedOutput!!.isFile && generatedOutput!!.length() > 0L
                if (!valid) error(tr("err_invalid_output"))
                if (directOutputMode) directOutputCommitted = true

                runOnUiThread {
                    statusLabel.text = tr("exporting")
                    (this@ConverterActivity as? MainActivity)?.updateConverterProgressNotification(tr("exporting"), 99)
                }
                if (!directOutputMode) {
                    if (targetFormat == "folder") {
                        val targetFolder = destinationRoot.createDirectory(uniqueName(destinationRoot, outputName))
                            ?: error(tr("err_create_output_folder"))
                        try { copyLocalTreeToDocument(generatedOutput!!, targetFolder) }
                        catch (error: Exception) { runCatching { targetFolder.delete() }; throw error }
                    } else {
                        val targetFile = destinationRoot.createFile("application/octet-stream", uniqueName(destinationRoot, outputName))
                            ?: error(tr("err_create_output_file"))
                        try {
                            contentResolver.openOutputStream(targetFile.uri, "w")?.use { output ->
                                FileInputStream(generatedOutput!!).use { input -> copyCancellable(input, output) }
                            } ?: error(tr("err_write_output"))
                        } catch (error: Exception) { runCatching { targetFile.delete() }; throw error }
                    }
                }

                checkConversionCancelled()
                runOnUiThread {
                    statusLabel.text = tr("success") + outputName
                    (this as? MainActivity)?.showConverterResultNotification(true, tr("success") + outputName)
                    Toast.makeText(this, tr("success_toast"), Toast.LENGTH_LONG).show()
                }
            } catch (error: Exception) {
                val cancelled = cancelRequested || error is InterruptedException
                runOnUiThread {
                    statusLabel.text = if (cancelled) "Conversion annulée. Les fichiers temporaires sont supprimés." else tr("failed") + (error.message ?: error.javaClass.simpleName)
                    (this as? MainActivity)?.showConverterResultNotification(false, statusLabel.text.toString())
                    if (!cancelled) Toast.makeText(this, tr("failed_toast"), Toast.LENGTH_LONG).show()
                }
            } finally {
                runCatching { directSourcePfd?.close() }
                directTreePfds.forEach { runCatching { it.close() } }
                runCatching { directOutputPfd?.close() }
                if (directOutputMode && !directOutputCommitted) runCatching { directTargetFile?.delete() }
                stagedSource?.let { deleteRecursivelyQuietly(it) }
                generatedOutput?.let { deleteRecursivelyQuietly(it) }
                runOnUiThread {
                    progress.visibility = View.GONE
                    busy = false
                    cancelRequested = false
                    cancelConversionButton.visibility = View.GONE
                    setControlsEnabled(true)
                }
            }
        }
    }

    /**
     * Construit une arborescence légère de liens vers les descripteurs SAF.
     * Aucun contenu de fichier n'est recopié dans le stockage privé.
     */
    private fun createDescriptorTree(
        source: DocumentFile,
        target: File,
        openDescriptors: MutableList<ParcelFileDescriptor>
    ) {
        checkConversionCancelled()
        if (!source.isDirectory) error(tr("err_not_folder"))
        if (!target.mkdirs() && !target.isDirectory) error(tr("err_temp_folder"))
        for (child in source.listFiles()) {
            checkConversionCancelled()
            val rawName = child.name ?: continue
            val safeName = File(rawName).name
            if (safeName.isBlank() || safeName == "." || safeName == "..") continue
            val output = File(target, safeName)
            if (child.isDirectory) {
                createDescriptorTree(child, output, openDescriptors)
            } else {
                if (openDescriptors.size >= 384) {
                    error("Ce dump contient trop de fichiers pour une lecture directe Android (limite actuelle : 384). Aucun fichier n'a été copié.")
                }
                val descriptor = contentResolver.openFileDescriptor(child.uri, "r")
                    ?: error(tr("err_read_named_file") + rawName)
                try {
                    val fdPath = "/proc/self/fd/${descriptor.fd}"
                    android.system.Os.symlink(fdPath, output.absolutePath)
                    openDescriptors.add(descriptor)
                } catch (error: Exception) {
                    runCatching { descriptor.close() }
                    throw error
                }
            }
        }
    }

    private fun copyDocumentTree(source: DocumentFile, target: File) {
        checkConversionCancelled()
        if (!source.isDirectory) error(tr("err_not_folder"))
        if (!target.mkdirs() && !target.isDirectory) error(tr("err_temp_folder"))
        for (child in source.listFiles()) {
            checkConversionCancelled()
            val name = child.name ?: continue
            val output = File(target, File(name).name)
            if (child.isDirectory) copyDocumentTree(child, output)
            else contentResolver.openInputStream(child.uri)?.use { input ->
                FileOutputStream(output).buffered(1024 * 1024).use { stream -> copyCancellable(input, stream) }
            } ?: error(tr("err_read_named_file") + name)
        }
    }

    private fun copyCancellable(input: java.io.InputStream, output: java.io.OutputStream) {
        val buffer = ByteArray(1024 * 1024)
        while (true) {
            checkConversionCancelled()
            val count = input.read(buffer)
            if (count < 0) break
            output.write(buffer, 0, count)
        }
        output.flush()
    }

    private fun checkConversionCancelled() {
        if (cancelRequested || Thread.currentThread().isInterrupted) throw InterruptedException("Conversion annulée")
    }

    private fun estimateSourceBytes(uri: Uri, directory: Boolean): Long = runCatching {
        if (!directory) DocumentFile.fromSingleUri(this, uri)?.length()?.coerceAtLeast(0L) ?: 0L
        else {
            fun sum(node: DocumentFile): Long {
                if (!node.isDirectory) return node.length().coerceAtLeast(0L)
                return node.listFiles().sumOf { sum(it) }
            }
            sum(DocumentFile.fromTreeUri(this, uri) ?: return@runCatching 0L)
        }
    }.getOrDefault(0L)

    private fun cancelConversion() {
        if (!busy || cancelRequested) return
        cancelRequested = true
        cancelConversionButton.isEnabled = false
        cancelConversionButton.alpha = 0.55f
        statusLabel.text = "Annulation en cours…"
        (this as? MainActivity)?.updateConverterProgressNotification("Annulation en cours…", 0)
        runCatching { NativeEngine.cancel() }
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
        checkConversionCancelled()
        val children = source.listFiles() ?: error(tr("err_read_output_folder"))
        for (child in children) {
            checkConversionCancelled()
            if (child.isDirectory) {
                val dir = target.createDirectory(child.name ?: "dossier") ?: error(tr("err_create_named_folder") + (child.name ?: "dossier"))
                copyLocalTreeToDocument(child, dir)
            } else {
                val file = target.createFile("application/octet-stream", child.name ?: "fichier.bin")
                    ?: error(tr("err_create_named_file") + (child.name ?: "fichier.bin"))
                contentResolver.openOutputStream(file.uri, "w")?.use { output ->
                    FileInputStream(child).use { input -> copyCancellable(input, output) }
                } ?: error(tr("err_write_named_file") + (child.name ?: "fichier.bin"))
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

    private fun displayName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private fun cleanupStaleConverterFiles() {
        // Nettoie les restes d'une conversion interrompue par Android ou par un arrêt forcé.
        runCatching { getExternalFilesDirs("converter-work").filterNotNull().forEach { it.deleteRecursively() } }
        runCatching { File(cacheDir, "converter-work").deleteRecursively() }
    }

    private fun deleteRecursivelyQuietly(file: File) { runCatching { file.deleteRecursively() } }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (busy) {
            cancelConversion()
            return
        }
        if (converterScreenVisible) {
            hideConverterScreen()
            return
        }
        super.onBackPressed()
    }

    private fun setControlsEnabled(enabled: Boolean) {
        listOf(chooseFileButton, chooseFolderButton, chooseFormatButton, startButton, menuButton)
            .forEach { it.isEnabled = enabled }
        if (::cancelConversionButton.isInitialized) {
            cancelConversionButton.isEnabled = busy && !cancelRequested
            cancelConversionButton.alpha = if (busy && !cancelRequested) 1f else 0.55f
        }
        chooseDestinationButton.isEnabled = enabled && sourceUri != null
        listOf(chooseFileButton, chooseFolderButton, chooseFormatButton, startButton, menuButton)
            .forEach { view -> view.alpha = if (enabled) 1f else 0.5f }
        chooseDestinationButton.alpha = if (enabled && sourceUri != null) 1f else 0.45f
    }

    private fun lp() = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(3) }
    private fun lpCard() = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        // Le traitement reste actif si l'écran disparaît, comme Fusion et Splitter.
        converterScreenVisible = false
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
