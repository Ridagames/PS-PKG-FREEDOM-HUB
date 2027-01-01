package com.venice.pkgmerger

import android.Manifest
import android.annotation.SuppressLint
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.util.Base64
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import java.lang.ref.WeakReference
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.Random
import java.util.concurrent.Executors

class AspectRatioVideoView(context: Context) : VideoView(context) {
    private var videoWidth = 0
    private var videoHeight = 0

    fun setVideoSize(width: Int, height: Int) {
        videoWidth = width
        videoHeight = height
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = getDefaultSize(videoWidth, widthMeasureSpec)
        val height = getDefaultSize(videoHeight, heightMeasureSpec)
        
        if (videoWidth > 0 && videoHeight > 0) {
            if (videoWidth * height < width * videoHeight) {
                setMeasuredDimension(width, width * videoHeight / videoWidth)
            } else {
                setMeasuredDimension(height * videoWidth / videoHeight, height)
            }
        } else {
            setMeasuredDimension(width, height)
        }
    }
}

class MainActivity : PkgInspectorHost() {

    private val uris = ArrayList<Uri>()
    private val names = ArrayList<String>()
    private val sizes = ArrayList<Long>()

    private var output: Uri? = null
    private var reversed = false
    private var lastHash: String? = null
    private var appMode = "MERGE"
    private var currentTheme = "CLASSIC"
    private var currentLang = "fr"
    private var returnToConverterAfterAction = false
    private var returnToInspectorAfterAction = false

    private var bgVideoView: AspectRatioVideoView? = null
    private var themeVideoResumePositionMs = 0
    private var themeMusicResumePositionMs = 0
    private var musicPlayer: MediaPlayer? = null
    private var clickPlayer: MediaPlayer? = null
    private var fnBusPlayer: MediaPlayer? = null

    private var busImageView: ImageView? = null
    private var rewardChestView: ImageView? = null

    private val busHandler = Handler(Looper.getMainLooper())
    private val random = Random()
    @Volatile private var busRunActive = false

    private val NOTIF_ID_PROGRESS = 101
    private val NOTIF_ID_RESULT = 102

    @Volatile private var processing = false
    @Volatile private var cancelled = false
    private val ui = Handler(Looper.getMainLooper())
    private var lastNotifTime = 0.toLong()

    private lateinit var prefs: SharedPreferences
    private lateinit var rootFrameLayout: FrameLayout
    private var hubScreenHost: FrameLayout? = null
    private lateinit var rootLayout: ScrollView
    private lateinit var mainCol: LinearLayout
    private lateinit var listContainer: LinearLayout
    private lateinit var checkView: TextView
    private lateinit var outView: TextView
    private lateinit var statusView: TextView
    private lateinit var hashView: TextView
    private lateinit var hashField: EditText
    private lateinit var verifyBox: CheckBox
    private lateinit var deleteBox: CheckBox
    private lateinit var bar: ProgressBar

    private lateinit var pickBtnLayout: View
    private lateinit var dirBtnLayout: View
    private lateinit var outBtnLayout: View
    private lateinit var goBtnLayout: View
    private lateinit var cancelBtnLayout: View
    private lateinit var revBtnLayout: View
    private lateinit var copyBtnLayout: View

    private lateinit var menuBtn: Button
    private lateinit var titleView: TextView
    private lateinit var subtitleView: TextView
    private lateinit var section1Title: TextView
    private lateinit var section2Title: TextView
    private lateinit var section3Title: TextView
    private lateinit var pkgIconView: ImageView
private lateinit var pkgIconFrame: FrameLayout
private var pkgIconGlowAnimator: ValueAnimator? = null
    private lateinit var infoLayout: LinearLayout

    private val cardViews = ArrayList<LinearLayout>()
    private val pkgInfoCache = HashMap<String, PkgInfo>()
    private val pkgInfoLoading = HashSet<String>()
    private val pkgInfoWorker = Executors.newSingleThreadExecutor()
    @Volatile private var selectionRequestId = 0
    private val pkgIconCache = HashMap<String, Bitmap>()
    private val pkgIconLoading = HashSet<String>()
    private val pkgIconTargets = HashMap<String, MutableList<WeakReference<ImageView>>>()
    // Un seul worker partagé : inspection PKG puis jaquette, jamais en parallèle.
    private val pkgIconWorker = pkgInfoWorker
    private var bugScreenshotUri: Uri? = null
    private var bugScreenshotLabel: TextView? = null

    private data class ThemeConfig(
        val name: String,
        val bg: Int,
        val card: Int,
        val border: String,
        val primaryText: Int,
        val secondaryText: Int,
        val dim: Int,
        val pressColor: String,
        val btnPick: Pair<String, String>,
        val btnDir: Pair<String, String>,
        val btnRev: Pair<String, String>,
        val btnOut: Pair<String, String>,
        val btnGo: Pair<String, String>,
        val btnCancel: Pair<String, String>
    )

    private fun supportedUniverse(value: String?): String =
        value?.takeIf { it == "CLASSIC" || it == "FORTNITE" || it == "GOW" } ?: "CLASSIC"

    private fun getThemeConfig(key: String): ThemeConfig {
        return when (key) {
            "FORTNITE" -> ThemeConfig(
                name = "Fortnite Battle Royale",
                bg = Color.parseColor("#0C0826"),
                card = Color.parseColor("#85162447"),
                border = "#00D9FF",
                primaryText = Color.parseColor("#FFE600"),
                secondaryText = Color.parseColor("#00D9FF"),
                dim = Color.parseColor("#9DB2F5"),
                pressColor = "#FFE600",
                btnPick = Pair("#1E2D6E", "#00D9FF"),
                btnDir = Pair("#1E2D6E", "#00D9FF"),
                btnRev = Pair("#4B1E6E", "#B800FF"),
                btnOut = Pair("#0F5E6B", "#00FFF0"),
                btnGo = Pair("#198038", "#00FF66"),
                btnCancel = Pair("#801935", "#FF0055")
            )
            "GOW" -> ThemeConfig(
                name = "God of War Ragnarök",
                bg = Color.parseColor("#120A0A"),
                card = Color.parseColor("#80241212"),
                border = "#FF4500",
                primaryText = Color.parseColor("#FFD700"),
                secondaryText = Color.parseColor("#FF4500"),
                dim = Color.parseColor("#B8860B"),
                pressColor = "#FF0000",
                btnPick = Pair("#3D1414", "#FF4500"),
                btnDir = Pair("#3D1414", "#FF4500"),
                btnRev = Pair("#4A3B12", "#FFD700"),
                btnOut = Pair("#291321", "#FF1493"),
                btnGo = Pair("#1C3D14", "#32CD32"),
                btnCancel = Pair("#5E0F0F", "#FF0000")
            )
            "CLASSIC" -> ThemeConfig(
                name = "Sombre Classique",
                bg = Color.parseColor("#0F172A"),
                card = Color.parseColor("#1E293B"),
                border = "#334155",
                primaryText = Color.WHITE,
                secondaryText = Color.parseColor("#38BDF8"),
                dim = Color.parseColor("#94A3B8"),
                pressColor = "#38BDF8",
                btnPick = Pair("#0284C7", "#38BDF8"),
                btnDir = Pair("#0369A1", "#38BDF8"),
                btnRev = Pair("#334155", "#64748B"),
                btnOut = Pair("#0D9488", "#14B8A6"),
                btnGo = Pair("#16A34A", "#22C55E"),
                btnCancel = Pair("#DC2626", "#EF4444")
            )
            else -> ThemeConfig(
                name = "Sombre Classique",
                bg = Color.parseColor("#0F172A"),
                card = Color.parseColor("#1E293B"),
                border = "#334155",
                primaryText = Color.WHITE,
                secondaryText = Color.parseColor("#38BDF8"),
                dim = Color.parseColor("#94A3B8"),
                pressColor = "#38BDF8",
                btnPick = Pair("#0284C7", "#38BDF8"),
                btnDir = Pair("#0369A1", "#38BDF8"),
                btnRev = Pair("#334155", "#64748B"),
                btnOut = Pair("#0D9488", "#14B8A6"),
                btnGo = Pair("#16A34A", "#22C55E"),
                btnCancel = Pair("#DC2626", "#EF4444")
            )
        }
    }

    private fun tr(key: String): String {
        val map = mapOf(
            "app_title" to mapOf("fr" to "⚡ PS PKG FREEDOM HUB", "en" to "⚡ PS PKG FREEDOM HUB", "es" to "⚡ PS PKG FREEDOM HUB", "pt" to "⚡ PS PKG FREEDOM HUB", "de" to "⚡ PS PKG FREEDOM HUB"),
            "universe" to mapOf("fr" to "UNIVERS", "en" to "UNIVERSE", "es" to "UNIVERSO", "pt" to "UNIVERSO", "de" to "UNIVERSUM"),
            "menu_btn" to mapOf("fr" to "⚙️ MENU", "en" to "⚙️ MENU", "es" to "⚙️ MENÚ", "pt" to "⚙️ MENU", "de" to "⚙️ MENÜ"),
            "sec1" to mapOf("fr" to "1. FICHIERS SOURCE (PKG / PARTIES)", "en" to "1. SOURCE FILES (PKG / PARTS)", "es" to "1. ARCHIVOS DE ORIGEN (PKG / PARTES)", "pt" to "1. ARQUIVOS DE ORIGEM (PKG / PARTES)", "de" to "1. QUELLESDATEIEN (PKG / TEILE)"),
            "sec1_split" to mapOf("fr" to "1. FICHIER SOURCE UNIQUE (.PKG)", "en" to "1. SINGLE SOURCE FILE (.PKG)", "es" to "1. ARCHIVO DE ORIGEN ÚNICO (.PKG)", "pt" to "1. ARQUIVO DE ORIGEM ÚNICO (.PKG)", "de" to "1. EINZELNE QUELLDATEI (.PKG)"),
            "btn_pick" to mapOf("fr" to "CHOISIR LES FICHIERS", "en" to "CHOOSE FILES", "es" to "ELEGIR ARCHIVOS", "pt" to "ESCOLHER ARQUIVOS", "de" to "DATEIEN AUSWÄHLEN"),
            "btn_dir" to mapOf("fr" to "CHOISIR UN DOSSIER COMPLET", "en" to "CHOOSE FOLDER", "es" to "ELEGIR CARPETA", "pt" to "ESCOLHER PASTA", "de" to "ORDNER AUSWÄHLEN"),
            "btn_rev" to mapOf("fr" to "INVERSER L'ORDRE DES PARTIES", "en" to "REVERSE PARTS ORDER", "es" to "INVERTIR ORDEN DE PARTES", "pt" to "INVERTER ORDEM DAS PARTES", "de" to "TEILERREIHENFOLGE UMKEHREN"),
            "sec2" to mapOf("fr" to "2. SORTIE & TRAITEMENT", "en" to "2. OUTPUT & PROCESSING", "es" to "2. SALIDA Y PROCESAMIENTO", "pt" to "2. SAÍDA E PROCESSAMENTO", "de" to "2. AUSGABE & VERARBEITUNG"),
            "btn_out" to mapOf("fr" to "DÉFINIR EMPLACEMENT DE SORTIE", "en" to "SET OUTPUT LOCATION", "es" to "DEFINIR UBICACIÓN DE SALIDA", "pt" to "DEFINIR LOCAL DE SAÍDA", "de" to "AUSGABEORT FESTLEGEN"),
            "out_lbl" to mapOf("fr" to "Sortie : —", "en" to "Output : —", "es" to "Salida : —", "pt" to "Saída : —", "de" to "Ausgabe : —"),
            "out_dir_lbl" to mapOf("fr" to "Dossier de sortie : Dossier sélectionné", "en" to "Output folder : Selected folder", "es" to "Carpeta de salida : Carpeta seleccionada", "pt" to "Pasta de saída : Pasta selecionada", "de" to "Ausgabeordner : Ausgewählter Ordner"),
            "btn_go_merge" to mapOf("fr" to "▶️ LANCER LA FUSION", "en" to "▶️ START MERGE", "es" to "▶️ INICIAR FUSIÓN", "pt" to "▶️ INICIAR FUSÃO", "de" to "▶️ ZUSAMMENFÜHRUNG STARTEN"),
            "btn_go_split" to mapOf("fr" to "▶️ LANCER LE DÉCOUPAGE", "en" to "▶️ START SPLITTING", "es" to "▶️ INICIAR DIVISIÓN", "pt" to "▶️ INICIAR DIVISÃO", "de" to "▶️ TEILUNG STARTEN"),
            "btn_cancel" to mapOf("fr" to "❌ ANNULER", "en" to "❌ CANCEL", "es" to "❌ CANCELAR", "pt" to "❌ CANCELAR", "de" to "❌ ABBRECHEN"),
            "invalid_pkg_header" to mapOf("fr" to "⚠️ EN-TÊTE PKG INVALIDE", "en" to "⚠️ INVALID PKG HEADER", "es" to "⚠️ CABECERA PKG NO VÁLIDA", "pt" to "⚠️ CABEÇALHO PKG INVÁLIDO", "de" to "⚠️ UNGÜLTIGER PKG-HEADER"),
            "status_ready" to mapOf("fr" to "Prêt.", "en" to "Ready.", "es" to "Listo.", "pt" to "Pronto.", "de" to "Bereit."),
            "status_split_ready" to mapOf("fr" to "Prêt à découper.", "en" to "Ready to split.", "es" to "Listo para dividir.", "pt" to "Pronto para dividir.", "de" to "Bereit zum Teilen."),
            "sec3" to mapOf("fr" to "3. SÉCURITÉ & VÉRIFICATION", "en" to "3. SECURITY & CHECKSUM", "es" to "3. SEGURIDAD Y VERIFICACIÓN", "pt" to "3. SEGURANÇA E VERIFICAÇÃO", "de" to "3. SICHERHEIT & PRÜFUNG"),
            "chk_verify" to mapOf("fr" to "Contrôle d'intégrité après écriture", "en" to "Integrity check after write", "es" to "Control de integridad tras escritura", "pt" to "Verificação de integridade após gravação", "de" to "Integritätsprüfung nach dem Schreiben"),
            "chk_delete" to mapOf("fr" to "Supprimer les sources après succès", "en" to "Delete sources after success", "es" to "Eliminar fuentes tras éxito", "pt" to "Excluir fontes após sucesso", "de" to "Quellen nach Erfolg löschen"),
            "hash_hint" to mapOf("fr" to "Coller un hash SHA-256 de contrôle", "en" to "Paste control SHA-256 hash", "es" to "Pegar hash SHA-256 de control", "pt" to "Colar hash SHA-256 de controle", "de" to "Kontroll-SHA-256-Hash einfügen"),
            "btn_copy" to mapOf("fr" to "📋 Copier le SHA-256", "en" to "📋 Copy SHA-256", "es" to "📋 Copiar SHA-256", "pt" to "📋 Copiar SHA-256", "de" to "📋 SHA-256 kopieren"),
            "menu_options" to mapOf("fr" to "⚙️ OPTIONS & MENU", "en" to "⚙️ OPTIONS & MENU", "es" to "⚙️ OPCIONES Y MENÚ", "pt" to "⚙️ OPÇÕES E MENU", "de" to "⚙️ OPTIONEN & MENÜ"),
            "mode_split" to mapOf("fr" to "📂 Basculer en Mode Splitter", "en" to "📂 Switch to Splitter Mode", "es" to "📂 Cambiar a Modo Divisor", "pt" to "📂 Mudar para o Modo Divisor", "de" to "📂 In den Splitter-Modus wechseln"),
            "mode_merge" to mapOf("fr" to "🔗 Basculer en Mode Fusion", "en" to "🔗 Switch to Merge Mode", "es" to "🔗 Cambiar a Modo Fusión", "pt" to "🔗 Mudar para o Modo Fusão", "de" to "🔗 In den Zusammenführungs-Modus wechseln"),
            "menu_universe" to mapOf("fr" to "🎨 Changer d'Univers", "en" to "🎨 Change Universe", "es" to "🎨 Cambiar de Universo", "pt" to "🎨 Mudar de Universo", "de" to "🎨 Universum wechseln"),
            "menu_lang" to mapOf("fr" to "🌐 Changer la Langue / Language", "en" to "🌐 Change Language", "es" to "🌐 Cambiar Idioma", "pt" to "🌐 Mudar Idioma", "de" to "🌐 Sprache ändern"),
            "menu_update" to mapOf("fr" to "🔄 Vérifier les mises à jour", "en" to "🔄 Check for Updates", "es" to "🔄 Buscar actualizaciones", "pt" to "🔄 Verificar atualizações", "de" to "🔄 Nach Updates suchen"),
            "menu_converter" to mapOf("fr" to "🔄 Convertisseur", "en" to "🔄 Converter", "es" to "🔄 Convertidor", "pt" to "🔄 Conversor", "de" to "🔄 Konverter"),
            "menu_about" to mapOf("fr" to "ℹ️ À propos (v2.2.0)", "en" to "ℹ️ About (v2.2.0)", "es" to "ℹ️ Acerca de (v2.2.0)", "pt" to "ℹ️ Sobre (v2.2.0)", "de" to "ℹ️ Über (v2.2.0)"),
            "menu_bug" to mapOf("fr" to "🐞 Signaler un bug", "en" to "🐞 Report a bug", "es" to "🐞 Informar de un error", "pt" to "🐞 Reportar um erro", "de" to "🐞 Fehler melden"),
            "bug_title" to mapOf("fr" to "Signaler un bug", "en" to "Report a bug", "es" to "Informar de un error", "pt" to "Reportar um erro", "de" to "Fehler melden"),
            "bug_hint" to mapOf("fr" to "Décris le problème rencontré…", "en" to "Describe the problem…", "es" to "Describe el problema…", "pt" to "Descreva o problema…", "de" to "Beschreibe das Problem…"),
            "bug_screenshot" to mapOf("fr" to "Joindre une capture d’écran", "en" to "Attach a screenshot", "es" to "Adjuntar captura", "pt" to "Anexar captura", "de" to "Screenshot anhängen"),
            "bug_prepare" to mapOf("fr" to "Ouvrir l’e-mail", "en" to "Open email", "es" to "Abrir correo", "pt" to "Abrir e-mail", "de" to "E-Mail öffnen"),
            "dialog_universe_title" to mapOf("fr" to "🌟 CHOISIS TON UNIVERS GAMING", "en" to "🌟 CHOOSE YOUR GAMING UNIVERSE", "es" to "🌟 ELIGE TU UNIVERSO GAMING", "pt" to "🌟 ESCOLHA SEU UNIVERSO GAMER", "de" to "🌟 WÄHLE DEIN GAMING-UNIVERSUM"),
            "dialog_lang_title" to mapOf("fr" to "🌐 CHOISIR LA LANGUE / LANGUAGE", "en" to "🌐 CHOOSE LANGUAGE", "es" to "🌐 SELECCIONAR IDIOMA", "pt" to "🌐 SELECIONAR IDIOMA", "de" to "🌐 SPRACHE AUSWÄHLEN"),
            "toast_checking_updates" to mapOf("fr" to "🔍 Recherche de mises à jour...", "en" to "🔍 Checking for updates...", "es" to "🔍 Buscando actualizaciones...", "pt" to "🔍 Procurando atualizações...", "de" to "🔍 Suche nach Updates..."),
            "toast_already_up_to_date" to mapOf("fr" to "✅ Ton application est déjà à jour (v2.2.0) !", "en" to "✅ Your application is already up to date (v2.2.0) !", "es" to "✅ ¡Tu aplicación ya está actualizada (v2.2.0)!", "pt" to "✅ Seu aplicativo já está atualizado (v2.2.0)!", "de" to "✅ Deine App ist bereits auf dem neuesten Stand (v2.2.0)!"),
            "toast_no_apk_found" to mapOf("fr" to "⚠️ Aucun fichier APK trouvé dans la dernière release.", "en" to "⚠️ No APK file found in the latest release.", "es" to "⚠️ No se encontró ningún archivo APK en la última versión.", "pt" to "⚠️ Nenhum arquivo APK encontrado na versão mais recente.", "de" to "⚠️ Keine APK-Datei im neuesten Release gefunden."),
            "toast_server_error" to mapOf("fr" to "❌ Erreur serveur GitHub", "en" to "❌ GitHub server error", "es" to "❌ Error del servidor de GitHub", "pt" to "❌ Erro no servidor do GitHub", "de" to "❌ GitHub-Serverfehler"),
            "toast_check_failed" to mapOf("fr" to "❌ Échec de la vérification", "en" to "❌ Check failed", "es" to "❌ Falló la verificación", "pt" to "❌ Falha na verificação", "de" to "❌ Überprüfung fehlgeschlagen"),
            "bus_pop" to mapOf("fr" to "Tout le monde descend !", "en" to "Everyone out!", "es" to "¡Todo el mundo abajo!", "pt" to "Todo mundo descendo!", "de" to "Alle aussteigen!")
        )
        return map[key]?.get(currentLang) ?: map[key]?.get("fr") ?: key
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        prefs = getSharedPreferences("pkg_prefs", Context.MODE_PRIVATE)
        
        if (BuildConfig.FLAVOR == "lite") {
            currentTheme = "CLASSIC"
        } else {
            currentTheme = supportedUniverse(prefs.getString("theme", "CLASSIC"))
        }
        
        currentLang = prefs.getString("lang", "fr") ?: "fr"
        appMode = if (prefs.getString("app_mode", "MERGE") == "SPLIT") "SPLIT" else "MERGE"
        
        createNotificationChannel()
        checkPermissions()

        // Après un changement de langue, le redémarrage doit rouvrir
        // l'écran qui était actif au lieu de revenir systématiquement au Fusion/Splitter.
        val reopenConverter = prefs.getBoolean("reopen_converter_after_restart", false)
        if (reopenConverter) {
            prefs.edit()
                .remove("reopen_converter_after_restart")
                .putBoolean("converter_active", true)
                .apply()
            // Le convertisseur construit déjà son écran et recharge son univers.
            // applyTheme() reconstruirait Fusion/Splitter par-dessus et casserait son fond.
            showConverterScreen()
        } else {
            // Si le convertisseur n'est pas restauré, nettoyer tout ancien état bloqué.
            prefs.edit().putBoolean("converter_active", false).apply()
            showMergerScreen()
            applyTheme()
        }

        checkFirstRunWelcome()
        if (prefs.getBoolean("reopen_pkg_inspector_after_restart", false)) {
            prefs.edit().remove("reopen_pkg_inspector_after_restart").apply()
            ui.post { showPkgInspectorScreen() }
        }
    }

    private fun checkFirstRunWelcome() {
        if (BuildConfig.FLAVOR == "lite") return

        val isFirstRun = prefs.getBoolean("is_first_run", true)
        if (isFirstRun) {
            prefs.edit().putBoolean("is_first_run", false).apply()
            val cfg = getThemeConfig(currentTheme)
            val dialogView = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(16), dp(16), dp(16))
                background = GradientDrawable().apply {
                    setColor(cfg.card)
                    cornerRadius = dp(10).toFloat()
                    setStroke(dp(2), Color.parseColor(cfg.border))
                }
            }
            val tvTitle = TextView(this).apply {
                text = "🎉 NOUVEAUX UNIVERS DISPONIBLES !"
                textSize = 14f
                setTextColor(cfg.primaryText)
                setTypeface(null, Typeface.BOLD)
                setPadding(0, 0, 0, dp(8))
            }
            dialogView.addView(tvTitle)

            val tvMsg = TextView(this).apply {
                text = "Bienvenue dans PS PKG Freedom Hub !\n\nDes thèmes immersifs (God of War, Fortnite...) sont désormais disponibles !"
                textSize = 12f
                setTextColor(Color.WHITE)
                setPadding(0, 0, 0, dp(12))
            }
            dialogView.addView(tvMsg)

            val btnOk = Button(this).apply {
                text = "COMPRIS !"
                setTextColor(Color.WHITE)
                textSize = 12f
                setBackgroundColor(Color.TRANSPARENT)
            }
            dialogView.addView(btnOk)

            val dialog = AlertDialog.Builder(this)
                .setView(dialogView)
                .setCancelable(false)
                .create()
            dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
            btnOk.setOnClickListener { dialog.dismiss() }
            dialog.show()
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun getResId(name: String): Int {
        var id = resources.getIdentifier(name, "drawable", packageName)
        if (id == 0) id = resources.getIdentifier("img_$name", "drawable", packageName)
        return id
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createCustomButton(labelText: String, bgHex: String, borderHexStr: String, treeSide: Int, allowDuringProcessing: Boolean = false, onClickAction: () -> Unit): View {
        val cfg = getThemeConfig(currentTheme)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }

        if (currentTheme == "FORTNITE" && (treeSide == 1 || treeSide == 3)) {
            val treeRes = getResId("fn_tree1")
            if (treeRes != 0) {
                val treeIv = ImageView(this).apply {
                    setImageResource(treeRes)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }
                val lp = LinearLayout.LayoutParams(dp(54), dp(78)).apply {
                    rightMargin = dp(8)
                }
                container.addView(treeIv, lp)
            }
        }

        val buttonContent = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }

        val normalBg = GradientDrawable().apply {
            setColor(Color.parseColor(bgHex))
            cornerRadius = dp(6).toFloat()
            setStroke(dp(2), Color.parseColor(borderHexStr))
        }
        
        val pressedBg = GradientDrawable().apply {
            setColor(Color.parseColor(cfg.pressColor))
            cornerRadius = dp(6).toFloat()
            setStroke(dp(3), Color.WHITE)
        }
        buttonContent.background = normalBg

        val tv = TextView(this).apply {
            text = labelText
            setTextColor(Color.WHITE)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        buttonContent.addView(tv, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))

        val buttonLp = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        container.addView(buttonContent, buttonLp)

        if (currentTheme == "FORTNITE" && (treeSide == 2 || treeSide == 3)) {
            val treeRes = getResId("fn_tree2")
            if (treeRes != 0) {
                val treeIv = ImageView(this).apply {
                    setImageResource(treeRes)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }
                val lp = LinearLayout.LayoutParams(dp(54), dp(78)).apply {
                    leftMargin = dp(8)
                }
                container.addView(treeIv, lp)
            }
        }

        buttonContent.setOnClickListener {
            if (processing && !allowDuringProcessing) {
                toast("⚠️ Traitement en cours, veuillez patienter...")
                return@setOnClickListener
            }
            val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            runCatching { vibrator?.vibrate(VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE)) }
            if (currentTheme == "GOW") {
                playClickSound("gow_click")
            } else if (currentTheme == "FORTNITE") {
                playClickSound("fn_click")
            }
            onClickAction()
        }

        buttonContent.setOnTouchListener { view, event ->
            if (processing && !allowDuringProcessing) return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(60).start()
                    view.background = pressedBg
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.animate().scaleX(1.0f).scaleY(1.0f).setDuration(80).start()
                    view.background = normalBg
                }
            }
            false
        }

        return container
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

    private fun setupBackgroundMedia() {
        // Reprendre la vidéo à sa position précédente après un changement d'écran.
        val resumePositionMs = themeVideoResumePositionMs
        // Le convertisseur possède son propre fond : ne jamais lancer en parallèle
        // les vidéos, musiques ou animations de l'écran principal.
        if (isPkgInspectorScreenVisible()) { stopMainMediaForConverter(); return }
        if (prefs.getBoolean("converter_active", false)) {
            stopMainMediaForConverter()
            return
        }
        try {
            if (musicPlayer != null) {
                val player = musicPlayer!!
                val musicResume = themeMusicResumePositionMs
                if (musicResume > 0) {
                    player.setOnSeekCompleteListener {
                        themeMusicResumePositionMs = 0
                        if (!prefs.getBoolean("converter_active", false) && !isPkgInspectorScreenVisible()) runCatching { player.start() }
                    }
                    player.seekTo(musicResume)
                } else if (!player.isPlaying) {
                    player.start()
                }

                // Recharger la vidéo seulement si l'autre écran nous a transmis
                // une nouvelle position, puis démarrer après la fin du seek.
                if (resumePositionMs > 0 && bgVideoView != null) {
                    val videoName = if (currentTheme == "FORTNITE") "fn_bg" else "gow_bg"
                    val videoId = resources.getIdentifier(videoName, "raw", packageName)
                    if (videoId != 0) {
                        bgVideoView?.setOnPreparedListener { mp ->
                            mp.isLooping = true
                            mp.setVolume(0f, 0f)
                            bgVideoView?.setVideoSize(mp.videoWidth, mp.videoHeight)
                            mp.setOnSeekCompleteListener {
                                themeVideoResumePositionMs = 0
                                if (!prefs.getBoolean("converter_active", false)) bgVideoView?.start()
                            }
                            bgVideoView?.seekTo(resumePositionMs)
                        }
                        bgVideoView?.setVideoURI(Uri.parse("android.resource://$packageName/$videoId"))
                    }
                } else {
                    bgVideoView?.start()
                }
                if (currentTheme == "FORTNITE") startFortniteBusAnimation()
                return
            }

            bgVideoView?.stopPlayback()
            bgVideoView?.visibility = View.GONE
            
            stopFortniteBusAnimation()

            if (currentTheme == "GOW") {
                bgVideoView?.visibility = View.VISIBLE
                val videoResId = resources.getIdentifier("gow_bg", "raw", packageName)
                if (videoResId != 0 && bgVideoView != null) {
                    val uri = Uri.parse("android.resource://$packageName/$videoResId")
                    bgVideoView?.setVideoURI(uri)
                    bgVideoView?.setOnPreparedListener { mp ->
                        mp.isLooping = true
                        mp.setVolume(0f, 0f)
                        bgVideoView?.setVideoSize(mp.videoWidth, mp.videoHeight)
                        if (resumePositionMs > 0) {
                            // VideoView.seekTo est asynchrone : attendre sa fin avant start()
                            // pour éviter de repartir brièvement à l'ancienne position.
                            mp.setOnSeekCompleteListener {
                                themeVideoResumePositionMs = 0
                                if (!prefs.getBoolean("converter_active", false)) bgVideoView?.start()
                            }
                            bgVideoView?.seekTo(resumePositionMs)
                        } else {
                            bgVideoView?.start()
                        }
                    }
                }

                val musicResId = resources.getIdentifier("gow_music", "raw", packageName)
                if (musicResId != 0) {
                    musicPlayer = MediaPlayer.create(this, musicResId)?.apply {
                        isLooping = true
                        val resumeMusic = themeMusicResumePositionMs
                        if (resumeMusic > 0) {
                            setOnSeekCompleteListener {
                                themeMusicResumePositionMs = 0
                                if (!prefs.getBoolean("converter_active", false)) runCatching { start() }
                            }
                            seekTo(resumeMusic)
                        } else start()
                    }
                }
            } else if (currentTheme == "FORTNITE") {
                bgVideoView?.visibility = View.VISIBLE
                val videoResId = resources.getIdentifier("fn_bg", "raw", packageName)
                if (videoResId != 0 && bgVideoView != null) {
                    val uri = Uri.parse("android.resource://$packageName/$videoResId")
                    bgVideoView?.setVideoURI(uri)
                    bgVideoView?.setOnPreparedListener { mp ->
                        mp.isLooping = true
                        mp.setVolume(0f, 0f)
                        bgVideoView?.setVideoSize(mp.videoWidth, mp.videoHeight)
                        if (resumePositionMs > 0) {
                            // VideoView.seekTo est asynchrone : attendre sa fin avant start()
                            // pour éviter de repartir brièvement à l'ancienne position.
                            mp.setOnSeekCompleteListener {
                                themeVideoResumePositionMs = 0
                                if (!prefs.getBoolean("converter_active", false)) bgVideoView?.start()
                            }
                            bgVideoView?.seekTo(resumePositionMs)
                        } else {
                            bgVideoView?.start()
                        }
                    }
                }

                val fnMusicRes = resources.getIdentifier("fn_music", "raw", packageName)
                if (fnMusicRes != 0) {
                    musicPlayer = MediaPlayer.create(this, fnMusicRes)?.apply {
                        isLooping = true
                        val resumeMusic = themeMusicResumePositionMs
                        if (resumeMusic > 0) {
                            setOnSeekCompleteListener {
                                themeMusicResumePositionMs = 0
                                if (!prefs.getBoolean("converter_active", false)) runCatching { start() }
                            }
                            seekTo(resumeMusic)
                        } else start()
                    }
                }
                startFortniteBusAnimation()
            }
        } catch (_: Exception) {}
    }

    private fun startFortniteBusAnimation() {
        stopFortniteBusAnimation()
        busHandler.postDelayed({
            runFortniteBus()
        }, 800)
    }

    private fun stopFortniteBusAnimation() {
        busHandler.removeCallbacksAndMessages(null)
        busImageView?.animate()?.cancel()
        busRunActive = false
        busImageView?.visibility = View.GONE
    }

    private fun scheduleNextBusRun() {
        if (currentTheme != "FORTNITE" || busRunActive) return
        busHandler.removeCallbacksAndMessages(null)
        val delay = (5000 + random.nextInt(3500)).toLong()
        busHandler.postDelayed({
            runFortniteBus()
        }, delay)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun runFortniteBus() {
        if (currentTheme != "FORTNITE") return
        val bus = busImageView ?: return
        if (busRunActive) return
        busRunActive = true
        val parentWidth = rootFrameLayout.width
        val screenWidth = if (parentWidth > 0) parentWidth.toFloat() else resources.displayMetrics.widthPixels.toFloat()
        val rawHeight = rootFrameLayout.height.toFloat()
        val screenHeight = if (rawHeight > 0f) rawHeight else resources.displayMetrics.heightPixels.toFloat()

        val goRight = random.nextBoolean()
        val startX = if (goRight) -dp(240).toFloat() else screenWidth + dp(240).toFloat()
        val endX = if (goRight) screenWidth + dp(240).toFloat() else -dp(240).toFloat()
        val randomY = dp(30) + random.nextFloat() * (screenHeight * 0.45f)

        bus.translationY = randomY
        bus.translationX = startX
        bus.scaleX = if (goRight) 1.25f else -1.25f
        bus.scaleY = 1.25f
        bus.visibility = View.VISIBLE
        bus.bringToFront()

        bus.setOnClickListener {
            val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            runCatching { vibrator?.vibrate(VibrationEffect.createOneShot(100, VibrationEffect.DEFAULT_AMPLITUDE)) }
            bus.animate().scaleX((if (goRight) 1.4f else -1.4f)).scaleY(1.4f).setDuration(80).withEndAction {
                bus.animate().scaleX((if (goRight) 1.25f else -1.25f)).scaleY(1.25f).setDuration(80).start()
            }.start()
            showInteractivePopup(tr("bus_pop"))
        }

        try {
            var busSoundRes = resources.getIdentifier("bus_sound", "raw", packageName)
            if (busSoundRes == 0) busSoundRes = resources.getIdentifier("fn_bus", "raw", packageName)
            if (busSoundRes == 0) busSoundRes = resources.getIdentifier("img_bus_sound", "raw", packageName)
            if (busSoundRes == 0) busSoundRes = resources.getIdentifier("img_fn_bus", "raw", packageName)
            if (BuildConfig.FLAVOR != "lite" && busSoundRes != 0) {
                fnBusPlayer?.release()
                fnBusPlayer = MediaPlayer.create(this, busSoundRes)
                fnBusPlayer?.start()
            }
        } catch (_: Exception) {}

        bus.animate()
            .translationX(endX)
            .setDuration(5500)
            .withEndAction {
                busRunActive = false
                bus.visibility = View.GONE
                scheduleNextBusRun()
            }
            .start()
    }

    internal fun showInteractivePopup(message: String) {
        val cfg = getThemeConfig(currentTheme)
        val dialogView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = GradientDrawable().apply {
                setColor(cfg.card)
                cornerRadius = dp(10).toFloat()
                setStroke(dp(2), Color.parseColor(cfg.border))
            }
        }

        val tvMsg = TextView(this).apply {
            text = "💬 $message"
            textSize = 13f
            setTextColor(cfg.primaryText)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(10))
        }
        dialogView.addView(tvMsg)

        val btnOk = Button(this).apply {
            text = "OK"
            setTextColor(Color.WHITE)
            textSize = 12f
            setBackgroundColor(Color.TRANSPARENT)
        }
        dialogView.addView(btnOk)

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        btnOk.setOnClickListener { dialog.dismiss() }
        dialog.show()
    }

    override fun onResume() {
        super.onResume()
        if (isPkgInspectorScreenVisible()) { stopMainMediaForConverter(); return }
        // Si le convertisseur est l'écran actif, ne pas synchroniser/reconstruire
        // Fusion-Splitter par-dessus lui après un redémarrage ou un retour d'écran.
        if (prefs.getBoolean("converter_active", false)) {
            stopMainMediaForConverter()
            return
        }
        syncAppModeFromPreferences()
        syncThemeFromPreferences()
        setupBackgroundMedia()
    }

    private fun syncThemeFromPreferences(rebuildUi: Boolean = true) {
        val savedTheme = if (BuildConfig.FLAVOR == "lite") "CLASSIC"
            else supportedUniverse(prefs.getString("theme", "CLASSIC"))
        if (savedTheme == currentTheme) return
        try { musicPlayer?.release() } catch (_: Exception) {}
        musicPlayer = null
        currentTheme = savedTheme
        if (rebuildUi && ::rootFrameLayout.isInitialized) applyTheme()
    }

    private fun syncAppModeFromPreferences() {
        val savedMode = if (prefs.getString("app_mode", "MERGE") == "SPLIT") "SPLIT" else "MERGE"
        if (savedMode == appMode) return
        appMode = savedMode
        if (::titleView.isInitialized && ::section1Title.isInitialized &&
            ::statusView.isInitialized && ::outView.isInitialized) {
            if (appMode == "SPLIT") {
                titleView.text = "⚡ PKG SPLITTER"
                section1Title.text = tr("sec1_split")
                statusView.text = tr("status_split_ready")
            } else {
                titleView.text = tr("app_title")
                section1Title.text = tr("sec1")
                statusView.text = tr("status_ready")
            }
            output = null
            outView.text = tr("out_lbl")
            rebuildButtons()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        returnToConverterAfterAction = intent.getBooleanExtra("return_to_converter", false)
        if (intent.getBooleanExtra("open_main_menu", false)) {
            ui.post {
                if (::menuBtn.isInitialized) menuBtn.performClick()
                intent.removeExtra("open_main_menu")
            }
        }
        if (intent.getBooleanExtra("open_bug_report", false)) {
            returnToInspectorAfterAction = intent.getBooleanExtra("return_to_inspector_after_action", false)
            returnToConverterAfterAction = false
            ui.post { showBugReportDialog(); intent.removeExtra("open_bug_report") }
        }
        if (intent.getBooleanExtra("open_update_check", false)) {
            returnToInspectorAfterAction = intent.getBooleanExtra("return_to_inspector_after_action", false)
            returnToConverterAfterAction = false
            ui.post { checkForUpdates(); intent.removeExtra("open_update_check") }
        }
        intent.removeExtra("return_to_inspector_after_action")
        if (intent.getBooleanExtra("open_converter", false)) {
            ui.post { hidePkgInspectorForScreenSwitch(); stopMainMediaForConverter(); showConverterScreen(); intent.removeExtra("open_converter") }
        }
        if (intent.getBooleanExtra("open_about", false)) {
            ui.post { toast("PS PKG Freedom Hub v2.2.0"); intent.removeExtra("open_about") }
        }
        if (intent.getBooleanExtra("open_inspector_language_restart", false)) {
            currentLang = prefs.getString("lang", "fr") ?: "fr"
            currentTheme = if (BuildConfig.FLAVOR == "lite") "CLASSIC" else supportedUniverse(prefs.getString("theme", "CLASSIC"))
            ui.post {
                showRestartPrompt(
                    onLater = {
                        prefs.edit().remove("reopen_pkg_inspector_after_restart").apply()
                        showPkgInspectorScreen()
                    },
                    reopenConverter = false
                )
                intent.removeExtra("open_inspector_language_restart")
            }
        }
    }

    override fun onPause() {
        super.onPause()
        if (prefs.getBoolean("converter_active", false)) return
        runCatching { bgVideoView?.currentPosition?.let { if(it>0) themeVideoResumePositionMs=it } }
        runCatching { musicPlayer?.currentPosition?.let { if(it>0) themeMusicResumePositionMs=it } }
        bgVideoView?.pause()
        try { musicPlayer?.pause() } catch (_: Exception) {}
        stopFortniteBusAnimation()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (isPkgInspectorScreenVisible()) { closePkgInspectorScreen(); return }
        super.onBackPressed()
    }

    override fun onDestroy() {
        // Les inspections déjà lancées terminent proprement, puis leur thread est libéré.
        runCatching { pkgInfoWorker.shutdown() }
        super.onDestroy()
        runCatching { bgVideoView?.stopPlayback() }
        bgVideoView = null
        runCatching { musicPlayer?.release() }
        musicPlayer = null
        runCatching { clickPlayer?.release() }
        clickPlayer = null
        runCatching { fnBusPlayer?.release() }
        fnBusPlayer = null
        stopFortniteBusAnimation()
    }

    internal fun consumeThemeVideoPositionForConverter(): Int {
        val position = themeVideoResumePositionMs
        themeVideoResumePositionMs = 0
        return position
    }

    internal fun setThemeVideoPositionFromConverter(positionMs: Int) {
        themeVideoResumePositionMs = positionMs.coerceAtLeast(0)
    }

    internal fun consumeThemeMusicPositionForConverter(): Int {
        val position = themeMusicResumePositionMs
        themeMusicResumePositionMs = 0
        return position
    }

    internal fun setThemeMusicPositionFromConverter(positionMs: Int) {
        themeMusicResumePositionMs = positionMs.coerceAtLeast(0)
    }

    internal fun setConverterScreenMediaVisible(visible: Boolean) {
        if (visible) stopMainMediaForConverter() else setupBackgroundMedia()
    }

    internal fun applyThemeFromConverterInSameActivity(selected: String) {
        applySharedThemeFromConverter(selected)
    }

    private fun applySharedThemeFromConverter(selected: String) {
        if (BuildConfig.FLAVOR == "lite" || selected == currentTheme) return
        try { musicPlayer?.stop(); musicPlayer?.release() } catch (_: Exception) {}
        musicPlayer = null
        currentTheme = selected
        prefs.edit().putString("theme", selected).apply()
        rewardChestView?.visibility = View.GONE
        // Réinitialiser les positions AVANT applyTheme(), car celui-ci recrée
        // immédiatement les médias et pourrait sinon appliquer l'ancienne position
        // à la vidéo ou à la musique du nouvel univers.
        themeVideoResumePositionMs = 0
        themeMusicResumePositionMs = 0
        applyTheme()
        if (prefs.getBoolean("converter_active", false)) stopMainMediaForConverter()
    }

    private fun stopMainMediaForConverter() {
        stopFortniteBusAnimation()
        // Mémoriser les positions avant de mettre en pause les lecteurs principaux.
        runCatching { bgVideoView?.currentPosition?.let { if (it > 0) themeVideoResumePositionMs = it } }
        runCatching { musicPlayer?.currentPosition?.let { if (it > 0) themeMusicResumePositionMs = it } }
        bgVideoView?.pause()
        // Annuler un seek en attente : son callback ne doit pas relancer la musique
        // principale pendant que le Convertisseur ou Pkg Inspector est visible.
        runCatching { musicPlayer?.setOnSeekCompleteListener(null) }
        try { musicPlayer?.pause() } catch (_: Exception) {}
        try { fnBusPlayer?.stop(); fnBusPlayer?.release() } catch (_: Exception) {}
        fnBusPlayer = null
    }

    private fun applyTheme() {
        val cfg = getThemeConfig(currentTheme)

        rootFrameLayout.setBackgroundColor(cfg.bg)
        rootLayout.setBackgroundColor(Color.TRANSPARENT)
        mainCol.setBackgroundColor(Color.TRANSPARENT)

        titleView.setTextColor(cfg.primaryText)
        subtitleView.setTextColor(cfg.secondaryText)
        subtitleView.text = "${tr("universe")} : ${cfg.name.uppercase()}"

        section1Title.setTextColor(cfg.secondaryText)
        section2Title.setTextColor(cfg.secondaryText)
        section3Title.setTextColor(cfg.secondaryText)

        checkView.setTextColor(cfg.secondaryText)
        statusView.setTextColor(cfg.primaryText)
        hashView.setTextColor(cfg.secondaryText)

        verifyBox.setTextColor(cfg.dim)
        deleteBox.setTextColor(cfg.dim)
        outView.setTextColor(cfg.dim)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            val barColor = if (currentTheme == "FORTNITE") Color.parseColor("#00D9FF") else cfg.primaryText
            bar.progressTintList = ColorStateList.valueOf(barColor)
            bar.progressBackgroundTintList = ColorStateList.valueOf(cfg.card)
        }

        cardViews.forEach { card ->
            card.background = GradientDrawable().apply {
                setColor(cfg.card)
                cornerRadius = dp(8).toFloat()
                setStroke(dp(2), Color.parseColor(cfg.border))
            }
        }

        rebuildButtons()

        val modeBtnStyleBg = GradientDrawable().apply {
            setColor(Color.parseColor(cfg.btnRev.first))
            cornerRadius = dp(6).toFloat()
            setStroke(dp(2), Color.parseColor(cfg.btnRev.second))
        }
        menuBtn.background = modeBtnStyleBg
        menuBtn.setTextColor(cfg.secondaryText)
        menuBtn.text = tr("menu_btn")
        menuBtn.setOnClickListener { showCustomMenu(menuBtn) }

        if (prefs.getBoolean("converter_active", false)) stopMainMediaForConverter()
        else setupBackgroundMedia()
        refresh()
    }

    private fun rebuildButtons() {
        val cfg = getThemeConfig(currentTheme)

        val parentCard1 = pickBtnLayout.parent as? LinearLayout
        val parentCard2 = outBtnLayout.parent as? LinearLayout
        val parentCard3 = copyBtnLayout.parent as? LinearLayout

        val idxPick = parentCard1?.indexOfChild(pickBtnLayout) ?: -1
        val idxDir = parentCard1?.indexOfChild(dirBtnLayout) ?: -1
        val idxRev = parentCard1?.indexOfChild(revBtnLayout) ?: -1
        val idxOut = parentCard2?.indexOfChild(outBtnLayout) ?: -1
        val idxGo = (goBtnLayout.parent as? LinearLayout)?.indexOfChild(goBtnLayout) ?: -1
        val idxCancel = (cancelBtnLayout.parent as? LinearLayout)?.indexOfChild(cancelBtnLayout) ?: -1
        val idxCopy = parentCard3?.indexOfChild(copyBtnLayout) ?: -1

        val actionContainer = goBtnLayout.parent as? LinearLayout

        pickBtnLayout = createCustomButton(tr("btn_pick"), cfg.btnPick.first, cfg.btnPick.second, 1, false) { pick() }
        dirBtnLayout = createCustomButton(tr("btn_dir"), cfg.btnDir.first, cfg.btnDir.second, 2, false) { pickFolder() }
        revBtnLayout = createCustomButton(tr("btn_rev"), cfg.btnRev.first, cfg.btnRev.second, 1, false) { reversed = !reversed; refresh() }
        outBtnLayout = createCustomButton(tr("btn_out"), cfg.btnOut.first, cfg.btnOut.second, 2, false) { pickOutput() }
        val goTextKey = if (appMode == "SPLIT") "btn_go_split" else "btn_go_merge"
        goBtnLayout = createCustomButton(tr(goTextKey), cfg.btnGo.first, cfg.btnGo.second, 0, false) { executeAction() }
        cancelBtnLayout = createCustomButton(tr("btn_cancel"), cfg.btnCancel.first, cfg.btnCancel.second, 0, true) {
            if (processing) { cancelled = true; statusView.text = "Annulation..." }
        }
        copyBtnLayout = createCustomButton(tr("btn_copy"), cfg.btnRev.first, cfg.btnRev.second, 0, false) { copyHash() }

        if (parentCard1 != null && idxPick != -1) {
            parentCard1.removeViewAt(idxPick); parentCard1.addView(pickBtnLayout, idxPick, lp())
            parentCard1.removeViewAt(idxDir); parentCard1.addView(dirBtnLayout, idxDir, lp())
            parentCard1.removeViewAt(idxRev); parentCard1.addView(revBtnLayout, idxRev, lp())
        }

        if (parentCard2 != null && idxOut != -1) {
            parentCard2.removeViewAt(idxOut); parentCard2.addView(outBtnLayout, idxOut, lp())
        }

        if (actionContainer != null && idxGo != -1) {
            actionContainer.removeViewAt(idxGo)
            actionContainer.addView(goBtnLayout, idxGo, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            actionContainer.removeViewAt(idxCancel)
            actionContainer.addView(cancelBtnLayout, idxCancel, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(8) })
        }

        if (parentCard3 != null && idxCopy != -1) {
            parentCard3.removeViewAt(idxCopy); parentCard3.addView(copyBtnLayout, idxCopy, lp())
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "pkg_channel",
                "PS PKG Notifications",
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = "Progression des traitements PKG" }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun checkPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                try {
                    val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                        data = Uri.parse("package:$packageName")
                    }
                    startActivity(intent)
                } catch (_: Exception) {}
            }
        }
    }

    private fun updateProgressNotif(msg: String, pct: Int) {
        try {
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                android.app.Notification.Builder(this, "pkg_channel")
            } else {
                @Suppress("DEPRECATION")
                android.app.Notification.Builder(this)
            }
            val notification = builder
                .setContentTitle("⚡ PS PKG Hub")
                .setContentText(msg)
                .setSmallIcon(R.drawable.ic_app_logo)
                .setProgress(100, pct, false)
                .setOngoing(true)
                .build()

            getSystemService(NotificationManager::class.java).notify(NOTIF_ID_PROGRESS, notification)
        } catch (_: Exception) {}
    }

    private fun showResultNotif(title: String, message: String) {
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.cancel(NOTIF_ID_PROGRESS)

            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                android.app.Notification.Builder(this, "pkg_channel")
            } else {
                @Suppress("DEPRECATION")
                android.app.Notification.Builder(this)
            }
            val notification = builder
                .setContentTitle(title)
                .setContentText(message)
                .setSmallIcon(R.drawable.ic_app_logo)
                .setAutoCancel(true)
                .build()

            nm.notify(NOTIF_ID_RESULT, notification)
        } catch (_: Exception) {}
    }

    internal fun updateConverterProgressNotification(stage: String, percent: Int) {
        updateProgressNotif("Convertisseur : $stage", percent.coerceIn(0, 100))
    }

    internal fun showConverterResultNotification(success: Boolean, message: String) {
        showResultNotif(
            if (success) "PS PKG Freedom Hub — Conversion terminée" else "PS PKG Freedom Hub — Échec conversion",
            message
        )
    }
    @SuppressLint("ClickableViewAccessibility")
    private fun triggerSuccessReward() {
        if (currentTheme == "FORTNITE") {
            playClickSound("chest_open_fn")
            var closedRes = resources.getIdentifier("chest_closed_fn", "drawable", packageName)
            if (closedRes == 0) closedRes = resources.getIdentifier("fn_chest_closed", "drawable", packageName)
            if (closedRes == 0) closedRes = resources.getIdentifier("img_fn_chest_closed", "drawable", packageName)
            val openRes = resources.getIdentifier("chest_open_fn", "drawable", packageName)
            if (closedRes != 0 && rewardChestView != null) {
                rewardChestView?.setImageResource(closedRes)
                rewardChestView?.visibility = View.VISIBLE
                rewardChestView?.bringToFront()
                
                rewardChestView?.setOnClickListener {
                    if (openRes != 0) rewardChestView?.setImageResource(openRes)
                    val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                    runCatching { vibrator?.vibrate(VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE)) }
                    rewardChestView?.animate()?.scaleX(1.35f)?.scaleY(1.35f)?.setDuration(90)?.withEndAction {
                        rewardChestView?.animate()?.scaleX(1.0f)?.scaleY(1.0f)?.setDuration(90)?.start()
                    }?.start()
                    
                    val actionWord = if (appMode == "SPLIT") "découpage" else "fusion"
                    showInteractivePopup("$actionWord réussie grâce à moi ! Le coffre")
                }

                rewardChestView?.animate()?.scaleX(1.3f)?.scaleY(1.3f)?.setDuration(220)?.withEndAction {
                    rewardChestView?.animate()?.scaleX(1.0f)?.scaleY(1.0f)?.setDuration(220)?.start()
                }?.start()
            }
        }
    }

    /** Conteneur persistant : les outils restent montés et seule la vue active change. */
    internal fun displayHubScreen(screen: View) {
        val host = hubScreenHost ?: FrameLayout(this).also {
            hubScreenHost = it
            setContentView(it)
        }
        val parent = screen.parent as? ViewGroup
        if (parent != null && parent !== host) parent.removeView(screen)
        if (screen.parent == null) {
            host.addView(screen, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        for (index in 0 until host.childCount) {
            val child = host.getChildAt(index)
            child.visibility = if (child === screen) View.VISIBLE else View.GONE
        }
        screen.bringToFront()
    }

    private fun showMergerScreen() {
        rootFrameLayout = FrameLayout(this)

        bgVideoView = AspectRatioVideoView(this).apply {
            layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER)
        }
        rootFrameLayout.addView(bgVideoView)

        rootLayout = ScrollView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
        }

        val pad = dp(16)
        mainCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(Color.TRANSPARENT)
        }

        val headerLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(4), 0, dp(8))
        }
        
        val titlesLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        titleView = TextView(this).apply {
            text = tr("app_title")
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
        }
        titlesLayout.addView(titleView)
        
        subtitleView = TextView(this).apply {
            text = tr("universe")
            textSize = 10f
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(2), 0, 0)
        }
        titlesLayout.addView(subtitleView)
        headerLayout.addView(titlesLayout, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))

        menuBtn = Button(this).apply {
            text = tr("menu_btn")
        }
        headerLayout.addView(menuBtn, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { gravity = Gravity.CENTER_VERTICAL })
        mainCol.addView(headerLayout)

        val cfg = getThemeConfig(currentTheme)

        val card1 = createCard()
        section1Title = text(tr("sec1"), 13f, Color.CYAN, true).apply { typeface = Typeface.MONOSPACE }
        card1.addView(section1Title)
        
        pickBtnLayout = createCustomButton(tr("btn_pick"), cfg.btnPick.first, cfg.btnPick.second, 1, false) { pick() }
        card1.addView(pickBtnLayout, lp())

        dirBtnLayout = createCustomButton(tr("btn_dir"), cfg.btnDir.first, cfg.btnDir.second, 2, false) { pickFolder() }
        card1.addView(dirBtnLayout, lp())

        revBtnLayout = createCustomButton(tr("btn_rev"), cfg.btnRev.first, cfg.btnRev.second, 1, false) { reversed = !reversed; refresh() }
        card1.addView(revBtnLayout, lp())

        listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(4))
        }
        card1.addView(listContainer, lp())

        infoLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(4))
        }

        pkgIconFrame = FrameLayout(this).apply {
            visibility = View.GONE
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                setColor(cfg.bg)
                cornerRadius = dp(12).toFloat()
                setStroke(dp(2), Color.parseColor(cfg.border))
            }
            elevation = dp(3).toFloat()
        }
        pkgIconView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#20242C"))
                cornerRadius = dp(9).toFloat()
            }
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            adjustViewBounds = true
        }
        pkgIconFrame.addView(pkgIconView, FrameLayout.LayoutParams(dp(72), dp(72), Gravity.CENTER))
        infoLayout.addView(pkgIconFrame, LinearLayout.LayoutParams(dp(80), dp(80)).apply { rightMargin = dp(12) })

        checkView = text("", 11f, Color.CYAN).apply { typeface = Typeface.MONOSPACE }
        infoLayout.addView(checkView, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        
        card1.addView(infoLayout, lp())
        mainCol.addView(card1, lpCard())

        val card2 = createCard()
        section2Title = text(tr("sec2"), 13f, Color.CYAN, true).apply { typeface = Typeface.MONOSPACE }
        card2.addView(section2Title)

        outBtnLayout = createCustomButton(tr("btn_out"), cfg.btnOut.first, cfg.btnOut.second, 2, false) { pickOutput() }
        card2.addView(outBtnLayout, lp())

        outView = text(tr("out_lbl"), 11f, Color.GRAY).apply { 
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(6), 0, dp(8))
        }
        card2.addView(outView, lp())

        val actionLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val goInitialText = if (appMode == "SPLIT") tr("btn_go_split") else tr("btn_go_merge")
        goBtnLayout = createCustomButton(goInitialText, cfg.btnGo.first, cfg.btnGo.second, 0, false) { executeAction() }
        actionLayout.addView(goBtnLayout, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))

        cancelBtnLayout = createCustomButton(tr("btn_cancel"), cfg.btnCancel.first, cfg.btnCancel.second, 0, true) {
            if (processing) { cancelled = true; statusView.text = "Annulation..." }
        }
        actionLayout.addView(cancelBtnLayout, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { leftMargin = dp(8) })
        
        val actionRowLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        actionRowLayout.addView(actionLayout, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))

        rewardChestView = ImageView(this).apply {
            visibility = View.GONE
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        actionRowLayout.addView(rewardChestView, LinearLayout.LayoutParams(dp(44), dp(44)).apply { leftMargin = dp(8) })

        card2.addView(actionRowLayout, lp())

        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progress = 0
            setPadding(0, dp(12), 0, dp(4))
            val resId = resources.getIdentifier("rounded_progress", "drawable", packageName)
            if (resId != 0) {
                progressDrawable = resources.getDrawable(resId, null)
            }
        }
        card2.addView(bar, lp())

        statusView = text(tr("status_ready"), 13f, Color.MAGENTA).apply { setTypeface(Typeface.MONOSPACE, Typeface.BOLD) }
        card2.addView(statusView, lp())

        mainCol.addView(card2, lpCard())

        val card3 = createCard()
        section3Title = text(tr("sec3"), 13f, Color.CYAN, true).apply { typeface = Typeface.MONOSPACE }
        card3.addView(section3Title)

        verifyBox = CheckBox(this).apply {
            text = tr("chk_verify")
            isChecked = true
            textSize = 12f
        }
        card3.addView(verifyBox, lp())

        deleteBox = CheckBox(this).apply {
            text = tr("chk_delete")
            isChecked = false
            textSize = 12f
        }
        card3.addView(deleteBox, lp())
        verifyBox.setOnCheckedChangeListener { _, checked ->
            if (!checked && deleteBox.isChecked) {
                deleteBox.isChecked = false
                toast("La suppression des sources exige une vérification SHA-256.")
            }
        }
        deleteBox.setOnCheckedChangeListener { _, checked ->
            if (checked && !verifyBox.isChecked) {
                verifyBox.isChecked = true
                toast("Vérification SHA-256 activée avant la suppression des sources.")
            }
        }

        hashField = EditText(this).apply {
            hint = tr("hash_hint")
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            textSize = 11f
            typeface = Typeface.MONOSPACE
        }
        card3.addView(hashField, lp())

        hashView = text("", 11f, Color.CYAN).apply { typeface = Typeface.MONOSPACE }
        card3.addView(hashView, lp())

        copyBtnLayout = createCustomButton(tr("btn_copy"), cfg.btnRev.first, cfg.btnRev.second, 0, false) { copyHash() }
        card3.addView(copyBtnLayout, lp())
        mainCol.addView(card3, lpCard())

        rootLayout.addView(mainCol)
        rootFrameLayout.addView(rootLayout, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        var busRes = resources.getIdentifier("fn_bus", "drawable", packageName)
        if (busRes == 0) busRes = resources.getIdentifier("img_fn_bus", "drawable", packageName)
        if (busRes == 0) busRes = resources.getIdentifier("bus", "drawable", packageName)

        if (busRes != 0) {
            busImageView = ImageView(this).apply {
                setImageResource(busRes)
                visibility = View.GONE
            }
            val busLp = FrameLayout.LayoutParams(dp(180), dp(110)).apply {
                gravity = Gravity.TOP or Gravity.START
            }
            rootFrameLayout.addView(busImageView, busLp)
            busImageView?.bringToFront()
        }

        displayHubScreen(rootFrameLayout)
    }

    internal fun syncLanguageFromConverter(selectedLang: String) {
        currentLang = selectedLang
    }

    // Actions exécutées dans l'instance actuelle : ne jamais relancer MainActivity
    // depuis le convertisseur, car le convertisseur est déjà affiché par cette activité.
    override fun onConverterOpenBugReport() {
        returnToConverterAfterAction = false
        showBugReportDialog()
    }

    override fun onConverterCheckUpdates() {
        returnToConverterAfterAction = false
        checkForUpdates()
    }

    override fun onInspectorScreenOpening() {
        stopMainMediaForConverter()
    }

    internal fun returnFromConverterScreen() {
        // Réinitialiser l'état du lecteur du convertisseur avant de restaurer l'écran principal.
        prefs.edit().putBoolean("converter_active", false).apply()
        if (!::rootFrameLayout.isInitialized) {
            showMergerScreen()
            syncAppModeFromPreferences()
            syncThemeFromPreferences(rebuildUi = false)
            applyTheme()
            return
        }
        currentLang = prefs.getString("lang", "fr") ?: "fr"
        displayHubScreen(rootFrameLayout)
        syncAppModeFromPreferences()
        // Appliquer le thème une seule fois : applyTheme() relance déjà le média de fond.
        syncThemeFromPreferences(rebuildUi = false)
        applyTheme()
    }

    private fun showCustomMenu(anchor: View) {
        if (processing) { toast("⚠️ Traitement en cours !"); return }
        val cfg = getThemeConfig(currentTheme)
        HubSharedMenu.show(
            activity = this,
            cardColor = cfg.card,
            borderColor = cfg.border,
            primaryColor = cfg.primaryText,
            labels = HubSharedMenu.Labels(
                title = tr("menu_options"),
                mode = if (appMode == "MERGE") tr("mode_split") else tr("mode_merge"),
                converter = tr("menu_converter"),
                inspector = "🔍 Pkg Inspector",
                universe = tr("menu_universe"),
                language = tr("menu_lang"),
                updates = tr("menu_update"),
                bug = tr("menu_bug"),
                about = tr("menu_about"),
            ),
            includeUniverse = BuildConfig.FLAVOR != "lite",
            onMode = {
                appMode = if (appMode == "MERGE") "SPLIT" else "MERGE"
                prefs.edit().putString("app_mode", appMode).apply()
                if (appMode == "SPLIT") {
                    titleView.text = "⚡ PKG SPLITTER"
                    section1Title.text = tr("sec1_split")
                    statusView.text = tr("status_split_ready")
                } else {
                    titleView.text = tr("app_title")
                    section1Title.text = tr("sec1")
                    statusView.text = tr("status_ready")
                }
                output = null
                outView.text = tr("out_lbl")
                rebuildButtons()
            },
            onConverter = {
                stopMainMediaForConverter()
                showConverterScreen()
            },
            onInspector = { showPkgInspectorScreen() },
            onUniverse = { showThemeDialog() },
            onLanguage = { showLanguageDialog() },
            onUpdates = { checkForUpdates() },
            onBug = { showBugReportDialog() },
            onAbout = { toast("PS PKG Freedom Hub v2.2.0") }
        )
    }

    private fun showBugReportDialog() {
        val cfg = getThemeConfig(currentTheme)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(14))
            background = GradientDrawable().apply {
                setColor(cfg.card)
                cornerRadius = dp(12).toFloat()
                setStroke(dp(2), Color.parseColor(cfg.border))
            }
        }

        val title = TextView(this).apply {
            text = "🐞  ${tr("bug_title").uppercase(Locale.ROOT)}"
            textSize = 15f
            setTextColor(cfg.primaryText)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(12))
        }
        panel.addView(title)

        val descriptionLabel = TextView(this).apply {
            text = if (currentLang == "en") "DESCRIPTION" else "DESCRIPTION DU PROBLÈME"
            textSize = 11f
            setTextColor(cfg.secondaryText)
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(0, 0, 0, dp(6))
        }
        panel.addView(descriptionLabel)

        val description = EditText(this).apply {
            hint = tr("bug_hint")
            minLines = 4
            maxLines = 6
            gravity = Gravity.TOP or Gravity.START
            textSize = 13f
            setTextColor(Color.WHITE)
            setHintTextColor(cfg.dim)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(cfg.bg)
                cornerRadius = dp(7).toFloat()
                setStroke(dp(1), Color.parseColor(cfg.border))
            }
        }
        panel.addView(description, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            bottomMargin = dp(12)
        })

        fun actionButton(label: String, colors: Pair<String, String>, action: () -> Unit): Button {
            return Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    setColor(Color.parseColor(colors.first))
                    cornerRadius = dp(7).toFloat()
                    setStroke(dp(2), Color.parseColor(colors.second))
                }
                setPadding(dp(10), dp(8), dp(10), dp(8))
                setOnClickListener { action() }
            }
        }

        bugScreenshotUri = null
        val screenshotButton = actionButton(
            if (currentLang == "en") "📎 Attach a screenshot" else "📎 Joindre une capture",
            cfg.btnDir
        ) {
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                }, 6
            )
        }
        panel.addView(screenshotButton, LinearLayout.LayoutParams(MATCH_PARENT, dp(44)).apply {
            bottomMargin = dp(4)
        })
        bugScreenshotLabel = TextView(this).apply {
            text = if (currentLang == "en") "No screenshot selected" else "Aucune capture sélectionnée"
            textSize = 11f
            setTextColor(cfg.dim)
            setPadding(dp(4), dp(2), dp(4), dp(8))
        }
        panel.addView(bugScreenshotLabel)

        val dialog = AlertDialog.Builder(this).setView(panel).create()
        lateinit var send: Button
        send = actionButton(
            if (currentLang == "en") "Send" else "Envoyer",
            cfg.btnGo
        ) {
            val report = description.text.toString().trim()
            if (report.isBlank()) {
                description.error = if (currentLang == "en") "Describe the problem" else "Décris le problème"
                return@actionButton
            }
            send.isEnabled = false
            send.text = if (currentLang == "en") "Sending..." else "Envoi en cours..."
            sendBugReport(report, bugScreenshotUri, send, dialog)
        }
        panel.addView(send, LinearLayout.LayoutParams(MATCH_PARENT, dp(48)).apply {
            bottomMargin = dp(6)
        })

        val cancel = actionButton(
            if (currentLang == "en") "Cancel" else "Annuler",
            cfg.btnCancel
        ) { dialog.dismiss() }
        panel.addView(cancel, LinearLayout.LayoutParams(MATCH_PARENT, dp(44)))

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        if (returnToConverterAfterAction || returnToInspectorAfterAction) {
            dialog.setOnDismissListener { finishAndReturnToConverter() }
        }
    }

    private fun sendBugReport(description: String, screenshot: Uri?, sendButton: Button, dialog: AlertDialog) {
        val diagnostics = buildString {
            appendLine("Application : PS PKG Freedom Hub")
            appendLine("Version : ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Édition : ${BuildConfig.FLAVOR}")
            appendLine("Android : ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Appareil : ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Mode : $appMode")
            appendLine("Univers : $currentTheme")
            appendLine("Langue : $currentLang")
        }

        Thread {
            var connection: HttpURLConnection? = null
            try {
                val responseCode: Int
                val responseText: String
                if (screenshot == null) {
                    val noScreenshot = "Aucune capture d'écran n'a été jointe à ce signalement."
                    val payload = org.json.JSONObject().apply {
                        put("token", "RIDA_PKG_HUB_2026_PRIVATE_TOKEN")
                        put("description", description)
                        put("diagnostics", diagnostics)
                        put("fileName", "aucune-capture.txt")
                        put("mimeType", "text/plain")
                        put("screenshotBase64", android.util.Base64.encodeToString(noScreenshot.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP))
                    }
                    val activeConnection = (URL("https://script.google.com/macros/s/AKfycbwmqwamqIUSd5eIpIHy8JBKOPk9pWzHgY1HnVl7qzyjU-6UvtpmKkLdlQu2zWYpMgo/exec").openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 20000
                        readTimeout = 60000
                        doOutput = true
                        instanceFollowRedirects = true
                        setRequestProperty("Accept", "text/plain")
                        setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    }
                    connection = activeConnection
                    activeConnection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                    responseCode = activeConnection.responseCode
                    responseText = try {
                        val stream = if (responseCode in 200..299) activeConnection.inputStream else activeConnection.errorStream
                        stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                    } catch (_: Exception) { "" }
                } else {
                    val imageBytes = contentResolver.openInputStream(screenshot)?.use { it.readBytes() }
                        ?: throw IllegalStateException("Impossible de lire la capture sélectionnée")
                    if (imageBytes.isEmpty()) throw IllegalStateException("La capture sélectionnée est vide")
                    if (imageBytes.size > 5 * 1024 * 1024) throw IllegalStateException("La capture dépasse la limite de 5 Mo")
                    val rawName = getFileName(screenshot).ifBlank { "screenshot.jpg" }
                    val safeName = rawName.replace("\\", "_").replace("\"", "").replace("\r", "").replace("\n", "")
                    val payload = org.json.JSONObject().apply {
                        put("token", "RIDA_PKG_HUB_2026_PRIVATE_TOKEN")
                        put("description", description)
                        put("diagnostics", diagnostics)
                        put("fileName", safeName)
                        put("mimeType", contentResolver.getType(screenshot) ?: "image/jpeg")
                        put("screenshotBase64", android.util.Base64.encodeToString(imageBytes, android.util.Base64.NO_WRAP))
                    }
                    val activeConnection = (URL("https://script.google.com/macros/s/AKfycbwmqwamqIUSd5eIpIHy8JBKOPk9pWzHgY1HnVl7qzyjU-6UvtpmKkLdlQu2zWYpMgo/exec").openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 20000
                        readTimeout = 60000
                        doOutput = true
                        instanceFollowRedirects = true
                        setRequestProperty("Accept", "text/plain")
                        setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    }
                    connection = activeConnection
                    activeConnection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                    responseCode = activeConnection.responseCode
                    responseText = try {
                        val stream = if (responseCode in 200..299) activeConnection.inputStream else activeConnection.errorStream
                        stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                    } catch (_: Exception) { "" }
                }

                ui.post {
                    val success = responseCode in 200..299 && responseText.trim().equals("OK", ignoreCase = true)
                    if (success) {
                        bugScreenshotUri = null
                        bugScreenshotLabel = null
                        dialog.dismiss()
                        toast(if (currentLang == "en") "Report sent successfully." else "Signalement envoyé avec succès")
                    } else {
                        sendButton.isEnabled = true
                        sendButton.text = if (currentLang == "en") "Send" else "Envoyer"
                        val detail = responseText.take(180).ifBlank { "HTTP $responseCode" }
                        toast((if (currentLang == "en") "Sending failed: " else "Échec de l’envoi : ") + detail)
                    }
                }
            } catch (e: Exception) {
                ui.post {
                    sendButton.isEnabled = true
                    sendButton.text = if (currentLang == "en") "Send" else "Envoyer"
                    toast((if (currentLang == "en") "Sending failed: " else "Échec de l’envoi : ") + (e.message ?: "Network error"))
                }
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    private fun checkForUpdates() {
        toast(tr("toast_checking_updates"))
        Thread {
            try {
                val repoUrl = "https://api.github.com/repos/Ridagames/PS-PKG-FREEDOM-HUB/releases/latest"
                val url = URL(repoUrl)
                val conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.setRequestProperty("User-Agent", "PkgMerger-App")
                conn.connectTimeout = 5000

                if (conn.responseCode == 200) {
                    val response = conn.inputStream.bufferedReader().use { it.readText() }
                    val tagMatch = Regex("\"tag_name\"\\s*:\\s*\"([^\"]+)\"").find(response)

                    if (tagMatch != null) {
                        val latestTag = tagMatch.groupValues[1].replace("v", "")
                        val currentVersion = "2.2.0"

                        ui.post {
                            if (isVersionNewer(latestTag, currentVersion)) {
                                showUpdateDialog(latestTag)
                            } else {
                                toast(tr("toast_already_up_to_date"))
                                finishAndReturnToConverter()
                            }
                        }
                    } else {
                        ui.post { toast(tr("toast_no_apk_found")); finishAndReturnToConverter() }
                    }
                } else {
                    ui.post { toast("${tr("toast_server_error")} (${conn.responseCode})."); finishAndReturnToConverter() }
                }
            } catch (e: Exception) {
                ui.post { toast("${tr("toast_check_failed")} : ${e.message}"); finishAndReturnToConverter() }
            }
        }.start()
    }

    private fun isVersionNewer(remote: String, local: String): Boolean {
        try {
            val rParts = remote.split(".").map { it.toIntOrNull() ?: 0 }
            val lParts = local.split(".").map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(rParts.size, lParts.size)) {
                val r = rParts.getOrNull(i) ?: 0
                val l = lParts.getOrNull(i) ?: 0
                if (r > l) return true
                if (r < l) return false
            }
        } catch (_: Exception) {}
        return false
    }

    private fun showUpdateDialog(newVersion: String) {
        val cfg = getThemeConfig(currentTheme)
        val dialogView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = GradientDrawable().apply {
                setColor(cfg.card)
                cornerRadius = dp(10).toFloat()
                setStroke(dp(2), Color.parseColor(cfg.border))
            }
        }
        val titleTv = TextView(this).apply {
            text = "🎉 Mise à jour disponible (v$newVersion) !"
            textSize = 14f
            setTextColor(cfg.primaryText)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(8))
        }
        dialogView.addView(titleTv)

        val msgTv = TextView(this).apply {
            text = "Une nouvelle version est disponible. Quelle version souhaites-tu télécharger ?"
            textSize = 12f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(12))
        }
        dialogView.addView(msgTv)

        val btnFull = Button(this).apply {
            text = "⭐ Version Full (Avec univers)"
            setTextColor(cfg.primaryText)
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener {
                val fullUrl = "https://github.com/Ridagames/Pkg-merge/releases/latest/download/PkgMerger-v${newVersion}-full.apk"
                downloadAndInstallApk(fullUrl)
            }
        }
        dialogView.addView(btnFull, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val btnLite = Button(this).apply {
            text = "⚡ Version Lite (Allégée sans univers)"
            setTextColor(Color.CYAN)
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener {
                val liteUrl = "https://github.com/Ridagames/Pkg-merge/releases/latest/download/PkgMerger-v${newVersion}-lite.apk"
                downloadAndInstallApk(liteUrl)
            }
        }
        dialogView.addView(btnLite, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val btnLater = Button(this).apply {
            text = "Plus tard"
            setTextColor(Color.GRAY)
            textSize = 11f
            setBackgroundColor(Color.TRANSPARENT)
        }
        dialogView.addView(btnLater, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        btnLater.setOnClickListener { dialog.dismiss() }
        dialog.show()
        if (returnToConverterAfterAction || returnToInspectorAfterAction) {
            dialog.setOnDismissListener { finishAndReturnToConverter() }
        }
    }

    private fun finishAndReturnToConverter() {
        if (returnToInspectorAfterAction) {
            returnToInspectorAfterAction = false
            returnToConverterAfterAction = false
            showPkgInspectorScreen()
            return
        }
        returnToConverterAfterAction = false
    }

    private fun downloadAndInstallApk(apkUrl: String) {
        toast("📥 Téléchargement en cours...")
        Thread {
            try {
                val url = URL(apkUrl)
                val conn = url.openConnection() as HttpURLConnection
                conn.connect()
                
                val apkFile = File(getExternalFilesDir(null), "update.apk")
                if (apkFile.exists()) apkFile.delete()

                conn.inputStream.use { input ->
                    FileOutputStream(apkFile).use { output ->
                        input.copyTo(output)
                    }
                }

                ui.post {
                    toast("✅ Téléchargement terminé.")
                    installApk(apkFile)
                }
            } catch (e: Exception) {
                ui.post { toast("❌ Erreur de téléchargement : ${e.message}") }
            }
        }.start()
    }

    private fun installApk(file: File) {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                val uri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    FileProvider.getUriForFile(this@MainActivity, "$packageName.fileprovider", file)
                } else {
                    Uri.fromFile(file)
                }
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        } catch (e: Exception) {
            toast("Erreur d'installation : ${e.message}")
        }
    }

    private fun showThemeDialog() {
        val cfg = getThemeConfig(currentTheme)
        HubSharedMenu.showUniversePicker(
            activity = this,
            cardColor = cfg.card,
            borderColor = cfg.border,
            primaryColor = cfg.primaryText,
            currentTheme = currentTheme,
            currentLanguage = currentLang
        ) { selected ->
            if (selected != currentTheme) {
                try { musicPlayer?.stop(); musicPlayer?.release() } catch (_: Exception) {}
                musicPlayer = null
                currentTheme = selected
                prefs.edit().putString("theme", currentTheme).apply()
                rewardChestView?.visibility = View.GONE
                // Un changement d'univers repart toujours au début de ses propres médias.
                themeVideoResumePositionMs = 0
                themeMusicResumePositionMs = 0
                applyTheme()
            }
        }
    }

    private fun showLanguageDialog() {
        val cfg = getThemeConfig(currentTheme)
        HubSharedMenu.showLanguagePicker(
            activity = this,
            cardColor = cfg.card,
            borderColor = cfg.border,
            primaryColor = cfg.primaryText,
            currentLanguage = currentLang
        ) { selectedLang ->
            if (selectedLang != currentLang) {
                prefs.edit().putString("lang", selectedLang).apply()
                currentLang = selectedLang
                showRestartPrompt()
            }
        }
    }

    internal fun showRestartPrompt(onLater: (() -> Unit)? = null, reopenConverter: Boolean = isConverterScreenVisible()) {
        val cfg = getThemeConfig(currentTheme)
        val restartMsg = when (currentLang) {
            "en" -> "Please restart the application to apply changes."
            "es" -> "Reinicia la aplicación para aplicar los cambios."
            "pt" -> "Reinicie o aplicativo para aplicar as alterações."
            "de" -> "Bitte starte die App neu, um die Änderungen zu übernehmen."
            else -> "Veuillez redémarrer l'application pour appliquer les changements."
        }
        val restartBtn = when (currentLang) {
            "en" -> "Restart"
            "es" -> "Reiniciar"
            "pt" -> "Reiniciar"
            "de" -> "Neustart"
            else -> "Redémarrer"
        }
        val cancelBtn = when (currentLang) {
            "en" -> "Later"
            "es" -> "Más tarde"
            "pt" -> "Mais tarde"
            "de" -> "Später"
            else -> "Plus tard"
        }

        val dialogView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = GradientDrawable().apply {
                setColor(cfg.card)
                cornerRadius = dp(10).toFloat()
                setStroke(dp(2), Color.parseColor(cfg.border))
            }
        }

        val titleTv = TextView(this).apply {
            text = "🌐 ${tr("menu_btn")}"
            textSize = 14f
            setTextColor(cfg.primaryText)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(8))
        }
        dialogView.addView(titleTv)

        val msgTv = TextView(this).apply {
            text = restartMsg
            textSize = 12f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(12))
        }
        dialogView.addView(msgTv)

        val btnLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val btnCancel = Button(this).apply {
            text = cancelBtn
            setTextColor(Color.WHITE)
            textSize = 12f
            setBackgroundColor(Color.TRANSPARENT)
        }
        val btnRestart = Button(this).apply {
            text = restartBtn
            setTextColor(cfg.primaryText)
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setBackgroundColor(Color.TRANSPARENT)
        }
        btnLayout.addView(btnCancel)
        btnLayout.addView(btnRestart)
        dialogView.addView(btnLayout)

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .setCancelable(false)
            .create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        btnCancel.setOnClickListener {
            dialog.dismiss()
            if (onLater != null) onLater() else applyTheme()
        }
        btnRestart.setOnClickListener {
            // Mémoriser l'écran avant de relancer l'application.
            // Le nouveau MainActivity consommera ce marqueur une seule fois.
            prefs.edit().putBoolean("reopen_converter_after_restart", reopenConverter).apply()
            val intent = baseContext.packageManager.getLaunchIntentForPackage(baseContext.packageName)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent)
                finish()
            } else {
                prefs.edit().remove("reopen_converter_after_restart").apply()
                toast("Impossible de redémarrer l'application.")
            }
        }
        dialog.show()
    }

    private fun lp() = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) }
    private fun lpCard() = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12); bottomMargin = dp(4) }

    private fun createCard(): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        cardViews.add(card)
        return card
    }

    private fun styledHubInfo(raw:String):CharSequence {
        val out=SpannableStringBuilder(raw)
        val accent=getThemeConfig(currentTheme).secondaryText
        raw.split("\n").forEachIndexed { index,line ->
            val start=raw.split("\n").take(index).sumOf { it.length+1 }
            val split=line.indexOf(':')
            if(split>0) {
                out.setSpan(StyleSpan(Typeface.BOLD),start,start+split,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.setSpan(ForegroundColorSpan(accent),start,start+split,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            } else if(index==0 && line.isNotBlank()) {
                out.setSpan(StyleSpan(Typeface.BOLD),start,start+line.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.setSpan(ForegroundColorSpan(accent),start,start+line.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        return out
    }

    private fun text(t: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = t
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(2), 0, dp(2))
        }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()

    private fun pick() {
        startActivityForResult(
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }, 1
        )
    }

    private fun pickFolder() {
        startActivityForResult(
            Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }, 3
        )
    }

    private fun pickOutput() {
        if (uris.isEmpty()) {
            toast("Choisis d'abord les sources !")
            return
        }
        if (appMode == "SPLIT") {
            startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }, 5
            )
        } else {
            val rawName = suggestName()
            val baseName = if (rawName.lowercase().endsWith(".pkg")) rawName.substringBeforeLast(".") else rawName
            startActivityForResult(
                Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/octet-stream"
                    putExtra(Intent.EXTRA_TITLE, "$baseName.pkg")
                }, 4
            )
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (res != RESULT_OK) return

        if (req == 6) {
            val selectedImage = data?.data ?: return
            try {
                contentResolver.takePersistableUriPermission(selectedImage, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {}
            bugScreenshotUri = selectedImage
            bugScreenshotLabel?.text = "✓ ${getFileName(selectedImage)}"
            return
        }

        if (req == 1) {
            val selectedUris = ArrayList<Uri>()
            val clip = data?.clipData
            if (clip != null) {
                for (i in 0 until clip.itemCount) selectedUris.add(clip.getItemAt(i).uri)
            } else {
                data?.data?.let { selectedUris.add(it) }
            }
            val requestId = ++selectionRequestId
            uris.clear(); names.clear(); sizes.clear()
            synchronized(pkgInfoCache) { pkgInfoCache.clear(); pkgInfoLoading.clear() }
            reversed = false
            rewardChestView?.visibility = View.GONE
            listContainer.removeAllViews()
            checkView.text = "Lecture des fichiers sélectionnés…"
            pkgInfoWorker.execute {
                var rejectedCount = 0
                val selected = selectedUris.mapNotNull { uri ->
                    val name = getFileName(uri)
                    if (!isPkgFile(name)) {
                        rejectedCount++
                        null
                    } else {
                        persist(uri)
                        Triple(uri, name, getMetadataSize(uri))
                    }
                }
                ui.post {
                    if (requestId == selectionRequestId && !isFinishing) {
                        uris.clear(); names.clear(); sizes.clear()
                        selected.forEach { (uri, name, fileSize) ->
                            uris.add(uri); names.add(name); sizes.add(fileSize)
                        }
                        refresh()
                        if (rejectedCount > 0) {
                            toast("Format non autorisé. Le Splitter/Fusion accepte uniquement les fichiers PKG et leurs parties.")
                        }
                    }
                }
            }
        } else if (req == 2 || req == 4) {
            val u = data?.data ?: return
            persist(u, true)
            output = u
            if (::outView.isInitialized) {
                outView.text = "Sortie : ${u.lastPathSegment}"
            }
        } else if (req == 3 || req == 5) {
            val tree = data?.data ?: return
            try {
                contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            } catch (_: Exception) {}
            if (req == 5) {
                output = tree
                if (::outView.isInitialized) outView.text = "Dossier de sortie défini"
            } else {
                loadTree(tree)
            }
        }
    }

    private fun isPkgFile(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return lower.endsWith(".pkg") ||
            Regex("""\.pkg\.\d+$""").containsMatchIn(lower) ||
            Regex("""[_-]\d+\.pkg$""").containsMatchIn(lower)
    }

    private fun getFileName(u: Uri): String {
        var n = "game.pkg"
        try {
            contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                val ni = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && ni >= 0 && !cursor.isNull(ni)) cursor.getString(ni)?.let { if (it.isNotBlank()) n = it }
            }
        } catch (_: Exception) {}
        return n
    }

    private fun getMetadataSize(u: Uri): Long {
        return try {
            contentResolver.query(u, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                val column = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst() && column >= 0 && !cursor.isNull(column)) cursor.getLong(column).coerceAtLeast(0L) else 0L
            } ?: 0L
        } catch (_: Exception) { 0L }
    }

    private fun loadTree(tree: Uri) {
        val requestId = ++selectionRequestId
        Thread {
            val foundUris = ArrayList<Uri>()
            val foundNames = ArrayList<String>()
            val foundSizes = ArrayList<Long>()
            var failure: String? = null
            try {
                val rootId = DocumentsContract.getTreeDocumentId(tree)
                val pending = java.util.ArrayDeque<Pair<String, String>>()
                val visited = HashSet<String>()
                pending.addLast(rootId to "")
                val columns = arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_MIME_TYPE
                )
                while (pending.isNotEmpty()) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedException("Parcours annulé")
                    val (parentId, parentPath) = pending.removeFirst()
                    if (!visited.add(parentId)) continue
                    val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
                    contentResolver.query(children, columns, null, null, null)?.use { cursor ->
                        while (cursor.moveToNext()) {
                            if (Thread.currentThread().isInterrupted) throw InterruptedException("Parcours annulé")
                            val id = cursor.getString(0) ?: continue
                            val name = cursor.getString(1)?.takeIf { it.isNotBlank() } ?: continue
                            val mime = cursor.getString(3).orEmpty()
                            val relativePath = if (parentPath.isBlank()) name else "$parentPath/$name"
                            if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                                pending.addLast(id to relativePath)
                            } else if (isPkgFile(name)) {
                                val fileSize = if (cursor.isNull(2)) 0L else cursor.getLong(2).coerceAtLeast(0L)
                                foundUris.add(DocumentsContract.buildDocumentUriUsingTree(tree, id))
                                foundNames.add(relativePath)
                                foundSizes.add(fileSize)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                failure = e.message ?: e.javaClass.simpleName
            }
            ui.post {
                if (requestId != selectionRequestId || isFinishing || isDestroyed) return@post
                uris.clear()
                names.clear()
                sizes.clear()
                pkgInfoCache.clear()
                uris.addAll(foundUris)
                names.addAll(foundNames)
                sizes.addAll(foundSizes)
                reversed = false
                rewardChestView?.visibility = View.GONE
                if (failure != null) toast("Parcours du dossier incomplet : $failure")
                refresh()
            }
        }.start()
    }

    private fun persist(u: Uri, write: Boolean = false) {
        try {
            var f = Intent.FLAG_GRANT_READ_URI_PERMISSION
            if (write) f = f or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            contentResolver.takePersistableUriPermission(u, f)
        } catch (_: Exception) {}
    }

    private fun add(u: Uri) {
        persist(u)
        val n = getFileName(u)
        val s = getMetadataSize(u)
        uris.add(u); names.add(n); sizes.add(s)
    }

    private fun removeAt(index: Int) {
        if (index in uris.indices) {
            uris.removeAt(index)
            names.removeAt(index)
            sizes.removeAt(index)
            rewardChestView?.visibility = View.GONE
            refresh()
        }
    }

    private data class PkgInfo(val console: String, val valid: Boolean, val contentId: String, val region: String, val icon: Bitmap? = null, val title: String = "", val titleId: String = "", val version: String = "", val firmware: String = "", val sdk: String = "", val details: List<String> = emptyList())

    private fun cachedPkgInfo(u: Uri): PkgInfo? = synchronized(pkgInfoCache) { pkgInfoCache[u.toString()] }

    private fun requestPkgInfo(uri: Uri) {
        val key = uri.toString()
        val shouldStart = synchronized(pkgInfoCache) {
            pkgInfoCache.containsKey(key) || !pkgInfoLoading.add(key)
        }
        if (shouldStart) return
        pkgInfoWorker.execute {
            val header = try { PkgInspector.inspect(applicationContext, uri) } catch (_: Throwable) {
                PkgInspector.Info(false, "Invalide", "", "Inconnue", 0L)
            }
            val forge = try { DumpForgeInspector.inspectFile(applicationContext, uri, "pkg") } catch (_: Throwable) { null }
            val result = if (forge != null) {
                PkgInfo(
                    forge.platform.takeIf { it != "Inconnue" } ?: header.platform,
                    header.valid || forge.contentId.isNotBlank(),
                    forge.contentId.ifBlank { header.contentId },
                    forge.region.takeIf { it != "Inconnue" } ?: header.region,
                    null, forge.title, forge.titleId, forge.version, forge.firmware, forge.sdk, forge.details
                )
            } else {
                PkgInfo(if (header.valid) header.platform else "Invalide", header.valid, header.contentId, header.region, null)
            }
            synchronized(pkgInfoCache) {
                pkgInfoCache[key] = result
                pkgInfoLoading.remove(key)
            }
            ui.post { if (!isFinishing && !isDestroyed && uris.any { it.toString() == key }) refresh() }
        }
    }
    private fun applyPkgIconBitmap(bitmap:Bitmap) {
        val ps3Landscape=bitmap.width==320 && bitmap.height==176
        pkgIconView.setImageBitmap(bitmap)
        val frameWidth=if(ps3Landscape) dp(120) else dp(80)
        val frameHeight=if(ps3Landscape) dp(70) else dp(80)
        val frameParams=pkgIconFrame.layoutParams as? LinearLayout.LayoutParams
            ?: LinearLayout.LayoutParams(frameWidth,frameHeight)
        frameParams.width=frameWidth
        frameParams.height=frameHeight
        pkgIconFrame.layoutParams=frameParams
        pkgIconView.layoutParams=FrameLayout.LayoutParams(
            if(ps3Landscape) dp(112) else dp(72),
            if(ps3Landscape) dp(62) else dp(72),
            Gravity.CENTER
        )
        pkgIconView.scaleType=ImageView.ScaleType.FIT_CENTER
    }

    private fun requestPkgIcon(uri: Uri, target: ImageView) {
        val key = uri.toString()
        var cached: Bitmap? = null
        var startLoading = false
        synchronized(pkgIconCache) {
            cached = pkgIconCache[key]
            if (cached == null) {
                val targets = pkgIconTargets.getOrPut(key) { ArrayList() }
                if (targets.none { it.get() === target }) targets.add(WeakReference(target))
                startLoading = pkgIconLoading.add(key)
            }
        }
        val cachedBitmap = cached
        if (cachedBitmap != null) {
            if(target===pkgIconView) applyPkgIconBitmap(cachedBitmap) else target.setImageBitmap(cachedBitmap)
            return
        }
        if (!startLoading) return
        pkgIconWorker.execute {
            val bitmap = extractPkgIcon(uri)
            val targets = synchronized(pkgIconCache) {
                if (bitmap != null) pkgIconCache[key] = bitmap
                pkgIconLoading.remove(key)
                pkgIconTargets.remove(key)?.mapNotNull { it.get() } ?: emptyList()
            }
            ui.post {
                if (bitmap != null) {
                    targets.forEach { imageView ->
                        if (imageView.parent != null) { if(imageView===pkgIconView) applyPkgIconBitmap(bitmap) else imageView.setImageBitmap(bitmap) }
                    }
                }
            }
        }
    }

    private fun extractPkgIcon(u: Uri): Bitmap? {
        // Première tentative : jaquette fournie directement par Dump Forge (PS4/PS5).
        val remotePath = "flink://8f31a9d2c4e647b0a15d9c3e7f2a6b40/__source__/source.pkg"
        val adapter = try { SafSourceAdapter(this, u, "__source__/source.pkg") } catch (_: Exception) { return null }
        val result = try { NativeEngine.extractCover(remotePath, adapter) } catch (_: Exception) { "" } finally { adapter.close() }
        val encoded = result.removePrefix("OK:").takeIf { result.startsWith("OK:") }
        var imageBytes: ByteArray? = decodePngDataUrl(encoded)

        // Certains PKG PS3 exposent ICON0.PNG comme entrée du package plutôt que
        // comme champ "cover". Leur contenu doit passer par le déchiffreur NPDRM PS3.
        var isPs3Package = false
        if (imageBytes == null) {
            val info = DumpForgeInspector.inspectFile(this, u, "pkg")
            isPs3Package = info?.platform == "PS3"
            val icon = info?.files?.firstOrNull {
                val name = it.path.substringAfterLast('/').substringAfterLast('\\')
                name.equals("ICON0.PNG", true) || name.equals("PIC0.PNG", true)
            }
            if (icon != null && icon.size in 1..(8L * 1024L * 1024L)) {
                imageBytes = if (isPs3Package) {
                    DumpForgeInspector.readPs3Item(this, u, "pkg", icon.path)
                } else {
                    DumpForgeInspector.readRange(this, u, "pkg", icon.path, 0L, icon.size.toInt())
                }
            }
        }

        // Compatibilité avec les chemins racine courants des PKG PS3.
        if (imageBytes == null) {
            for (candidate in listOf("ICON0.PNG", "icon0.png", "PS3_GAME/ICON0.PNG", "USRDIR/ICON0.PNG")) {
                imageBytes = if (isPs3Package) {
                    DumpForgeInspector.readPs3Item(this, u, "pkg", candidate)
                } else {
                    DumpForgeInspector.readRange(this, u, "pkg", candidate, 0L, 4 * 1024 * 1024)
                }
                if (imageBytes != null) break
            }
        }
        val bytes = imageBytes ?: return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth !in 48..8192 || bounds.outHeight !in 48..8192 || bounds.outWidth.toLong() * bounds.outHeight.toLong() > 16_000_000L) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 512) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (_: Exception) { null }
    }

    private fun decodePngDataUrl(dataUrl: String?): ByteArray? {
        if (dataUrl.isNullOrBlank()) return null
        val comma = dataUrl.indexOf(',')
        if (!dataUrl.startsWith("data:image/png;base64,") || comma < 0) return null
        return try {
            Base64.decode(dataUrl.substring(comma + 1), Base64.DEFAULT).takeIf { it.isNotEmpty() && it.size <= 8 * 1024 * 1024 }
        } catch (_: Exception) { null }
    }

    private fun refresh() {
        if (!::listContainer.isInitialized) return
        listContainer.removeAllViews()

        val cfg = getThemeConfig(currentTheme)

        if (uris.isEmpty()) {
            val emptyMsg = when (currentLang) {
                "en" -> "NO FILES SELECTED"
                "es" -> "NINGÚN ARCHIVO SELECCIONADO"
                "pt" -> "NENHUM ARQUIVO SELECIONADO"
                "de" -> "KEINE DATEIEN AUSGEWÄHLT"
                else -> "AUCUN FICHIER SÉLECTIONNÉ"
            }
            listContainer.addView(text(emptyMsg, 11f, cfg.dim).apply { typeface = Typeface.MONOSPACE })
            checkView.text = ""
            pkgIconGlowAnimator?.cancel()
            pkgIconGlowAnimator = null
            pkgIconView.setImageDrawable(null)
            pkgIconFrame.visibility = View.GONE
            return
        }

        val order = order()
        val total = order.sumOf { sizes[it] }
        val info = cachedPkgInfo(uris[order[0]])
        if (info == null) requestPkgInfo(uris[order[0]])

        val orderWord = if (reversed) "inversé" else "croissant"
        val partsWord = "partie(s)"

        val summaryView = text("${order.size} $partsWord • ${fmt(total)} • Order $orderWord", 12f, cfg.primaryText, true).apply { typeface = Typeface.MONOSPACE }
        listContainer.addView(summaryView)

        order.forEachIndexed { i, idx ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(12), dp(8), dp(12), dp(8))
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply {
                    setColor(cfg.bg)
                    cornerRadius = dp(6).toFloat()
                    setStroke(dp(1), Color.parseColor(cfg.border))
                }
            }

            val itemInfo = cachedPkgInfo(uris[idx])
            if (itemInfo == null) requestPkgInfo(uris[idx])
            val iconUri = uris[idx]
            val iconKey = iconUri.toString()
            val cachedIcon = synchronized(pkgIconCache) { pkgIconCache[iconKey] } ?: itemInfo?.icon
            val cover = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#20242C"))
                    cornerRadius = dp(9).toFloat()
                }
                clipToOutline = true
                outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                if (cachedIcon != null) setImageBitmap(cachedIcon)
            }
            row.addView(cover, LinearLayout.LayoutParams(dp(54), dp(54)).apply { rightMargin = dp(10) })
            if (cachedIcon == null) requestPkgIcon(iconUri, cover)
            val itemText = TextView(this).apply {
                val platform = if (itemInfo?.valid == true) " • ${itemInfo.console}" else if (itemInfo == null) " • Analyse…" else ""
                text = "[${i + 1}] ${names[idx]}\n↳ ${fmt(sizes[idx])}$platform"
                textSize = 11f
                setTextColor(Color.WHITE)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setLineSpacing(dp(2).toFloat(),1.02f)
            }
            row.addView(itemText, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))

            val deleteBtn = TextView(this).apply {
                text = "🚫"
                textSize = 17f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = null
                setPadding(dp(8), dp(8), dp(8), dp(8))
                setOnClickListener {
                    if (processing) { toast("⚠️ Traitement en cours !"); return@setOnClickListener }
                    removeAt(idx)
                }
            }
            row.addView(deleteBtn, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))

            val marginLp = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                topMargin = dp(4)
                bottomMargin = dp(4)
            }
            listContainer.addView(row, marginLp)
        }

        if (info?.valid == true) {
            pkgIconView.setImageDrawable(null)
            pkgIconFrame.visibility = View.VISIBLE
            requestPkgIcon(uris[order[0]], pkgIconView)
            pkgIconGlowAnimator?.cancel()
            pkgIconGlowAnimator = ValueAnimator.ofArgb(Color.parseColor(cfg.border), Color.WHITE).apply {
                duration = 950L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                addUpdateListener { animator ->
                    (pkgIconFrame.background as? GradientDrawable)?.setStroke(dp(2), animator.animatedValue as Int)
                    pkgIconFrame.invalidate()
                }
                start()
            }
        } else {
            pkgIconGlowAnimator?.cancel()
            pkgIconGlowAnimator = null
            pkgIconView.setImageDrawable(null)
            pkgIconFrame.visibility = View.GONE
        }

        checkView.text = styledHubInfo(when {
            info == null -> "Analyse du PKG…"
            info.valid -> buildString {
                append("► PKG ").append(info.console).append(" DETECTED\n")
                if (info.title.isNotBlank()) append("• JEU: ").append(info.title).append("\n")
                if (info.titleId.isNotBlank()) append("• TITLE ID: ").append(info.titleId).append("\n")
                if (info.contentId.isNotEmpty()) append("• CID: ").append(info.contentId).append("\n")
                append("• REGION: ").append(info.region)
                if (info.version.isNotBlank()) append("\n• VERSION: ").append(info.version)
                if (info.firmware.isNotBlank()) append("\n• FIRMWARE: ").append(info.firmware)
                if (info.sdk.isNotBlank()) append("\n• SDK: ").append(info.sdk)
                info.details.take(4).forEach { append("\n• ").append(it) }
            }
            else -> tr("invalid_pkg_header")
        })
    }

    private fun order(): List<Int> {
        val o = uris.indices.sortedWith { a, b -> naturalCompare(names[a], names[b]) }
        return if (reversed) o.reversed() else o
    }

    private fun executeAction() {
        if (uris.isEmpty()) {
            toast("Sélectionne d'abord des fichiers.")
            return
        }
        if (output == null) {
            toast("Définis d'abord l'emplacement de sortie !")
            return
        }
        if (appMode == "SPLIT") {
            splitPkg()
        } else {
            mergePkg()
        }
    }

    private fun computeSha256(u: Uri): String? {
        return try {
            val input = contentResolver.openInputStream(u) ?: return null
            val digest = MessageDigest.getInstance("SHA-256")
            input.use {
                val buffer = ByteArray(1024 * 1024)
                var zeroReads = 0
                while (true) {
                    if (cancelled || Thread.currentThread().isInterrupted) throw InterruptedException("Calcul SHA-256 annulé")
                    val n = it.read(buffer)
                    if (n < 0) break
                    if (n == 0) {
                        zeroReads++
                        if (zeroReads >= 8) throw IOException("Le fournisseur SAF ne fournit aucune donnée pendant le calcul SHA-256")
                        Thread.sleep(10L)
                        continue
                    }
                    zeroReads = 0
                    digest.update(buffer, 0, n)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (e: InterruptedException) {
            throw e
        } catch (_: Exception) { null }
    }

    private fun computeCombinedSha256(files: List<Uri>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(1024 * 1024)
        files.forEach { uri ->
            if (cancelled || Thread.currentThread().isInterrupted) throw InterruptedException("Calcul SHA-256 annulé")
            val input = contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Lecture impossible pour ${getFileName(uri)}")
            input.use { stream ->
                var zeroReads = 0
                while (true) {
                    if (cancelled || Thread.currentThread().isInterrupted) throw InterruptedException("Calcul SHA-256 annulé")
                    val n = stream.read(buffer)
                    if (n < 0) break
                    if (n == 0) {
                        zeroReads++
                        if (zeroReads >= 8) throw IOException("Le fournisseur SAF ne fournit aucune donnée pendant le calcul SHA-256")
                        Thread.sleep(10L)
                        continue
                    }
                    zeroReads = 0
                    digest.update(buffer, 0, n)
                }
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun computeChannelRangeSha256(channel: java.nio.channels.FileChannel, start: Long, length: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = java.nio.ByteBuffer.allocate(1024 * 1024)
        var position = start
        var remaining = length
        while (remaining > 0L) {
            if (cancelled || Thread.currentThread().isInterrupted) throw InterruptedException("Calcul SHA-256 annulé")
            buffer.clear()
            buffer.limit(minOf(buffer.capacity().toLong(), remaining).toInt())
            var n = 0
            var zeroReads = 0
            while (n == 0) {
                if (cancelled || Thread.currentThread().isInterrupted) throw InterruptedException("Calcul SHA-256 annulé")
                n = channel.read(buffer, position)
                if (n < 0) throw IllegalStateException("Lecture source incomplète pendant le SHA-256")
                if (n == 0) {
                    zeroReads++
                    if (zeroReads >= 8) throw IllegalStateException("Le fournisseur SAF ne fournit aucune donnée pendant le SHA-256")
                    Thread.sleep(10L)
                }
            }
            digest.update(buffer.array(), 0, n)
            position += n
            remaining -= n
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun splitPkg() {
        val treeUri = output ?: return
        if (uris.size != 1) { toast("Le découpage nécessite un seul fichier PKG."); return }
        val sourceUri = uris[0]
        val verify = verifyBox.isChecked
        val deleteSourcesAfterSuccess = deleteBox.isChecked
        processing = true
        cancelled = false
        goBtnLayout.isEnabled = false
        cancelBtnLayout.isEnabled = true
        rewardChestView?.visibility = View.GONE
        bar.progress = 0
        statusView.text = "Découpage en cours…"
        ConverterForegroundService.startOperation(this, "PS PKG Freedom Hub — Découpage", "Préparation du fichier source…")

        Thread {
            val created = ArrayList<DocumentFile>()
            var success = false
            var failure: String? = null
            var sourceHash: String? = null
            try {
                val sourceInfo = PkgInspector.inspect(applicationContext, sourceUri)
                if (!sourceInfo.valid) throw IllegalStateException("En-tête PKG PS3/PS4/PS5 non reconnu.")
                persist(sourceUri, false)
                persist(treeUri, true)
                val folder = DocumentFile.fromTreeUri(this, treeUri)
                    ?: throw IllegalStateException("Dossier de sortie inaccessible")
                val original = getFileName(sourceUri)
                val base = original.substringBeforeLast(".", original)
                    .replace(Regex("[^A-Za-z0-9._-]"), "_").take(80).ifBlank { "package" }
                val descriptor = contentResolver.openFileDescriptor(sourceUri, "r")
                    ?: throw IllegalStateException("Ouverture de la source impossible")
                ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
                        val channel = input.channel
                        val total = size(sourceUri)
                        if (total <= 0L) throw IllegalStateException("Taille de la source indisponible ou fichier vide")
                        val descriptorSize = channel.size()
                        if (descriptorSize > 0L && descriptorSize != total) {
                            throw IllegalStateException("La taille du descripteur ne correspond pas aux métadonnées du fichier source")
                        }
                        val maxPartSize = 3_900_000_000L
                        var written = 0L
                        var index = 0
                        var lastPush = 0L
                        while (written < total && !cancelled) {
                            val partStart = written
                            val targetSize = minOf(maxPartSize, total - written)
                            val partName = "${base}_${String.format(Locale.US, "%02d", index)}.pkg"
                            if (folder.findFile(partName) != null) {
                                throw IllegalStateException("Un fichier existe déjà dans le dossier de sortie : $partName")
                            }
                            val part = folder.createFile("application/octet-stream", partName)
                                ?: throw IllegalStateException("Création de $partName impossible")
                            created.add(part)
                            if (folder.listFiles().count { it.name == partName } > 1) {
                                throw IllegalStateException("Le fournisseur SAF a créé plusieurs fichiers portant le nom $partName")
                            }
                            var partWritten = 0L
                            val outPfd = contentResolver.openFileDescriptor(part.uri, "w")
                                ?: throw IllegalStateException("Ouverture de $partName impossible")
                            ParcelFileDescriptor.AutoCloseOutputStream(outPfd).use { outputStream ->
                                    val outChannel = outputStream.channel
                                    while (partWritten < targetSize && !cancelled) {
                                        val chunk = minOf(targetSize - partWritten, 16L * 1024L * 1024L)
                                        val n = transferSafRange(channel, outChannel, written, partWritten, chunk)
                                        written = Math.addExact(written, n)
                                        partWritten = Math.addExact(partWritten, n)
                                        val now = System.currentTimeMillis()
                                        if (now - lastPush > 250L) {
                                            lastPush = now
                                            val current = written
                                            val pct = (current.toDouble() * 100.0 / total.toDouble()).toInt().coerceIn(0, 100)
                                            ui.post { bar.progress = pct * 10; statusView.text = "${fmt(current)} / ${fmt(total)} ($pct%)" }
                                            if (now - lastNotifTime > 2000L || pct == 100) {
                                                lastNotifTime = now
                                                updateProgressNotif("Découpage : $pct%", pct)
                                                ConverterForegroundService.updateOperation(applicationContext, "PS PKG Freedom Hub — Découpage", "Découpage en cours", pct, "${fmt(current)} / ${fmt(total)}")
                                            }
                                        }
                                    }
                                    outChannel.force(true)
                            }
                            if (cancelled) throw InterruptedException("Découpage annulé")
                            if (partWritten != targetSize) throw IllegalStateException("Taille incorrecte pour $partName")
                            if (verify) {
                                val expected = computeChannelRangeSha256(channel, partStart, partWritten)
                                val actual = computeSha256(part.uri)
                                    ?: throw IllegalStateException("Relecture impossible pour $partName")
                                if (!expected.equals(actual, ignoreCase = true)) {
                                    throw IllegalStateException("SHA-256 différent pour $partName : partie corrompue")
                                }
                                val actualSize = size(part.uri)
                                if (actualSize > 0L && actualSize != partWritten) throw IllegalStateException("Taille relue incorrecte pour $partName")
                            }
                            index++
                        }
                        if (cancelled) throw InterruptedException("Découpage annulé")
                        if (written != total) throw IllegalStateException("Découpage incomplet : $written / $total octets")
                }
                if (verify) sourceHash = computeSha256(sourceUri)
                    ?: throw IllegalStateException("Calcul du SHA-256 source impossible")
                success = true
            } catch (e: Exception) {
                failure = e.message ?: e.javaClass.simpleName
                val leftovers = created.filterNot { runCatching { it.delete() }.getOrDefault(false) }
                    .mapNotNull { it.name }
                if (leftovers.isNotEmpty()) {
                    failure = (failure ?: "Échec du découpage") + " • Nettoyage incomplet, fichiers restants : " + leftovers.joinToString(", ")
                }
            }
            val deletedSourceCount = if (success && deleteSourcesAfterSuccess) deleteSourceDocuments(listOf(sourceUri)) else 0
            ConverterForegroundService.updateOperation(applicationContext, "PS PKG Freedom Hub — Découpage", if (success) "Découpage terminé" else "Découpage interrompu", if (success) 100 else 0, failure ?: "Opération terminée")
            ConverterForegroundService.finishOperation(applicationContext)
            ui.post {
                processing = false
                doneUi()
                if (success) {
                    bar.progress = 1000
                    lastHash = sourceHash
                    hashView.text = if (sourceHash != null) "SHA-256 (Source) : $sourceHash" else "SHA-256 : non calculé"
                    statusView.text = "Découpage réussi — ${created.size} partie(s), chacune sous 3,9 Go"
                    if (deleteSourcesAfterSuccess) statusView.append(
                        if (deletedSourceCount == 1) " • Source supprimée" else " • Suppression de la source impossible"
                    )
                    showResultNotif("PS PKG Freedom Hub", statusView.text.toString())
                    triggerSuccessReward()
                } else {
                    statusView.text = if (cancelled) "Découpage annulé." else "Échec : ${failure ?: "erreur inconnue"}"
                    showResultNotif("PS PKG Freedom Hub", statusView.text.toString())
                }
            }
        }.start()
    }

    private fun validateNumberedParts(list: List<Uri>) {
        val namesInOrder = list.map { getFileName(it) }
        val patterns = listOf(
            Regex("""^(.*)_([0-9]+)\.pkg$""", RegexOption.IGNORE_CASE),
            Regex("""^(.*)\.pkg\.([0-9]+)$""", RegexOption.IGNORE_CASE)
        )
        for (pattern in patterns) {
            val matches = namesInOrder.map { pattern.matchEntire(it) }
            if (matches.all { it != null }) {
                val prefixes = matches.map { it!!.groupValues[1].lowercase(Locale.ROOT) }.distinct()
                if (prefixes.size != 1) throw IllegalStateException("Les parties sélectionnées ne proviennent pas du même fichier.")
                val indices = matches.map { it!!.groupValues[2].toLongOrNull()
                    ?: throw IllegalStateException("Numérotation de partie invalide.") }
                if (indices.firstOrNull() != 0L) throw IllegalStateException("La première partie doit être la partie 00.")
                for (i in indices.indices) {
                    if (indices[i] != i.toLong()) {
                        throw IllegalStateException("Partie manquante ou mal ordonnée : ${namesInOrder.getOrNull(i) ?: "?"}. Sélectionne toutes les parties dans l'ordre.")
                    }
                }
                return
            }
        }
        if (namesInOrder.any { name -> patterns.any { it.matches(name) } }) {
            throw IllegalStateException("Les noms des parties sont incompatibles ou certaines parties manquent.")
        }
    }

    private fun mergePkg() {
        val out = output ?: return
        val list = order().map { uris[it] }
        if (list.isEmpty()) return
        try {
            validateNumberedParts(list)
        } catch (e: Exception) {
            toast(e.message ?: "Séquence de parties invalide.")
            return
        }
        if (list.any { it == out }) { toast("Le fichier de sortie ne peut pas être une source."); return }
        val verify = verifyBox.isChecked
        val deleteSourcesAfterSuccess = deleteBox.isChecked
        val expectedHash = hashField.text.toString().trim()
        if (verify && expectedHash.isNotEmpty() && !expectedHash.matches(Regex("[0-9a-fA-F]{64}"))) {
            toast("Le SHA-256 attendu doit contenir 64 caractères hexadécimaux.")
            return
        }
        processing = true
        cancelled = false
        goBtnLayout.isEnabled = false
        cancelBtnLayout.isEnabled = true
        rewardChestView?.visibility = View.GONE
        bar.progress = 0
        statusView.text = "Fusion en cours…"
        ConverterForegroundService.startOperation(this, "PS PKG Freedom Hub — Fusion", "Préparation des parties…")

        Thread {
            var total = 0L
            var done = 0L
            var lastPush = 0L
            var success = false
            var failure: String? = null
            var computedHash: String? = null
            val started = System.currentTimeMillis()
            try {
                total = list.fold(0L) { accumulated, uri ->
                    Math.addExact(accumulated, size(uri).coerceAtLeast(0L))
                }
                val firstInfo = PkgInspector.inspect(applicationContext, list.first())
                if (!firstInfo.valid) throw IllegalStateException("La première partie ne possède pas un en-tête PKG PS3/PS4/PS5 reconnu.")
                val expectedCombined = if (verify) {
                    ui.post { statusView.text = "Calcul du SHA-256 des sources…" }
                    computeCombinedSha256(list)
                } else null
                val outPfd = contentResolver.openFileDescriptor(out, "rwt")
                    ?: throw IllegalStateException("Ouverture de la sortie impossible")
                ParcelFileDescriptor.AutoCloseOutputStream(outPfd).use { outputStream ->
                        val outChannel = outputStream.channel
                        var outOffset = 0L
                        for (uri in list) {
                            if (cancelled) throw InterruptedException("Fusion annulée")
                            val inPfd = contentResolver.openFileDescriptor(uri, "r")
                                ?: throw IllegalStateException("Lecture impossible : ${getFileName(uri)}")
                            ParcelFileDescriptor.AutoCloseInputStream(inPfd).use { inputStream ->
                                    val inChannel = inputStream.channel
                                    val inputSize = size(uri)
                                    if (inputSize <= 0L) throw IllegalStateException("Taille source indisponible : ${getFileName(uri)}")
                                    val descriptorSize = inChannel.size()
                                    if (descriptorSize > 0L && descriptorSize != inputSize) {
                                        throw IllegalStateException("La taille du descripteur ne correspond pas aux métadonnées : ${getFileName(uri)}")
                                    }
                                    var inputOffset = 0L
                                    while (inputOffset < inputSize && !cancelled) {
                                        val chunk = minOf(inputSize - inputOffset, 16L * 1024L * 1024L)
                                        val n = transferSafRange(inChannel, outChannel, inputOffset, outOffset, chunk)
                                        inputOffset = Math.addExact(inputOffset, n)
                                        outOffset = Math.addExact(outOffset, n)
                                        done = Math.addExact(done, n)
                                        val now = System.currentTimeMillis()
                                        if (now - lastPush > 250L) {
                                            lastPush = now
                                            val pct = if (total > 0L) (done.toDouble() * 100.0 / total.toDouble()).toInt().coerceIn(0, 100) else 0
                                            val elapsed = (now - started) / 1000.0
                                            val speed = if (elapsed > 0.0) done / elapsed else 0.0
                                            val remaining = if (speed > 0.0) ((total - done) / speed).toLong() else 0L
                                            val message = if (total > 0L) "${fmt(done)} / ${fmt(total)} (${fmt(speed.toLong())}/s, reste ${remaining / 60}:${String.format(Locale.US, "%02d", remaining % 60)})" else "Fusion : ${fmt(done)}"
                                            ui.post { bar.progress = pct * 10; statusView.text = message }
                                            if (now - lastNotifTime > 2000L || pct == 100) {
                                                lastNotifTime = now
                                                updateProgressNotif("Fusion : $pct%", pct)
                                                ConverterForegroundService.updateOperation(applicationContext, "PS PKG Freedom Hub — Fusion", "Fusion en cours", pct, "${fmt(done)} / ${fmt(total)}")
                                            }
                                        }
                                    }
                                    if (inputOffset != inputSize) throw IllegalStateException("Fusion incomplète : ${getFileName(uri)}")
                            }
                        }
                        outChannel.force(true)
                        val reportedOutputSize = size(out)
                        if (reportedOutputSize > 0L && reportedOutputSize != done) {
                            throw IllegalStateException("Taille finale du fichier incohérente : $reportedOutputSize / $done octets")
                        }
                }
                if (cancelled) throw InterruptedException("Fusion annulée")
                if (total > 0L && done != total) throw IllegalStateException("Fusion incomplète : $done / $total octets")
                if (verify) {
                    ui.post { statusView.text = "Vérification SHA-256 du résultat…" }
                    computedHash = computeSha256(out) ?: throw IllegalStateException("Relecture du résultat impossible")
                    if (!computedHash.equals(expectedCombined, ignoreCase = true)) {
                        throw IllegalStateException("SHA-256 différent : le résultat ne correspond pas à la concaténation des sources")
                    }
                    if (expectedHash.isNotEmpty() && !computedHash.equals(expectedHash, ignoreCase = true)) {
                        throw IllegalStateException("Le SHA-256 ne correspond pas à l'empreinte attendue")
                    }
                }
                success = true
            } catch (e: Exception) {
                failure = e.message ?: e.javaClass.simpleName
                val removed = runCatching {
                    DocumentsContract.deleteDocument(contentResolver, out)
                }.getOrDefault(false) || runCatching {
                    DocumentFile.fromSingleUri(this, out)?.delete() == true
                }.getOrDefault(false)
                if (!removed) failure = (failure ?: "Échec de la fusion") + " • Le fichier de fusion incomplet n'a pas pu être supprimé."
            }
            val deletedSourceCount = if (success && deleteSourcesAfterSuccess) deleteSourceDocuments(list) else 0
            ConverterForegroundService.updateOperation(applicationContext, "PS PKG Freedom Hub — Fusion", if (success) "Fusion terminée" else "Fusion interrompue", if (success) 100 else 0, failure ?: "Opération terminée")
            ConverterForegroundService.finishOperation(applicationContext)
            ui.post {
                processing = false
                doneUi()
                if (success) {
                    val seconds = (System.currentTimeMillis() - started) / 1000L
                    bar.progress = 1000
                    lastHash = computedHash
                    hashView.text = if (computedHash != null) "SHA-256 : $computedHash" else "SHA-256 : non calculé"
                    statusView.text = if (verify) "Fusion vérifiée avec succès en ${seconds}s"
                        else "Fusion réussie en ${seconds}s (vérification SHA-256 désactivée)"
                    if (deleteSourcesAfterSuccess) statusView.append(
                        if (deletedSourceCount == list.size) " • Sources supprimées"
                        else " • Suppression partielle des sources"
                    )
                    showResultNotif("PS PKG Freedom Hub", statusView.text.toString())
                    triggerSuccessReward()
                } else {
                    statusView.text = if (cancelled) "Fusion annulée." else "Échec : ${failure ?: "erreur inconnue"}"
                    showResultNotif("PS PKG Freedom Hub", statusView.text.toString())
                }
            }
        }.start()
    }

    private fun doneUi() {
        goBtnLayout.isEnabled = true
        cancelBtnLayout.isEnabled = false
    }

    private fun copyHash() {
        val h = lastHash ?: return
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("sha256", h))
        toast("SHA-256 copié")
    }

    private fun deleteSourceDocuments(sources: List<Uri>): Int {
        var deleted = 0
        for (uri in sources) {
            val result = runCatching { DocumentsContract.deleteDocument(contentResolver, uri) }.getOrDefault(false)
            val fallback = if (result) true else runCatching {
                DocumentFile.fromSingleUri(this, uri)?.delete() == true
            }.getOrDefault(false)
            if (fallback) deleted++
        }
        return deleted
    }

    /**
     * SAF-backed FileChannels can report zero progress for transferTo/transferFrom
     * even when data is readable. Fall back to bounded positional I/O instead of
     * treating that provider behaviour as a truncated package.
     */
    private fun transferSafRange(
        input: java.nio.channels.FileChannel,
        output: java.nio.channels.FileChannel,
        inputOffset: Long,
        outputOffset: Long,
        requested: Long
    ): Long {
        if (requested <= 0L) return 0L
        if (cancelled || Thread.currentThread().isInterrupted) throw InterruptedException("Transfert annulé")
        var transferFailure: Exception? = null
        val transferred = try {
            input.transferTo(inputOffset, requested, output)
        } catch (failure: Exception) {
            transferFailure = failure
            0L
        }
        if (transferred > 0L) return transferred

        return try {
            val capacity = minOf(requested, 1024L * 1024L).toInt()
            val buffer = java.nio.ByteBuffer.allocateDirect(capacity)
            var read = 0
            var readAttempts = 0
            while (read == 0) {
                if (cancelled || Thread.currentThread().isInterrupted) throw InterruptedException("Transfert annulé")
                buffer.clear()
                buffer.limit(capacity)
                read = input.read(buffer, inputOffset)
                if (read < 0) throw IllegalStateException("Fin de fichier inattendue pendant le transfert SAF")
                if (read == 0) {
                    readAttempts++
                    if (readAttempts >= 8) throw IllegalStateException("Le fournisseur SAF ne fournit aucune donnée après plusieurs tentatives")
                    Thread.sleep(10L)
                }
            }
            buffer.flip()
            var written = 0
            var writeAttempts = 0
            while (buffer.hasRemaining()) {
                if (cancelled || Thread.currentThread().isInterrupted) throw InterruptedException("Transfert annulé")
                val count = output.write(buffer, outputOffset + written)
                if (count < 0) throw IllegalStateException("Écriture de sortie interrompue pendant le transfert SAF")
                if (count == 0) {
                    writeAttempts++
                    if (writeAttempts >= 8) throw IllegalStateException("Le fournisseur SAF n'accepte aucune écriture après plusieurs tentatives")
                    Thread.sleep(10L)
                } else {
                    written += count
                    writeAttempts = 0
                }
            }
            output.position(outputOffset + written)
            written.toLong()
        } catch (fallbackFailure: Exception) {
            if (fallbackFailure is InterruptedException) Thread.currentThread().interrupt()
            transferFailure?.let(fallbackFailure::addSuppressed)
            throw fallbackFailure
        }
    }

    private fun size(u: Uri): Long = PkgInspector.size(this, u)

    private fun fmt(b: Long): String {
        if (b <= 0.toLong()) return "0 o"
        val u = arrayOf("o", "Ko", "Mo", "Go", "To")
        var v = b.toDouble()
        var i = 0
        while (v >= 1024 && i < u.size - 1) { v /= 1024; i++ }
        return if (i == 0) "$b o" else String.format(Locale.US, "%.2f %s", v, u[i])
    }

    private val chunk = Regex("(\\d+|\\D+)")
    private fun naturalCompare(a: String, b: String): Int {
        val ca = chunk.findAll(a).map { it.value }.toList()
        val cb = chunk.findAll(b).map { it.value }.toList()
        for (i in 0 until minOf(ca.size, cb.size)) {
            val x = ca[i]
            val y = cb[i]
            val dx = x[0].isDigit()
            val dy = y[0].isDigit()
            val c = when {
                dx && dy -> {
                    val xs = x.trimStart('0').ifEmpty { "0" }
                    val ys = y.trimStart('0').ifEmpty { "0" }
                    if (xs.length != ys.length) xs.length - ys.length else xs.compareTo(ys)
                }
                dx != dy -> if (dx) 1 else -1
                else -> x.compareTo(y, ignoreCase = true)
            }
            if (c != 0) return c
        }
        return ca.size - cb.size
    }

    private fun suggestName(): String {
        if (names.isEmpty()) return "merged"
        val first = names.minWithOrNull { a, b -> naturalCompare(a, b) } ?: return "merged"
        val m = Regex("^(.*?)[._\\- ]?(?:part)?[._\\- ]?(\\d+)$", RegexOption.IGNORE_CASE).find(first)
        var base = m?.groupValues?.get(1)?.trimEnd('.', '_', '-', ' ') ?: first
        if (base.lowercase().endsWith(".pkg")) base = base.substringBeforeLast(".")
        return base
    }

    companion object {
        private var activeInstance: WeakReference<MainActivity>? = null

        fun applyThemeFromConverter(selected: String) {
            activeInstance?.get()?.let { activity ->
                activity.runOnUiThread { activity.applySharedThemeFromConverter(selected) }
            }
        }

        fun setConverterMediaVisible(visible: Boolean) {
            activeInstance?.get()?.let { activity ->
                activity.runOnUiThread {
                    if (visible) {
                        activity.stopMainMediaForConverter()
                    } else {
                        activity.setupBackgroundMedia()
                    }
                }
            }
        }
    }
}