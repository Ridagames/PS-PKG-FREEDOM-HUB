#!/usr/bin/env bash
# Génération des sources Android v2.2.0 (extrait du workflow pour rester sous la limite GitHub Actions).
set -e
mkdir -p app/src/main/java/com/venice/pkgmerger
mkdir -p app/src/main/res/drawable
mkdir -p app/src/main/res/raw
mkdir -p app/src/main/res/xml
mkdir -p app/src/main/res/values
mkdir -p app/src/lite/res/values
mkdir -p app/src/full/res/values

# Icône dédiée à la variante Lite
mkdir -p app/src/lite/res/drawable-nodpi
if [ ! -f ic_app_logo_lite.png ]; then
  echo "Erreur : ic_app_logo_lite.png est introuvable à la racine du dépôt."
  exit 1
fi
# Harmoniser l'icône Lite avec le rendu arrondi de Full (PNG transparent, 1024x1024).
sudo apt-get update -qq
sudo apt-get install -y imagemagick
convert ic_app_logo_lite.png -resize 1024x1024! /tmp/ic_app_logo_lite_square.png
convert -size 1024x1024 xc:black -fill white -draw "roundrectangle 0,0 1023,1023 180,180" /tmp/ic_app_logo_lite_mask.png
convert /tmp/ic_app_logo_lite_square.png /tmp/ic_app_logo_lite_mask.png -alpha off -compose CopyOpacity -composite app/src/lite/res/drawable-nodpi/ic_app_logo_lite.png

write() {
  f="$1"
  case "$f" in
    app/src/main/AndroidManifest.xml|app/src/main/java/com/venice/pkgmerger/MainActivity.kt|app/src/main/java/com/venice/pkgmerger/PkgInspectorActivity.kt|app/src/main/java/com/venice/pkgmerger/HubSharedMenu.kt|app/src/main/res/drawable/ic_app_logo.xml|app/src/main/res/xml/file_paths.xml)
      echo "  conservé $f (source de référence du dépôt)"
      cat >/dev/null
      return
      ;;
    .gitignore|settings.gradle.kts|build.gradle.kts|gradle.properties|app/build.gradle.kts)
      if [ "$REGENERATE" != "true" ] && [ -f "$f" ]; then
        echo "  conservé $f (source suivie dans le dépôt)"
        cat >/dev/null
        return
      fi
      ;;
  esac
  echo "  écrit   $f"
  cat > "$f"
}

write .gitignore <<'EOF'
.gradle/
build/
local.properties
*.apk
*.jks
*.keystore
EOF

write settings.gradle.kts <<'EOF'
pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral() }
}
rootProject.name = "PS-PKG-FREEDOM-HUB"
include(":app")
EOF

write build.gradle.kts <<'EOF'
plugins {
    id("com.android.application") version "8.1.1" apply false
    id("org.jetbrains.kotlin.android") version "1.9.0" apply false
}
EOF

write gradle.properties <<'EOF'
org.gradle.jvmargs=-Xmx3072m -Dfile.encoding=UTF-8
org.gradle.parallel=false
android.useAndroidX=true
android.nonTransitiveRClass=true
kotlin.code.style=official
EOF

write app/build.gradle.kts <<'EOF'
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.venice.pkgmerger"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.venice.pkgmerger"
        minSdk = 26
        targetSdk = 34
        versionCode = 220
        versionName = "2.2.0"
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions { jvmTarget = "17" }

    flavorDimensions.add("version")

    productFlavors {
        create("lite") {
            dimension = "version"
            applicationIdSuffix = ".lite"
        }
        create("full") {
            dimension = "version"
        }
    }

    signingConfigs {
        create("release") {
            storeFile = file("release.jks")
            storePassword = System.getenv("KEYSTORE_PASSWORD") ?: ""
            keyAlias = System.getenv("ALIAS") ?: ""
            keyPassword = System.getenv("KEYSTORE_PASSWORD") ?: ""
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
    testImplementation("junit:junit:4.13.2")
}
EOF

write app/src/lite/res/values/strings.xml <<'EOF'
<resources>
    <string name="app_name_custom">⚡️ PS PKG Freedom Hub Lite</string>
</resources>
EOF

write app/src/full/res/values/strings.xml <<'EOF'
<resources>
    <string name="app_name_custom">⚡️ PS PKG Freedom Hub</string>
</resources>
EOF

write app/src/main/res/values/strings.xml <<'EOF'
<resources>
    <string name="app_name_custom">⚡️ PS PKG Freedom Hub</string>
</resources>
EOF

write app/src/main/res/drawable/rounded_progress.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<layer-list xmlns:android="http://schemas.android.com/apk/res/android">
    <item android:id="@android:id/background">
        <shape android:shape="rectangle">
            <corners android:radius="12dp" />
            <solid android:color="#1A1D24" />
        </shape>
    </item>
    <item android:id="@android:id/progress">
        <clip>
            <shape android:shape="rectangle">
                <corners android:radius="12dp" />
                <gradient
                    android:angle="0"
                    android:startColor="#00D9FF"
                    android:endColor="#FF007F" />
            </shape>
        </clip>
    </item>
</layer-list>
EOF

write app/src/main/res/drawable/ic_app_logo.xml <<'EOF'
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
  <path
      android:fillColor="#120A0A"
      android:pathData="M16,0h76c8.8,0 16,7.2 16,16v76c0,8.8 -7.2,16 -16,16H16c-8.8,0 -16,-7.2 -16,-16V16C0,7.2 7.2,0 16,0z"/>
  <path
      android:fillColor="#FF4500"
      android:pathData="M54,18c19.9,0 36,16.1 36,36s-16.1,36 -36,36s-36,-16.1 -36,-36S34.1,18 54,18z"
      android:fillAlpha="0.3"/>
  <path
      android:fillColor="#FFD700"
      android:pathData="M58,32L38,58h14l-4,18l24-30H40L58,32z"/>
</vector>
EOF

write app/src/main/AndroidManifest.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
    <uses-permission android:name="android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" />
    <uses-permission android:name="android.permission.WAKE_LOCK" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_DATA_SYNC" />

    <application
        android:label="@string/app_name_custom"
        android:icon="@drawable/ic_app_logo"
        android:roundIcon="@drawable/ic_app_logo"
        android:largeHeap="true"
        android:theme="@android:style/Theme.Material.NoActionBar">
        
        <service
            android:name=".ConverterForegroundService"
            android:exported="false"
            android:foregroundServiceType="dataSync" />

        <activity
            android:name=".MainActivity"
            android:exported="true"
            android:label="@string/app_name_custom">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
EOF

# La variante Lite remplace uniquement son icône ; Full conserve l'icône principale.
write app/src/lite/AndroidManifest.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:tools="http://schemas.android.com/tools">
    <application
        android:icon="@drawable/ic_app_logo_lite"
        android:roundIcon="@drawable/ic_app_logo_lite"
        tools:replace="android:icon,android:roundIcon" />
</manifest>
EOF

write app/src/main/res/xml/file_paths.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<paths xmlns:android="http://schemas.android.com/apk/res/android">
    <external-files-path name="internal_updates" path="." />
    <cache-path name="bug_reports" path="." />
</paths>
EOF

write app/src/main/java/com/venice/pkgmerger/MainActivity.kt <<'EOF'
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
import java.io.FileInputStream
import java.io.FileOutputStream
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
            currentTheme = prefs.getString("theme", "CLASSIC") ?: "CLASSIC"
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
            vibrator?.vibrate(VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE))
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
                        if (!prefs.getBoolean("converter_active", false)) runCatching { player.start() }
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
            vibrator?.vibrate(VibrationEffect.createOneShot(100, VibrationEffect.DEFAULT_AMPLITUDE))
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
            else prefs.getString("theme", "CLASSIC") ?: "CLASSIC"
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
            currentTheme = if (BuildConfig.FLAVOR == "lite") "CLASSIC" else (prefs.getString("theme", "CLASSIC") ?: "CLASSIC")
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
        super.onDestroy()
        try { musicPlayer?.release() } catch (_: Exception) {}
        clickPlayer?.release()
        fnBusPlayer?.release()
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
        applyTheme()
        if (prefs.getBoolean("converter_active", false)) stopMainMediaForConverter()
        // Un univers différent doit démarrer ses propres médias depuis le début.
        themeVideoResumePositionMs = 0
        themeMusicResumePositionMs = 0
    }

    private fun stopMainMediaForConverter() {
        stopFortniteBusAnimation()
        // Mémoriser les positions avant de mettre en pause les lecteurs principaux.
        runCatching { bgVideoView?.currentPosition?.let { if (it > 0) themeVideoResumePositionMs = it } }
        runCatching { musicPlayer?.currentPosition?.let { if (it > 0) themeMusicResumePositionMs = it } }
        bgVideoView?.pause()
        // Garder le même MediaPlayer en pause : le retour reprend la même piste.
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
            playClickSound("fn_chest_open")
            var closedRes = resources.getIdentifier("fn_chest_closed", "drawable", packageName)
            if (closedRes == 0) closedRes = resources.getIdentifier("img_fn_chest_closed", "drawable", packageName)
            if (closedRes != 0 && rewardChestView != null) {
                rewardChestView?.setImageResource(closedRes)
                rewardChestView?.visibility = View.VISIBLE
                rewardChestView?.bringToFront()
                
                rewardChestView?.setOnClickListener {
                    val vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
                    vibrator?.vibrate(VibrationEffect.createOneShot(120, VibrationEffect.DEFAULT_AMPLITUDE))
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

        setContentView(rootFrameLayout)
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
        if (!::rootFrameLayout.isInitialized) return
        currentLang = prefs.getString("lang", "fr") ?: "fr"
        setContentView(rootFrameLayout)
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
                about = tr("menu_about")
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
                    // Les signalements sans capture continuent d'utiliser EmailJS.
                    val payload = org.json.JSONObject().apply {
                        put("service_id", "service_fgrpqil")
                        put("template_id", "template_bchg944")
                        put("user_id", "07lousmtZhhwtJZAG")
                        put("template_params", org.json.JSONObject().apply {
                            put("subject", "Bug report - PS PKG Freedom Hub ${BuildConfig.VERSION_NAME}")
                            put("message", description)
                            put("diagnostics", diagnostics)
                        })
                    }
                    connection = (URL("https://api.emailjs.com/api/v1.0/email/send").openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 15000
                        readTimeout = 30000
                        doOutput = true
                        setRequestProperty("Accept", "application/json")
                        setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    }
                    connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                    responseCode = connection.responseCode
                    responseText = try {
                        val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
                        stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                    } catch (_: Exception) { "" }
                } else {
                    // Les signalements avec capture passent par Google Apps Script / Gmail.
                    val imageBytes = contentResolver.openInputStream(screenshot)?.use { it.readBytes() }
                        ?: throw IllegalStateException("Impossible de lire la capture sélectionnée")
                    if (imageBytes.isEmpty()) throw IllegalStateException("La capture sélectionnée est vide")
                    if (imageBytes.size > 5 * 1024 * 1024) throw IllegalStateException("La capture dépasse la limite de 5 Mo")

                    val mimeType = contentResolver.getType(screenshot) ?: "image/jpeg"
                    val rawName = getFileName(screenshot).ifBlank { "screenshot.jpg" }
                    val safeName = rawName.replace("\\", "_").replace("\"", "").replace("\r", "").replace("\n", "")
                    val payload = org.json.JSONObject().apply {
                        put("token", "RIDA_PKG_HUB_2026_PRIVATE_TOKEN")
                        put("description", description)
                        put("diagnostics", diagnostics)
                        put("fileName", safeName)
                        put("mimeType", mimeType)
                        put("screenshotBase64", android.util.Base64.encodeToString(imageBytes, android.util.Base64.NO_WRAP))
                    }

                    connection = (URL("https://script.google.com/macros/s/AKfycbwmqwamqIUSd5eIpIHy8JBKOPk9pWzHgY1HnVl7qzyjU-6UvtpmKkLdlQu2zWYpMgo/exec").openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 20000
                        readTimeout = 60000
                        doOutput = true
                        instanceFollowRedirects = true
                        setRequestProperty("Accept", "text/plain")
                        setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    }
                    connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                    responseCode = connection.responseCode
                    responseText = try {
                        val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
                        stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                    } catch (_: Exception) { "" }
                }

                ui.post {
                    val success = if (screenshot == null) {
                        responseCode == HttpURLConnection.HTTP_OK && responseText.trim().equals("OK", ignoreCase = true)
                    } else {
                        responseCode in 200..299 && responseText.trim().equals("OK", ignoreCase = true)
                    }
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
        uris.clear(); names.clear(); sizes.clear(); pkgInfoCache.clear()
        try {
            val docId = DocumentsContract.getTreeDocumentId(tree)
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            val cols = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            )
            contentResolver.query(children, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    val name = c.getString(1)
                    val mime = c.getString(3)
                    if (id != null && name != null && mime != DocumentsContract.Document.MIME_TYPE_DIR) {
                        if (isPkgFile(name)) {
                            val size = if (c.isNull(2)) 0.toLong() else c.getLong(2)
                            uris.add(DocumentsContract.buildDocumentUriUsingTree(tree, id))
                            names.add(name)
                            sizes.add(size)
                        }
                    }
                }
            }
        } catch (_: Exception) {}
        reversed = false
        rewardChestView?.visibility = View.GONE
        refresh()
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
            ui.post { if (uris.any { it.toString() == key } && !isFinishing) refresh() }
        }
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
        if (cached != null) {
            target.setImageBitmap(cached)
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
                        if (imageView.parent != null) imageView.setImageBitmap(bitmap)
                    }
                }
            }
        }
    }

    private fun extractPkgIcon(u: Uri): Bitmap? {
        // Même méthode que le convertisseur : lecture de l'entrée précise sce_sys/icon0.png
        // via l'index PKG de Dump Forge, sans scanner ni copier le fichier complet.
        val remotePath = "flink://8f31a9d2c4e647b0a15d9c3e7f2a6b40/__source__/source.pkg"
        val adapter = try { SafSourceAdapter(this, u, "__source__/source.pkg") } catch (_: Exception) { return null }
        val result = try { NativeEngine.extractCover(remotePath, adapter) } catch (_: Exception) { "" } finally { adapter.close() }
        if (!result.startsWith("OK:")) return null
        val dataUrl = result.removePrefix("OK:")
        val comma = dataUrl.indexOf(',')
        if (!dataUrl.startsWith("data:image/png;base64,") || comma < 0) return null
        return try {
            val bytes = Base64.decode(dataUrl.substring(comma + 1), Base64.DEFAULT)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth !in 48..8192 || bounds.outHeight !in 48..8192 || bounds.outWidth.toLong() * bounds.outHeight.toLong() > 16_000_000L) return null
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 512) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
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
                while (true) {
                    val n = it.read(buffer)
                    if (n < 0) break
                    if (n > 0) digest.update(buffer, 0, n)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Exception) { null }
    }

    private fun computeCombinedSha256(files: List<Uri>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(1024 * 1024)
        files.forEach { uri ->
            val input = contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Lecture impossible pour ${getFileName(uri)}")
            input.use { stream ->
                while (true) {
                    val n = stream.read(buffer)
                    if (n < 0) break
                    if (n > 0) digest.update(buffer, 0, n)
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
            buffer.clear()
            buffer.limit(minOf(buffer.capacity().toLong(), remaining).toInt())
            val n = channel.read(buffer, position)
            if (n <= 0) throw IllegalStateException("Lecture source incomplète pendant le SHA-256")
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
        processing = true
        cancelled = false
        goBtnLayout.isEnabled = false
        cancelBtnLayout.isEnabled = true
        rewardChestView?.visibility = View.GONE
        bar.progress = 0
        statusView.text = "Découpage en cours…"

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
                val base = original.substringBeforeLast(".", original).ifBlank { "package" }
                val descriptor = contentResolver.openFileDescriptor(sourceUri, "r")
                    ?: throw IllegalStateException("Ouverture de la source impossible")
                descriptor.use { sourcePfd ->
                    FileInputStream(sourcePfd.fileDescriptor).use { input ->
                        val channel = input.channel
                        val total = channel.size()
                        if (total <= 0L) throw IllegalStateException("Fichier source vide ou illisible")
                        val maxPartSize = 3_900_000_000L
                        var written = 0L
                        var index = 0
                        var lastPush = 0L
                        while (written < total && !cancelled) {
                            val partStart = written
                            val targetSize = minOf(maxPartSize, total - written)
                            val partName = "${base}_${String.format(Locale.US, "%02d", index)}.pkg"
                            val part = folder.createFile("application/octet-stream", partName)
                                ?: throw IllegalStateException("Création de $partName impossible")
                            created.add(part)
                            var partWritten = 0L
                            val outPfd = contentResolver.openFileDescriptor(part.uri, "w")
                                ?: throw IllegalStateException("Ouverture de $partName impossible")
                            outPfd.use { pfd ->
                                FileOutputStream(pfd.fileDescriptor).use { outputStream ->
                                    val outChannel = outputStream.channel
                                    while (partWritten < targetSize && !cancelled) {
                                        val chunk = minOf(targetSize - partWritten, 16L * 1024L * 1024L)
                                        val n = channel.transferTo(written, chunk, outChannel)
                                        if (n <= 0L) throw IllegalStateException("Lecture interrompue pendant $partName")
                                        written += n
                                        partWritten += n
                                        val now = System.currentTimeMillis()
                                        if (now - lastPush > 250L) {
                                            lastPush = now
                                            val current = written
                                            val pct = (current * 100L / total).toInt().coerceIn(0, 100)
                                            ui.post { bar.progress = pct * 10; statusView.text = "${fmt(current)} / ${fmt(total)} ($pct%)" }
                                            if (now - lastNotifTime > 2000L || pct == 100) {
                                                lastNotifTime = now
                                                updateProgressNotif("Découpage : $pct%", pct)
                                            }
                                        }
                                    }
                                    outChannel.force(true)
                                }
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
                }
                if (verify) sourceHash = computeSha256(sourceUri)
                    ?: throw IllegalStateException("Calcul du SHA-256 source impossible")
                success = true
            } catch (e: Exception) {
                failure = e.message ?: e.javaClass.simpleName
                created.forEach { try { it.delete() } catch (_: Exception) {} }
            }
            ui.post {
                processing = false
                doneUi()
                if (success) {
                    bar.progress = 1000
                    lastHash = sourceHash
                    if (sourceHash != null) hashView.text = "SHA-256 (Source) : $sourceHash"
                    statusView.text = "Découpage réussi — ${created.size} partie(s), chacune sous 3,9 Go"
                    showResultNotif("PS PKG Freedom Hub", "Découpage terminé avec succès.")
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

        Thread {
            val total = list.sumOf { size(it).coerceAtLeast(0L) }
            var done = 0L
            var lastPush = 0L
            var success = false
            var failure: String? = null
            var computedHash: String? = null
            val started = System.currentTimeMillis()
            try {
                val firstInfo = PkgInspector.inspect(applicationContext, list.first())
                if (!firstInfo.valid) throw IllegalStateException("La première partie ne possède pas un en-tête PKG PS3/PS4/PS5 reconnu.")
                val expectedCombined = if (verify) {
                    ui.post { statusView.text = "Calcul du SHA-256 des sources…" }
                    computeCombinedSha256(list)
                } else null
                val outPfd = contentResolver.openFileDescriptor(out, "rwt")
                    ?: throw IllegalStateException("Ouverture de la sortie impossible")
                outPfd.use { pfdOut ->
                    FileOutputStream(pfdOut.fileDescriptor).use { outputStream ->
                        val outChannel = outputStream.channel
                        var outOffset = 0L
                        for (uri in list) {
                            if (cancelled) throw InterruptedException("Fusion annulée")
                            val inPfd = contentResolver.openFileDescriptor(uri, "r")
                                ?: throw IllegalStateException("Lecture impossible : ${getFileName(uri)}")
                            inPfd.use { pfdIn ->
                                FileInputStream(pfdIn.fileDescriptor).use { inputStream ->
                                    val inChannel = inputStream.channel
                                    val inputSize = inChannel.size()
                                    var inputOffset = 0L
                                    while (inputOffset < inputSize && !cancelled) {
                                        val chunk = minOf(inputSize - inputOffset, 16L * 1024L * 1024L)
                                        val n = outChannel.transferFrom(inChannel, outOffset, chunk)
                                        if (n <= 0L) throw IllegalStateException("Lecture interrompue : ${getFileName(uri)}")
                                        inputOffset += n
                                        outOffset += n
                                        done += n
                                        val now = System.currentTimeMillis()
                                        if (now - lastPush > 250L) {
                                            lastPush = now
                                            val pct = if (total > 0L) (done * 100L / total).toInt().coerceIn(0, 100) else 0
                                            val elapsed = (now - started) / 1000.0
                                            val speed = if (elapsed > 0.0) done / elapsed else 0.0
                                            val remaining = if (speed > 0.0) ((total - done) / speed).toLong() else 0L
                                            val message = if (total > 0L) "${fmt(done)} / ${fmt(total)} (${fmt(speed.toLong())}/s, reste ${remaining / 60}:${String.format(Locale.US, "%02d", remaining % 60)})" else "Fusion : ${fmt(done)}"
                                            ui.post { bar.progress = pct * 10; statusView.text = message }
                                            if (now - lastNotifTime > 2000L || pct == 100) {
                                                lastNotifTime = now
                                                updateProgressNotif("Fusion : $pct%", pct)
                                            }
                                        }
                                    }
                                    if (inputOffset != inputSize) throw IllegalStateException("Fusion incomplète : ${getFileName(uri)}")
                                }
                            }
                        }
                        outChannel.force(true)
                        if (outChannel.size() != done) throw IllegalStateException("Taille finale du fichier incohérente")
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
                try { DocumentsContract.deleteDocument(contentResolver, out) } catch (_: Exception) {
                    try { DocumentFile.fromSingleUri(this, out)?.delete() } catch (_: Exception) {}
                }
            }
            ui.post {
                processing = false
                doneUi()
                if (success) {
                    val seconds = (System.currentTimeMillis() - started) / 1000L
                    bar.progress = 1000
                    lastHash = computedHash
                    if (computedHash != null) hashView.text = "SHA-256 : $computedHash"
                    statusView.text = "Fusion vérifiée avec succès en ${seconds}s"
                    showResultNotif("PS PKG Freedom Hub", "Fusion réussie et intégrité vérifiée.")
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
EOF

write app/src/main/java/com/venice/pkgmerger/PkgInspectorActivity.kt <<'EOF'
package com.venice.pkgmerger

import android.app.Activity
import android.app.Dialog
import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.Gravity
import android.view.MotionEvent
import android.graphics.drawable.GradientDrawable
import android.widget.FrameLayout
import android.media.MediaPlayer
import android.util.Base64
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.ProgressBar
import android.widget.Toast
import androidx.documentfile.provider.DocumentFile
import java.io.IOException
import java.util.Locale
import java.util.Random
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.json.JSONObject
import android.util.Xml
import java.io.ByteArrayInputStream
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.xmlpull.v1.XmlPullParser
import java.util.concurrent.Executors

/** Explorateur de packages avec extraction sélective et opérations d'édition directe sur la source. */
open class PkgInspectorHost : ConverterActivity() {

    override fun onOpenPkgInspector() {
        showPkgInspectorScreen()
    }

    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var metadata: TextView
    private lateinit var analysisStatus: TextView
    private lateinit var analysisProgress: ProgressBar
    private var analysisPulseAnimator: ValueAnimator? = null
    private lateinit var coverFrame: FrameLayout
    private lateinit var coverImage: ImageView
    private var coverGlowAnimator: ValueAnimator? = null
    private lateinit var tree: LinearLayout
    private lateinit var treeStatus: TextView
    private var inspection: DumpForgeInfo? = null
    private var selectedUri: Uri? = null
    private var selectedExtension: String = "pkg"
    private var selectedExfatPartitionOffset: Long = 0L
    private var selectedExfatPartitionLength: Long? = null
    private var inspectionGeneration = 0
    private val expanded = mutableSetOf<String>()
    private var filter = ""
    private val selectedForBatch = linkedMapOf<String,TreeEntry>()
    private var pendingBatchEntries: List<TreeEntry>? = null
    private var pendingBatchSource: Uri? = null
    private var pendingBatchExtension: String? = null
    private var pendingBatchGeneration: Int? = null
    private val batchExportRequestCode = 7418
    private var currentTheme = "CLASSIC"
    private var currentLang = "fr"
    private lateinit var rootPanel: LinearLayout
    private lateinit var rootFrame: FrameLayout
    private var universeVideo: AspectRatioVideoView? = null
    private var universeMusicPlayer: MediaPlayer? = null
    private var inspectorResumed = false
    private var inspectorScreenVisible = false
    private var inspectorReturnToConverter = false
    private var universeVideoPositionMs = 0
    private var universeMusicPositionMs = 0
    private var inspectorBusView:ImageView?=null
    private var inspectorBusPlayer:MediaPlayer?=null
    private var inspectorBusActive=false
    private val inspectorBusHandler=Handler(Looper.getMainLooper())
    private val inspectorRandom=Random()
    private lateinit var actionStrip: LinearLayout
    private lateinit var searchField: EditText
    private lateinit var titleView: TextView
    private var indexedActivities:List<DumpForgeFile> = emptyList()
    private var indexedExecutables:List<DumpForgeFile> = emptyList()
    private var indexedTrophies:List<DumpForgeFile> = emptyList()
    private data class TreeEntry(val path:String,val directory:Boolean,val size:Long,val rawPath:String=path)
    private var treeEntries:List<TreeEntry> = emptyList()
    private var childrenByParent:Map<String,List<TreeEntry>> = emptyMap()
    private var pendingExport:TreeEntry? = null
    private var pendingExportSource:Uri? = null
    private var pendingExportExtension: String? = null
    private var pendingExportGeneration: Int? = null
    private val exportRequestCode=7413
    private val reportRequestCode=7414
    private var pendingReport:String?=null
    private val inspectorBugScreenshotRequestCode=7420
    private var inspectorBugScreenshotUri:Uri?=null
    private var inspectorBugScreenshotLabel:TextView?=null
    private val directEditorPick=7415
    private val directDumpTreePick=7416
    private val directDumpFilePick=7417
    private var directEditorMode:String?=null
    private var directEditorPath:String?=null
    private var directDumpUri:Uri?=null
    private var directDumpPath:String?=null
    private var directDumpMode:String?=null
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private data class InspectorDialogTheme(
        val bg:Int,val card:Int,val border:String,val primaryText:Int,val secondaryText:Int,val dim:Int,
        val btnDir:Pair<String,String>,val btnGo:Pair<String,String>,val btnCancel:Pair<String,String>
    )
    private fun inspectorDialogTheme():InspectorDialogTheme = when(currentTheme) {
        "FORTNITE" -> InspectorDialogTheme(Color.parseColor("#0C0826"),Color.parseColor("#85162447"),"#00D9FF",Color.parseColor("#FFE600"),Color.parseColor("#00D9FF"),Color.parseColor("#9DB2F5"),Pair("#1E2D6E","#00D9FF"),Pair("#198038","#00FF66"),Pair("#801935","#FF0055"))
        "GOW" -> InspectorDialogTheme(Color.parseColor("#120A0A"),Color.parseColor("#80241212"),"#FF4500",Color.parseColor("#FFD700"),Color.parseColor("#FF4500"),Color.parseColor("#B8860B"),Pair("#3D1414","#FF4500"),Pair("#1C3D14","#32CD32"),Pair("#5E0F0F","#FF0000"))
        else -> InspectorDialogTheme(Color.parseColor("#0F172A"),Color.parseColor("#1E293B"),"#334155",Color.WHITE,Color.parseColor("#38BDF8"),Color.parseColor("#94A3B8"),Pair("#0369A1","#38BDF8"),Pair("#16A34A","#22C55E"),Pair("#DC2626","#EF4444"))
    }


    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState) }

    protected open fun onInspectorScreenOpening() {}

    protected fun isPkgInspectorScreenVisible(): Boolean = inspectorScreenVisible

    protected fun hidePkgInspectorForScreenSwitch() {
        if (!inspectorScreenVisible) return
        inspectorScreenVisible = false
        inspectorResumed = false
        inspectorBusHandler.removeCallbacksAndMessages(null)
        runCatching { universeVideo?.pause() }
        runCatching { universeMusicPlayer?.pause() }
        stopInspectorBusAnimation()
    }

    protected fun closePkgInspectorScreen() {
        if (!inspectorScreenVisible) return
        hidePkgInspectorForScreenSwitch()
        if (inspectorReturnToConverter) {
            inspectorReturnToConverter = false
            showConverterScreen()
        } else {
            (this as? MainActivity)?.returnFromConverterScreen()
        }
    }

    protected fun showPkgInspectorScreen() {
        if (inspectorScreenVisible) return
        inspectorReturnToConverter = isConverterScreenVisible()
        if (inspectorReturnToConverter) hideConverterScreen()
        onInspectorScreenOpening()
        val prefs=getSharedPreferences("pkg_prefs", MODE_PRIVATE)
        val savedTheme=prefs.getString("theme","CLASSIC") ?: "CLASSIC"
        val nextTheme=if(BuildConfig.FLAVOR=="lite" || savedTheme !in setOf("CLASSIC","FORTNITE","GOW")) "CLASSIC" else savedTheme
        val nextLang=prefs.getString("lang","fr") ?: "fr"
        val canReuse=::rootFrame.isInitialized && currentTheme==nextTheme && currentLang==nextLang
        currentTheme=nextTheme
        currentLang=nextLang
        inspectorScreenVisible=true
        inspectorResumed=true
        val palette=themeColors()
        window.statusBarColor=palette.first
        window.navigationBarColor=palette.first
        if (canReuse) {
            setContentView(rootFrame)
            resumeInspectorUniverseMedia()
            return
        }
        val cfg=themeColors()
        window.statusBarColor=cfg.first
        window.navigationBarColor=cfg.first
        rootPanel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(12),dp(12),dp(12),dp(12))
            setBackgroundColor(if(currentTheme=="CLASSIC") cfg.first else Color.TRANSPARENT)
            elevation=dp(1).toFloat()
        }
        val header=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL; setPadding(0,dp(4),0,dp(10)) }
        val heading=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        titleView=TextView(this).apply { text="✦  PKG INSPECTOR"; textSize=22f; setTextColor(cfg.third); typeface=Typeface.create("sans-serif-black",Typeface.BOLD); letterSpacing=.08f; setShadowLayer(dp(12).toFloat(),0f,0f,cfg.second) }
        heading.addView(titleView)
        heading.addView(TextView(this).apply { text="PS PKG FREEDOM HUB  •  ADVANCED PACKAGE EXPLORER"; textSize=8.5f; letterSpacing=.12f; setTextColor(cfg.second); typeface=Typeface.DEFAULT_BOLD })
        header.addView(heading,LinearLayout.LayoutParams(0,-2,1f))
        header.addView(hubButton("⚙ MENU", "secondary",true) { showInspectorMenu() },LinearLayout.LayoutParams(dp(150),dp(56)))
        rootPanel.addView(header)
        val content=ScrollView(this).apply { isFillViewport=false; overScrollMode=View.OVER_SCROLL_IF_CONTENT_SCROLLS }
        val column=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        val selectCard=hubCard()
        val selectRow=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        selectRow.addView(hubButton("📂  "+tr("select"),"primary",true) { choosePackage() },LinearLayout.LayoutParams(0,dp(102),1f))
        coverFrame=FrameLayout(this).apply {
            visibility=View.GONE
            setPadding(dp(3),dp(3),dp(3),dp(3))
            background=GradientDrawable().apply { setColor(cfg.card); cornerRadius=dp(12).toFloat(); setStroke(dp(2),Color.parseColor(cfg.border)) }
            elevation=dp(5).toFloat()
        }
        coverImage=ImageView(this).apply {
            scaleType=ImageView.ScaleType.CENTER_CROP
            background=GradientDrawable().apply { setColor(Color.TRANSPARENT); cornerRadius=dp(9).toFloat() }
            clipToOutline=true
            outlineProvider=android.view.ViewOutlineProvider.BACKGROUND
            contentDescription="Jaquette du package"
        }
        coverFrame.addView(coverImage,FrameLayout.LayoutParams(dp(96),dp(96),Gravity.CENTER))
        selectRow.addView(coverFrame,LinearLayout.LayoutParams(dp(102),dp(102)).apply { leftMargin=dp(8) })
        selectCard.addView(selectRow,LinearLayout.LayoutParams(-1,dp(102)))
        column.addView(selectCard,cardLp())
        val infoCard=hubCard()
        analysisStatus=TextView(this).apply {
            text=""; textSize=11f; setTextColor(cfg.third); typeface=Typeface.create("sans-serif-black",Typeface.BOLD)
            letterSpacing=.09f; visibility=View.GONE; setShadowLayer(dp(9).toFloat(),0f,0f,cfg.third); setPadding(dp(8),dp(5),dp(8),dp(3))
        }
        analysisProgress=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate=true; indeterminateTintList=android.content.res.ColorStateList.valueOf(cfg.third)
            progressTintList=android.content.res.ColorStateList.valueOf(cfg.third); visibility=View.GONE
            backgroundTintList=android.content.res.ColorStateList.valueOf(Color.argb(55,255,255,255))
        }
        infoCard.addView(analysisStatus,LinearLayout.LayoutParams(-1,-2))
        infoCard.addView(analysisProgress,LinearLayout.LayoutParams(-1,dp(5)).apply { leftMargin=dp(8); rightMargin=dp(8); bottomMargin=dp(5) })
        metadata=TextView(this).apply {
            text=tr("select_hint"); textSize=12.5f; setTextColor(cfg.fourth)
            typeface=Typeface.create("sans-serif",Typeface.NORMAL); letterSpacing=.025f; setLineSpacing(dp(4).toFloat(),1.06f); setPadding(dp(10),dp(10),dp(10),dp(10))
        }
        infoCard.addView(metadata)
        val infoActions=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        infoActions.addView(hubButton("📋 COPIER LES INFORMATIONS","secondary",true) {
            val value=metadata.text?.toString().orEmpty()
            if(value.isNotBlank()) {
                val cb=getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cb.setPrimaryClip(android.content.ClipData.newPlainText("Informations du package",value))
                Toast.makeText(this@PkgInspectorHost,localizedInspectorText("Informations du package copiées."),Toast.LENGTH_SHORT).show()
            }
        },LinearLayout.LayoutParams(-1,dp(38)))
        infoCard.addView(infoActions,LinearLayout.LayoutParams(-1,dp(42)))
        column.addView(infoCard,cardLp())
        val actionCard=hubCard()
        actionStrip=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        val horizontal=HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled=false
            overScrollMode=View.OVER_SCROLL_NEVER
            addView(actionStrip,LinearLayout.LayoutParams(-2,-2))
        }
        actionCard.addView(horizontal,LinearLayout.LayoutParams(-1,dp(52)))
        rebuildActionStrip()
        column.addView(actionCard,cardLp())
        val treeCard=hubCard()
        treeCard.addView(TextView(this).apply { text="📁  "+tr("tree_title"); textSize=13f; setTextColor(cfg.second); typeface=Typeface.DEFAULT_BOLD; setPadding(0,0,0,dp(8)) })
        searchField=EditText(this).apply {
            hint=tr("search"); setSingleLine(true); textSize=13f
            setTextColor(Color.WHITE); setHintTextColor(cfg.fourth)
            background=GradientDrawable().apply { setColor(Color.TRANSPARENT); setStroke(dp(1),Color.parseColor(cfg.border)); cornerRadius=dp(6).toFloat() }
            setPadding(dp(10),0,dp(10),0)
            addTextChangedListener(object:android.text.TextWatcher {
                override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
                override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){ filter=s?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty(); renderTree() }
                override fun afterTextChanged(s:android.text.Editable?){}
            })
        }
        treeCard.addView(searchField,LinearLayout.LayoutParams(-1,dp(42)))
        val treeControls=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        treeControls.addView(hubButton("＋ OUVRIR TOUT","secondary",true) {
            if(treeEntries.size>5000) {
                showStyledText("Arborescence volumineuse","Ce package contient "+treeEntries.size+" entrées. Pour éviter de bloquer le téléphone, ouvre les dossiers progressivement ou utilise la recherche.",true)
            } else {
                expanded.clear()
                expanded.addAll(treeEntries.filter { it.directory }.map { it.path })
                renderTree()
            }
        },LinearLayout.LayoutParams(0,dp(44),1f))
        treeControls.addView(hubButton("－ FERMER TOUT","secondary",true) {
            expanded.clear(); renderTree()
        },LinearLayout.LayoutParams(0,dp(44),1f).apply { leftMargin=dp(6) })
        treeControls.addView(hubButton("＋ AJOUTER","primary",true) {
            showAddFile()
        },LinearLayout.LayoutParams(0,dp(44),1f).apply { leftMargin=dp(6) })
        treeCard.addView(treeControls,LinearLayout.LayoutParams(-1,dp(50)))
        treeStatus=TextView(this).apply {
            text="Aucun package chargé"; textSize=10.5f; setTextColor(cfg.fourth)
            setPadding(dp(4),dp(7),dp(4),dp(2))
        }
        treeCard.addView(treeStatus,LinearLayout.LayoutParams(-1,-2))
        tree=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(0,dp(8),0,0) }
        treeCard.addView(tree)
        column.addView(treeCard,cardLp())
        content.addView(column)
        rootPanel.addView(content,LinearLayout.LayoutParams(-1,0,1f))
        rootPanel.addView(hubButton("←  "+tr("back"),"secondary",false) { closePkgInspectorScreen() },LinearLayout.LayoutParams(-1,dp(40)))
        rootFrame=FrameLayout(this)
        universeVideo=AspectRatioVideoView(this).apply {
            visibility=View.GONE
            layoutParams=FrameLayout.LayoutParams(-1,-1,Gravity.CENTER)
        }
        rootFrame.addView(universeVideo,FrameLayout.LayoutParams(-1,-1))
        rootFrame.addView(rootPanel,FrameLayout.LayoutParams(-1,-1))
        val busResource=resources.getIdentifier("fn_bus","drawable",packageName)
        if(busResource!=0) {
            inspectorBusView=ImageView(this).apply {
                setImageResource(busResource)
                visibility=View.GONE
                scaleType=ImageView.ScaleType.FIT_CENTER
            }
            rootFrame.addView(inspectorBusView,FrameLayout.LayoutParams(dp(180),dp(110),Gravity.TOP or Gravity.START))
        }
        setContentView(rootFrame)
        rootPanel.alpha=0f
        rootPanel.translationY=dp(14).toFloat()
        rootPanel.animate().alpha(1f).translationY(0f).setDuration(420L).start()
        styleTree()
        translateInspectorViewTree(rootPanel)
        setupInspectorUniverseMedia()
        inspectorResumed=true
        resumeInspectorUniverseMedia()
    }

    private fun translateInspectorViewTree(view:View) {
        if(view is TextView) {
            view.text=localizedInspectorText(view.text?.toString().orEmpty())
            if(view is EditText) view.hint=localizedInspectorText(view.hint?.toString().orEmpty())
        }
        if(view is ViewGroup) for(i in 0 until view.childCount) translateInspectorViewTree(view.getChildAt(i))
    }

    private data class HubPalette(val first:Int,val second:Int,val third:Int,val fourth:Int,val card:Int,val border:String,val primary:String,val secondary:String,val press:String)
    override fun onResume() {
        super.onResume()
        inspectorResumed=inspectorScreenVisible
        if (inspectorScreenVisible) resumeInspectorUniverseMedia()
    }
    override fun onPause() {
        inspectorResumed=false
        runCatching { universeVideo?.currentPosition?.let { if(it>0) universeVideoPositionMs=it } }
        runCatching { universeMusicPlayer?.currentPosition?.let { if(it>0) universeMusicPositionMs=it } }
        runCatching { universeVideo?.pause() }
        runCatching { universeMusicPlayer?.pause() }
        stopInspectorBusAnimation()
        super.onPause()
    }

    private fun startInspectorBusAnimation() {
        if(!inspectorResumed || currentTheme!="FORTNITE" || inspectorBusActive || inspectorBusView==null) return
        inspectorBusHandler.removeCallbacksAndMessages(null)
        inspectorBusHandler.postDelayed({ runInspectorBus() },800)
    }

    private fun runInspectorBus() {
        if(!inspectorResumed || currentTheme!="FORTNITE") return
        val bus=inspectorBusView ?: return
        if(inspectorBusActive) return
        inspectorBusActive=true
        val width=if(rootFrame.width>0) rootFrame.width.toFloat() else resources.displayMetrics.widthPixels.toFloat()
        val height=if(rootFrame.height>0) rootFrame.height.toFloat() else resources.displayMetrics.heightPixels.toFloat()
        val goRight=inspectorRandom.nextBoolean()
        val startX=if(goRight) -dp(240).toFloat() else width+dp(240).toFloat()
        val endX=if(goRight) width+dp(240).toFloat() else -dp(240).toFloat()
        bus.translationX=startX
        bus.translationY=dp(30)+inspectorRandom.nextFloat()*(height*0.42f)
        bus.scaleX=if(goRight) 1.2f else -1.2f
        bus.scaleY=1.2f
        bus.visibility=View.VISIBLE
        bus.bringToFront()
        bus.animate().translationX(endX).setDuration(9500L).withEndAction {
            bus.visibility=View.GONE
            inspectorBusActive=false
            if(inspectorResumed && currentTheme=="FORTNITE") {
                inspectorBusHandler.postDelayed({ runInspectorBus() },(5000+inspectorRandom.nextInt(3500)).toLong())
            }
        }.start()
        val soundId=resources.getIdentifier("bus_sound","raw",packageName)
        if(soundId!=0) {
            runCatching { inspectorBusPlayer?.release() }
            inspectorBusPlayer=runCatching { MediaPlayer.create(this,soundId) }.getOrNull()?.apply {
                setOnCompletionListener { player ->
                    runCatching { player.release() }
                    if(inspectorBusPlayer===player) inspectorBusPlayer=null
                }
                runCatching { start() }
            }
        }
    }

    private fun stopInspectorBusAnimation() {
        inspectorBusHandler.removeCallbacksAndMessages(null)
        inspectorBusView?.animate()?.cancel()
        inspectorBusView?.visibility=View.GONE
        inspectorBusActive=false
        runCatching { inspectorBusPlayer?.stop() }
        runCatching { inspectorBusPlayer?.release() }
        inspectorBusPlayer=null
    }

    private fun setupInspectorUniverseMedia() {
        runCatching { universeVideo?.stopPlayback() }
        runCatching { universeMusicPlayer?.stop() }
        runCatching { universeMusicPlayer?.release() }
        universeMusicPlayer=null
        val palette=themeColors()
        if(currentTheme=="CLASSIC") {
            universeVideo?.visibility=View.GONE
            rootPanel.setBackgroundColor(palette.first)
            return
        }
        rootPanel.setBackgroundColor(Color.TRANSPARENT)
        val videoName=if(currentTheme=="FORTNITE") "fn_bg" else "gow_bg"
        val musicName=if(currentTheme=="FORTNITE") "fn_music" else "gow_music"
        val videoId=resources.getIdentifier(videoName,"raw",packageName)
        if(videoId==0) {
            universeVideo?.visibility=View.GONE
            rootPanel.setBackgroundColor(palette.first)
        } else {
            universeVideo?.visibility=View.VISIBLE
            universeVideo?.setOnPreparedListener { player ->
                player.isLooping=true
                player.setVolume(0f,0f)
                universeVideo?.setVideoSize(player.videoWidth,player.videoHeight)
                if(universeVideoPositionMs>0) {
                    player.setOnSeekCompleteListener {
                        universeVideoPositionMs=0
                        if(inspectorResumed) runCatching { universeVideo?.start() }
                    }
                    universeVideo?.seekTo(universeVideoPositionMs)
                } else if(inspectorResumed) {
                    universeVideo?.start()
                }
            }
            universeVideo?.setVideoURI(Uri.parse("android.resource://$packageName/$videoId"))
        }
        val musicId=resources.getIdentifier(musicName,"raw",packageName)
        if(musicId!=0) {
            universeMusicPlayer=runCatching { MediaPlayer.create(this,musicId) }.getOrNull()?.apply {
                isLooping=true
                setOnCompletionListener { if(inspectorResumed) runCatching { start() } }
            }
        }
        resumeInspectorUniverseMedia()
    }

    private fun resumeInspectorUniverseMedia() {
        if(!inspectorResumed) return
        runCatching {
            universeVideo?.takeIf { it.visibility==View.VISIBLE && !it.isPlaying }?.start()
        }
        runCatching {
            universeMusicPlayer?.let { player ->
                if(!player.isPlaying) {
                    if(universeMusicPositionMs>0) {
                        val position=universeMusicPositionMs
                        universeMusicPositionMs=0
                        player.setOnSeekCompleteListener { if(inspectorResumed) runCatching { player.start() } }
                        player.seekTo(position)
                    } else player.start()
                }
            }
        }
        if(currentTheme=="FORTNITE") startInspectorBusAnimation()
    }

    private fun themeColors():HubPalette = when(currentTheme) {
        "FORTNITE" -> HubPalette(Color.rgb(12,8,38),Color.rgb(0,217,255),Color.rgb(255,230,0),Color.rgb(157,178,245),Color.rgb(35,34,83),"#00D9FF","#1E2D6E","#4B1E6E","#123C68")
        "GOW" -> HubPalette(Color.rgb(18,10,10),Color.rgb(255,69,0),Color.rgb(255,215,0),Color.rgb(184,134,11),Color.rgb(55,25,22),"#FF4500","#3D1414","#4A3B12","#6B2417")
        else -> HubPalette(Color.rgb(8,14,28),Color.rgb(0,224,255),Color.rgb(255,211,76),Color.rgb(174,190,215),Color.rgb(20,31,51),"#D6A93A","#075985","#123C5A","#B7791F")
    }
    private fun localizedInspectorText(value:String):String {
        val index=when(currentLang){"en"->0;"es"->1;"pt"->2;"de"->3;else->-1}
        if(index<0) return value
        val translations=mapOf(
            "INDEX DUMP FORGE" to listOf("DUMP FORGE INDEX","ÍNDICE DUMP FORGE","ÍNDICE DUMP FORGE","DUMP-FORGE-INDEX"),
            "＋ OUVRIR TOUT" to listOf("＋ EXPAND ALL","＋ ABRIR TODO","＋ ABRIR TUDO","＋ ALLE ÖFFNEN"),
            "－ FERMER TOUT" to listOf("－ COLLAPSE ALL","－ CERRAR TODO","－ FECHAR TUDO","－ ALLE SCHLIESSEN"),
            "📋 COPIER LES INFORMATIONS" to listOf("📋 COPY PACKAGE INFO","📋 COPIAR INFORMACIÓN","📋 COPIAR INFORMAÇÕES","📋 PAKETINFOS KOPIEREN"),
            "← PRÉCÉDENT" to listOf("← PREVIOUS","← ANTERIOR","← ANTERIOR","← ZURÜCK"),
            "SUIVANT →" to listOf("NEXT →","SIGUIENTE →","SEGUINTE →","WEITER →"),
            "FERMER" to listOf("CLOSE","CERRAR","FECHAR","SCHLIESSEN"),
            "📋 COPIER" to listOf("📋 COPY","📋 COPIAR","📋 COPIAR","📋 KOPIEREN"),
            "📋 COPIER JSON" to listOf("📋 COPY JSON","📋 COPIAR JSON","📋 COPIAR JSON","📋 JSON KOPIEREN"),
            "Aucun package chargé" to listOf("No package loaded","No hay paquete cargado","Nenhum pacote carregado","Kein Paket geladen"),
            "Aucun fichier indexé." to listOf("No indexed files.","No hay archivos indexados.","Nenhum ficheiro indexado.","Keine Dateien indexiert."),
            "Aucun résultat." to listOf("No results.","Sin resultados.","Sem resultados.","Keine Ergebnisse."),
            "Aucun élément à afficher" to listOf("Nothing to display","Nada que mostrar","Nada para mostrar","Nichts anzuzeigen"),
            "Informations du package copiées." to listOf("Package information copied.","Información del paquete copiada.","Informações do pacote copiadas.","Paketinformationen kopiert."),
            "Format non pris en charge. Formats acceptés : PKG, FPKG, EXFAT, FFPKG et FFPFS." to listOf("Unsupported format. Supported: PKG, EXFAT, FFPKG and FFPFS.","Formato no compatible. Admitidos: PKG, EXFAT, FFPKG y FFPFS.","Formato não suportado. Aceites: PKG, EXFAT, FFPKG e FFPFS.","Nicht unterstütztes Format. Unterstützt: PKG, EXFAT, FFPKG und FFPFS."),
            "Sélectionne d'abord un package." to listOf("Select a package first.","Selecciona primero un paquete.","Selecione um pacote primeiro.","Wähle zuerst ein Paket aus."),
            "Informations du fichier" to listOf("File information","Información del archivo","Informações do ficheiro","Dateiinformationen"),
            "Aperçu du fichier" to listOf("File preview","Vista previa del archivo","Pré-visualização do ficheiro","Dateivorschau"),
            "Extraire uniquement ce fichier" to listOf("Export this file only","Extraer solo este archivo","Exportar apenas este ficheiro","Nur diese Datei exportieren"),
            "Informations copiées." to listOf("Information copied.","Información copiada.","Informação copiada.","Informationen kopiert."),
            "Lecture impossible à cet offset." to listOf("Unable to read at this offset.","No se puede leer en este desplazamiento.","Não foi possível ler neste deslocamento.","Lesen an diesem Offset nicht möglich."),
            "Offset " to listOf("Offset ","Desplazamiento ","Deslocamento ","Offset "),
            "octets / " to listOf("bytes / ","bytes / ","bytes / ","Bytes / "),
            "Arborescence volumineuse" to listOf("Large file tree","Árbol de archivos grande","Árvore de ficheiros extensa","Großer Dateibaum"),
            "Ce package contient " to listOf("This package contains ","Este paquete contiene ","Este pacote contém ","Dieses Paket enthält "),
            " entrées. Pour éviter de bloquer le téléphone, ouvre les dossiers progressivement ou utilise la recherche." to listOf(" entries. To avoid freezing the phone, expand folders gradually or use search."," entradas. Para evitar bloquear el teléfono, abre las carpetas poco a poco o usa la búsqueda."," entradas. Para evitar bloquear o telemóvel, abre as pastas gradualmente ou usa a pesquisa."," Einträge. Um das Telefon nicht zu blockieren, öffne Ordner schrittweise oder verwende die Suche."),
            "FICHIER :" to listOf("FILE:","ARCHIVO:","FICHEIRO:","DATEI:"),
            "Nom : " to listOf("Name: ","Nombre: ","Nome: ","Name: "),
            "Chemin dans le package : " to listOf("Package path: ","Ruta del paquete: ","Caminho no pacote: ","Paketpfad: "),
            "Chemin source : " to listOf("Source path: ","Ruta de origen: ","Caminho de origem: ","Quellpfad: "),
            "Extension : " to listOf("Extension: ","Extensión: ","Extensão: ","Erweiterung: "),
            "Taille exacte : " to listOf("Exact size: ","Tamaño exacto: ","Tamanho exato: ","Exakte Größe: "),
            "Taille lisible : " to listOf("Readable size: ","Tamaño legible: ","Tamanho legível: ","Lesbare Größe: "),
            "Taille hexadécimale : " to listOf("Hex size: ","Tamaño hexadecimal: ","Tamanho hexadecimal: ","Hexadezimale Größe: "),
            "Type : fichier" to listOf("Type: file","Tipo: archivo","Tipo: ficheiro","Typ: Datei"),
            "Source : lecture directe dans le package" to listOf("Source: direct read from package","Origen: lectura directa del paquete","Origem: leitura direta do pacote","Quelle: direktes Lesen aus dem Paket"),
            "Aucun fichier " to listOf("No ","Ningún archivo ","Nenhum ficheiro ","Keine Datei "),
            "détecté dans l’index du package." to listOf("detected in the package index.","detectado en el índice del paquete.","detetado no índice do pacote.","im Paketindex erkannt."),
            "Aperçu limité à 1 Mio." to listOf("Preview limited to 1 MiB.","Vista previa limitada a 1 MiB.","Pré-visualização limitada a 1 MiB.","Vorschau auf 1 MiB begrenzt."),
            "… limite d’affichage atteinte" to listOf("… display limit reached","… se alcanzó el límite de visualización","… limite de visualização atingido","… Anzeigelimit erreicht"),
            "Sans nom" to listOf("Unnamed","Sin nombre","Sem nome","Unbenannt"),
            "Caché" to listOf("Hidden","Oculto","Oculto","Versteckt"),
            "Trophées" to listOf("Trophies","Trofeos","Troféus","Trophäen"),
            "Activités" to listOf("Activities","Actividades","Atividades","Aktivitäten"),
            "Exécutables" to listOf("Executables","Ejecutables","Executáveis","Ausführbare Dateien"),
            "racine" to listOf("root","raíz","raiz","Stamm"),
            "Ce fichier est vide." to listOf("This file is empty.","Este archivo está vacío.","Este ficheiro está vazio.","Diese Datei ist leer."),
            "Aperçu impossible." to listOf("Preview unavailable.","Vista previa no disponible.","Pré-visualização indisponível.","Vorschau nicht verfügbar."),
            "Rapport exporté." to listOf("Report exported.","Informe exportado.","Relatório exportado.","Bericht exportiert."),
            "Aucune jaquette reconnue dans ce package." to listOf("No artwork found in this package.","No se encontró carátula en este paquete.","Nenhuma capa encontrada neste pacote.","Kein Cover in diesem Paket gefunden."),
            "Jaquette illisible." to listOf("Artwork could not be read.","No se pudo leer la carátula.","Não foi possível ler a capa.","Cover konnte nicht gelesen werden."),
            "Impossible d'ouvrir le sélecteur d'enregistrement." to listOf("Unable to open the save picker.","No se puede abrir el selector de guardado.","Não foi possível abrir o seletor de gravação.","Dateiauswahl kann nicht geöffnet werden."),
            "Échec de l'export :" to listOf("Export failed:","Error de exportación:","Falha na exportação:","Export fehlgeschlagen:"),
            "TYPE :" to listOf("TYPE:","TIPO:","TIPO:","TYP:"),
            "PLATEFORME :" to listOf("PLATFORM:","PLATAFORMA:","PLATAFORMA:","PLATTFORM:"),
            "JEU :" to listOf("GAME:","JUEGO:","JOGO:","SPIEL:"),
            "TITLE ID :" to listOf("TITLE ID:","TITLE ID:","TITLE ID:","TITLE-ID:"),
            "CONTENT ID :" to listOf("CONTENT ID:","CONTENT ID:","CONTENT ID:","CONTENT-ID:"),
            "RÉGION :" to listOf("REGION:","REGIÓN:","REGIÃO:","REGION:"),
            "VERSION :" to listOf("VERSION:","VERSIÓN:","VERSÃO:","VERSION:"),
            "FIRMWARE :" to listOf("FIRMWARE:","FIRMWARE:","FIRMWARE:","FIRMWARE:"),
            "SDK :" to listOf("SDK:","SDK:","SDK:","SDK:"),
            "TYPE PS4 :" to listOf("PS4 TYPE:","TIPO PS4:","TIPO PS4:","PS4-TYP:"),
            "FICHIERS :" to listOf("FILES:","ARCHIVOS:","FICHEIROS:","DATEIEN:"),
            "TAILLE DES DONNÉES :" to listOf("DATA SIZE:","TAMAÑO DE DATOS:","TAMANHO DOS DADOS:","DATENGRÖSSE:"),
            "TAILLE DU CONTENEUR :" to listOf("CONTAINER SIZE:","TAMAÑO DEL CONTENEDOR:","TAMANHO DO CONTENTOR:","CONTAINERGRÖSSE:"),
            "CATÉGORIE :" to listOf("CATEGORY:","CATEGORÍA:","CATEGORIA:","KATEGORIE:"),
            "MASTER VERSION :" to listOf("MASTER VERSION:","VERSIÓN MAESTRA:","VERSÃO MESTRA:","MASTER-VERSION:"),
            "CONCEPT ID :" to listOf("CONCEPT ID:","CONCEPT ID:","CONCEPT ID:","CONCEPT-ID:"),
            "PACKAGE :" to listOf("PACKAGE:","PAQUETE:","PACOTE:","PAKET:"),
            "FORMAT NON PRIS EN CHARGE" to listOf("UNSUPPORTED FORMAT","FORMATO NO COMPATIBLE","FORMATO NÃO SUPORTADO","NICHT UNTERSTÜTZTES FORMAT"),
            "Formats acceptés :" to listOf("Supported formats:","Formatos admitidos:","Formatos aceites:","Unterstützte Formate:"),
            "ANALYSE DU PACKAGE" to listOf("PACKAGE ANALYSIS","ANÁLISIS DEL PAQUETE","ANÁLISE DO PACOTE","PAKETANALYSE"),
            "Lecture des index internes, sans extraction." to listOf("Reading internal indexes without extracting files.","Leyendo índices internos sin extraer archivos.","A ler índices internos sem extrair ficheiros.","Interne Indizes werden ohne Extraktion gelesen."),
            "INSPECTION IMPOSSIBLE" to listOf("INSPECTION FAILED","INSPECCIÓN IMPOSIBLE","INSPEÇÃO IMPOSSÍVEL","INSPEKTION NICHT MÖGLICH"),
            "Package chiffré, illisible ou non pris en charge." to listOf("Encrypted, unreadable or unsupported package.","Paquete cifrado, ilegible o no compatible.","Pacote encriptado, ilegível ou não suportado.","Verschlüsseltes, unlesbares oder nicht unterstütztes Paket."),
            "Extraction du fichier :" to listOf("Extracting file:","Extrayendo archivo:","A extrair ficheiro:","Datei wird extrahiert:"),
            "Le reste du package n'est pas extrait." to listOf("The rest of the package is not extracted.","El resto del paquete no se extrae.","O resto do pacote não é extraído.","Der Rest des Pakets wird nicht extrahiert."),
            "Extraction terminée :" to listOf("Extraction complete:","Extracción completada:","Extração concluída:","Extraktion abgeschlossen:"),
            "Échec de l'extraction :" to listOf("Extraction failed:","Error de extracción:","Falha na extração:","Extraktion fehlgeschlagen:"),
            " écrits sur " to listOf(" written out of "," escritos de "," escritos de "," geschrieben von "),
            "Page copiée." to listOf("Page copied.","Página copiada.","Página copiada.","Seite kopiert."),
            "Page hex copiée." to listOf("Hex page copied.","Página hexadecimal copiada.","Página hexadecimal copiada.","Hex-Seite kopiert."),
            "JSON copié." to listOf("JSON copied.","JSON copiado.","JSON copiado.","JSON kopiert."),
            "Aucun PARAM.SFO ou param.json trouvé dans ce package." to listOf("No PARAM.SFO or param.json found in this package.","No se encontró PARAM.SFO ni param.json en este paquete.","Não foi encontrado PARAM.SFO ou param.json neste pacote.","Keine PARAM.SFO oder param.json in diesem Paket gefunden."),
            "Aucun pack de trophées décodable dans ce package." to listOf("No decodable trophy pack found in this package.","No se encontró un paquete de trofeos descodificable.","Não foi encontrado pacote de troféus descodificável.","Kein dekodierbares Trophäenpaket gefunden."),
            "Aucun trophée défini dans ce package." to listOf("No trophies defined in this package.","No hay trofeos definidos en este paquete.","Não existem troféus definidos neste pacote.","Keine Trophäen in diesem Paket definiert."),
            "Les données Activities UDS n’ont pas pu être décodées." to listOf("UDS Activities data could not be decoded.","No se pudieron descodificar los datos UDS Activities.","Não foi possível descodificar os dados UDS Activities.","UDS-Aktivitätsdaten konnten nicht dekodiert werden."),
            "Aperçu limité : le fichier dépasse 1 Mio." to listOf("Preview limited: file exceeds 1 MiB.","Vista previa limitada: el archivo supera 1 MiB.","Pré-visualização limitada: o ficheiro excede 1 MiB.","Vorschau begrenzt: Datei ist größer als 1 MiB."),
            "Paramètres du jeu" to listOf("Game settings","Ajustes del juego","Definições do jogo","Spieleinstellungen"),
            "Lecture " to listOf("Reading ","Lectura ","Leitura ","Lesevorgang "),
            "Fichier extrait : " to listOf("File extracted: ","Archivo extraído: ","Ficheiro extraído: ","Datei extrahiert: "),
            "Extraction incomplète : " to listOf("Incomplete extraction: ","Extracción incompleta: ","Extração incompleta: ","Unvollständige Extraktion: "),
        )
        return translations.entries.sortedByDescending { it.key.length }
            .fold(value) { result, entry -> result.replace(entry.key, entry.value[index]) }
    }

    private fun tr(key:String):String {
        val lang=currentLang
        val words=mapOf(
            "select" to listOf("SÉLECTIONNER UN PACKAGE","SELECT PACKAGE","SELECCIONAR PAQUETE","SELECIONAR PACOTE","PAKET AUSWÄHLEN"),
            "select_hint" to listOf("Sélectionne un package pour afficher ses informations.","Select a package to view its information.","Selecciona un paquete para ver su información.","Selecione um pacote para ver as informações.","Wähle ein Paket aus, um Informationen anzuzeigen."),
            "tree_title" to listOf("ARBORESCENCE DU PACKAGE","PACKAGE FILE TREE","ÁRBOL DE ARCHIVOS","ÁRVORE DE ARQUIVOS","PAKET-DATEIBAUM"),
            "search" to listOf("Rechercher dans tous les dossiers et fichiers…","Search all folders and files…","Buscar en todas las carpetas y archivos…","Pesquisar em todas as pastas e ficheiros…","Alle Ordner und Dateien durchsuchen…"),
            "back" to listOf("RETOUR AU MENU","BACK TO MENU","VOLVER AL MENÚ","VOLTAR AO MENU","ZURÜCK ZUM MENÜ"),
            "param" to listOf("📋 PARAM.SFO","📋 PARAM.SFO","📋 PARAM.SFO","📋 PARAM.SFO","📋 PARAM.SFO"),
            "report" to listOf("📄 RAPPORT","📄 REPORT","📄 INFORME","📄 RELATÓRIO","📄 BERICHT"),
            "internals" to listOf("📦 INTERNES","📦 INTERNALS","📦 INTERNOS","📦 INTERNOS","📦 INTERN"),
            "trophies" to listOf("🏆 TROPHÉES","🏆 TROPHIES","🏆 TROFEOS","🏆 TROFÉUS","🏆 TROPHÄEN"),
            "activities" to listOf("🎮 ACTIVITÉS","🎮 ACTIVITIES","🎮 ACTIVIDADES","🎮 ATIVIDADES","🎮 AKTIVITÄTEN"),
            "executables" to listOf("⚙ EXÉCUTABLES","⚙ EXECUTABLES","⚙ EJECUTABLES","⚙ EXECUTÁVEIS","⚙ AUSFÜHRBARE")
        )
        val idx=when(lang){"en"->1;"es"->2;"pt"->3;"de"->4;else->0}
        return words[key]?.get(idx) ?: key
    }
    private fun hubCard()=LinearLayout(this).apply {
        orientation=LinearLayout.VERTICAL; setPadding(dp(12),dp(10),dp(12),dp(10))
        val p=themeColors()
        background=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(p.card,Color.rgb((Color.red(p.card)*0.82f).toInt().coerceIn(0,255),(Color.green(p.card)*0.82f).toInt().coerceIn(0,255),(Color.blue(p.card)*0.82f).toInt().coerceIn(0,255)))).apply { cornerRadius=dp(15).toFloat(); setStroke(dp(1),Color.parseColor(p.border)) }
        elevation=dp(5).toFloat()
    }
    private fun cardLp()=LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(8); bottomMargin=dp(2) }
    // Même construction visuelle que ConverterActivity.customButton(), adaptée au ruban horizontal.
    private fun hubButton(label:String,kind:String,compact:Boolean,onClick:()->Unit):View {
        val p=themeColors()
        val bgHex=if(kind=="primary") p.primary else p.secondary
        val borderHex=p.border
        val container=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            gravity=Gravity.CENTER_VERTICAL
            setPadding(0,dp(2),0,dp(2))
        }
        val content=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            gravity=Gravity.CENTER
            setPadding(dp(11),dp(8),dp(11),dp(8))
        }
        val normalBg=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(Color.parseColor(bgHex),Color.parseColor(p.press))).apply {
            cornerRadius=dp(10).toFloat()
            setStroke(dp(1),Color.parseColor(borderHex))
        }
        val pressedBg=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(Color.parseColor(p.press),Color.parseColor(bgHex))).apply {
            cornerRadius=dp(10).toFloat()
            setStroke(dp(2),Color.WHITE)
        }
        content.background=normalBg
        content.addView(TextView(this).apply {
            text=localizedInspectorText(label); setTextColor(Color.WHITE); textSize=if(label.contains("MENU")) 12.5f else 11f
            setShadowLayer(dp(5).toFloat(),0f,0f,Color.argb(110,255,255,255))
            setTypeface(null,Typeface.BOLD); gravity=Gravity.CENTER
            maxLines=1
        },LinearLayout.LayoutParams(-2,-2))
        container.addView(content,LinearLayout.LayoutParams(-2,dp(36)))
        content.setOnClickListener {
            runCatching {
                if(android.os.Build.VERSION.SDK_INT>=26) {
                    (getSystemService(VIBRATOR_SERVICE) as? android.os.Vibrator)?.vibrate(
                        android.os.VibrationEffect.createOneShot(120,android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                }
            }
            onClick()
        }
        content.setOnTouchListener { view,event ->
            when(event.action) {
                MotionEvent.ACTION_DOWN -> { view.animate().scaleX(.96f).scaleY(.96f).setDuration(60).start(); view.background=pressedBg }
                MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL -> { view.animate().scaleX(1f).scaleY(1f).setDuration(80).start(); view.background=normalBg }
            }
            false
        }
        return container
    }

    private fun showDirectEditor() {
        val source=selectedUri ?: run { showStyledText("ÉDITEUR DIRECT","Aucune source sélectionnée.",false); return }
        val ext=selectedExtension.lowercase(Locale.ROOT)
        if(ext=="exfat") {
            val partition=detectExfatPartition(source,ext)
            if(partition==null) {
                showStyledText("ÉDITEUR exFAT","Aucun secteur de démarrage exFAT valide n'a été trouvé dans le volume ou ses partitions MBR/GPT.",false)
                return
            }
            selectedExfatPartitionOffset=partition.first
            selectedExfatPartitionLength=partition.second
        }
        val caps=EditorFormatSupport.forExtension(ext).joinToString("\n") { c ->
            val label=when(c.operation) { EditorFormatSupport.Operation.INSPECT->"LECTURE"; EditorFormatSupport.Operation.ADD->"AJOUT"; EditorFormatSupport.Operation.DELETE->"SUPPRESSION"; EditorFormatSupport.Operation.REPLACE->"REMPLACEMENT" }
            label+" : "+(if(c.enabled) "DISPONIBLE" else "NON DISPONIBLE")+"\n"+c.limit
        }
        val options=mutableListOf<String>()
        if(ext=="pkg" || ext=="fpkg") {
            options.add("AJOUTER UNE ENTRÉE PKG")
            options.add("REMPLACER UNE ENTRÉE PKG")
            options.add("SUPPRIMER UNE ENTRÉE PKG")
        }
        if(ext=="ffpkg") {
            options.add("REMPLACER UN FICHIER UFS2")
            options.add("SUPPRIMER UN FICHIER UFS2")
        }
        if(ext=="exfat") {
            options.add("AJOUTER UN FICHIER exFAT")
            options.add("REMPLACER UN FICHIER exFAT")
            options.add("SUPPRIMER UN FICHIER exFAT")
        }
        if(ext=="ffpfs") {
            options.add("REMPLACER UN FICHIER PFS")
            options.add("SUPPRIMER UN FICHIER PFS")
        }
        options.add("ÉDITER UN DUMP PS4 / PS5")
        options.add("CAPACITÉS ET LIMITES")
        showStyledChoices("ÉDITEUR DIRECT",options) { choice ->
            when(options[choice]) {
                "AJOUTER UNE ENTRÉE PKG" -> promptDirectPath("NOUVEAU CHEMIN INTERNE PKG") { path -> pickDirectReplacement("pkg_add",path) }
                "AJOUTER UN FICHIER exFAT" -> promptDirectPath("CHEMIN DE DESTINATION exFAT") { path -> pickDirectReplacement("exfat_add",path) }
                "REMPLACER UNE ENTRÉE PKG" -> promptDirectPath("CHEMIN INTERNE PKG") { path -> pickDirectReplacement("pkg",path) }
                "SUPPRIMER UNE ENTRÉE PKG" -> promptDirectPath("CHEMIN INTERNE PKG À SUPPRIMER") { path ->
                    showStyledChoices("PKG : SUPPRESSION DIRECTE DANS LA TABLE",listOf("ANNULER","CONFIRMER LA SUPPRESSION")) { selected ->
                        if(selected==1) runDirectEditorTask("SUPPRESSION PKG") {
                            val result=PkgInPlaceEditor(this,source).deleteEntryByName(path,true)
                            "Entrée "+path+" retirée de la table du PKG d'origine. Nouvelle table : "+result.newEntryCount+" entrées. Les octets de données restent dans le conteneur ; signature et empreintes invalidées."
                        }
                    }
                }
                "REMPLACER UN FICHIER UFS2" -> promptDirectPath("CHEMIN INTERNE FFPKG") { path -> pickDirectReplacement("ffpkg",path) }
                "SUPPRIMER UN FICHIER UFS2" -> promptDirectPath("CHEMIN INTERNE FFPKG À SUPPRIMER") { path ->
                    showStyledChoices("FFPKG : RETIRER L'ENTRÉE DU RÉPERTOIRE",listOf("ANNULER","CONFIRMER LA SUPPRESSION")) { selected ->
                        if(selected==1) runDirectEditorTask("SUPPRESSION UFS2") {
                            val result=FfpkgInPlaceEditor(this,source).deleteFileByPath(path)
                            "Entrée "+path+" retirée du répertoire UFS2. Inode "+result.targetInode+" ; compteur de liens décrémenté. L'inode et ses blocs ne sont pas libérés."
                        }
                    }
                }
                "REMPLACER UN FICHIER exFAT" -> promptDirectPath("CHEMIN INTERNE exFAT") { path -> pickDirectReplacement("exfat",path) }
                "SUPPRIMER UN FICHIER exFAT" -> promptDirectPath("CHEMIN INTERNE exFAT À SUPPRIMER") { path ->
                    showStyledChoices("exFAT : SUPPRIMER ET LIBÉRER LES CLUSTERS",listOf("ANNULER","CONFIRMER LA SUPPRESSION")) { selected ->
                        if(selected==1) runDirectEditorTask("SUPPRESSION exFAT") {
                            val result=ExfatPathEditor(this,source,selectedExfatPartitionOffset,selectedExfatPartitionLength).deletePath(path)
                            val reclamationMessage = when (result.clustersReclaimed) {
                                true -> "Clusters de données et entrées FAT/bitmap libérés dans la même transaction."
                                false -> "Aucun cluster de données n'était alloué."
                            }
                            "Entrée $path supprimée directement dans le volume. ${result.entrySetBytes} octets d'entry-set traités ; $reclamationMessage"
                        }
                    }
                }
                "REMPLACER UN FICHIER PFS" -> promptDirectPath("CHEMIN INTERNE FFPFS") { path -> pickDirectReplacement("ffpfs",path) }
                "SUPPRIMER UN FICHIER PFS" -> promptDirectPath("CHEMIN INTERNE FFPFS À SUPPRIMER") { path ->
                    showStyledChoices("PFS : SUPPRESSION • INODE/BLOCS CONSERVÉS • CRC NON MIS À JOUR",listOf("ANNULER","CONFIRMER LA SUPPRESSION EXPERTE")) { selected ->
                        if(selected==1) runDirectEditorTask("SUPPRESSION PFS") {
                            val result=PfsInPlaceEditor(this,source).deleteFileByPath(path)
                            "Entrée "+path+" retirée du répertoire PFS. "+result.directoryRecordBytes+" octets de record compactés ; lien inode restant : "+result.linkCountAfter+". L'inode et ses blocs de données ne sont pas récupérés ; CRC et manifestes externes non recalculés."
                        }
                    }
                }
                "ÉDITER UN DUMP PS4 / PS5" -> {
                    val intent=Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply { addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) }
                    startActivityForResult(intent,directDumpTreePick)
                }
                "CAPACITÉS ET LIMITES" -> showStyledText("CAPACITÉS",caps,false)
            }
        }
    }

    /** Détecte le volume exFAT et les limites de sa partition dans une image brute MBR/GPT. */
    private fun detectExfatPartition(uri:Uri,extension:String):Pair<Long,Long?>? {
        fun isBoot(bytes:ByteArray?) = bytes!=null && bytes.size>=512 &&
            bytes.copyOfRange(3,11).contentEquals("EXFAT   ".toByteArray()) &&
            (ByteBuffer.wrap(bytes,510,2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xffff)==0xaa55
        val first=DumpForgeInspector.readSourceRange(this,uri,extension,0L,512)
        if(isBoot(first)) return 0L to null
        if(first!=null && first.size>=512 &&
            (ByteBuffer.wrap(first,510,2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xffff)==0xaa55) {
            for(index in 0 until 4) {
                val at=446+index*16
                val type=first[at+4].toInt() and 0xff
                val lba=ByteBuffer.wrap(first,at+8,4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffffffffL
                val sectors=ByteBuffer.wrap(first,at+12,4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffffffffL
                if(type==0x07 && lba>0L && sectors>0L && lba<=Long.MAX_VALUE/512L) {
                    val candidate=lba*512L
                    val length=runCatching { Math.multiplyExact(sectors,512L) }.getOrNull() ?: continue
                    if(isBoot(DumpForgeInspector.readSourceRange(this,uri,extension,candidate,512))) return candidate to length
                }
            }
        }
        val gpt=DumpForgeInspector.readSourceRange(this,uri,extension,512L,512)
        if(gpt==null || gpt.size<512 || !gpt.copyOfRange(0,8).contentEquals("EFI PART".toByteArray())) return null
        val entriesLba=ByteBuffer.wrap(gpt,72,8).order(ByteOrder.LITTLE_ENDIAN).long
        val entryCount=ByteBuffer.wrap(gpt,80,4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffffffffL
        val entrySize=ByteBuffer.wrap(gpt,84,4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xffffffffL
        if(entriesLba<0L || entriesLba>Long.MAX_VALUE/512L || entrySize !in 128L..4096L || entryCount<=0L) return null
        val count=minOf(entryCount,128L)
        val tableLength=try { Math.multiplyExact(count,entrySize) } catch(_:ArithmeticException) { return null }
        if(tableLength<=0L || tableLength>1024L*1024L) return null
        val tableOffset=entriesLba*512L
        val table=DumpForgeInspector.readSourceRange(this,uri,extension,tableOffset,tableLength.toInt()) ?: return null
        val basicDataGuid=byteArrayOf(0x28,0x73,0x2A,0xC1.toByte(),0x1F,0xF8.toByte(),0xD2.toByte(),0x11,0xBA.toByte(),0x4B,0x00,0xA0.toByte(),0xC9.toByte(),0x3E,0xC9.toByte(),0x3C)
        for(index in 0 until count.toInt()) {
            val at=index*entrySize.toInt()
            if(at<0 || at+48>table.size || !table.copyOfRange(at,at+16).contentEquals(basicDataGuid)) continue
            val startLba=ByteBuffer.wrap(table,at+32,8).order(ByteOrder.LITTLE_ENDIAN).long
            val lastLba=ByteBuffer.wrap(table,at+40,8).order(ByteOrder.LITTLE_ENDIAN).long
            if(startLba<=0L || lastLba<startLba || startLba>Long.MAX_VALUE/512L) continue
            val sectors=try { Math.addExact(lastLba-startLba,1L) } catch(_:ArithmeticException) { continue }
            val length=runCatching { Math.multiplyExact(sectors,512L) }.getOrNull() ?: continue
            val candidate=startLba*512L
            if(isBoot(DumpForgeInspector.readSourceRange(this,uri,extension,candidate,512))) return candidate to length
        }
        return null
    }

    private fun promptDirectPath(title:String,onContinue:(String)->Unit) {
        val dialog=Dialog(this); val colors=themeColors()
        val panel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(14),dp(14),dp(14),dp(14)); background=GradientDrawable().apply { setColor(colors.card); cornerRadius=dp(12).toFloat(); setStroke(dp(2),Color.parseColor(colors.border)) } }
        panel.addView(TextView(this).apply { text=title; textSize=15f; setTextColor(colors.second); typeface=Typeface.DEFAULT_BOLD })
        val input=EditText(this).apply { hint="sce_sys/param.sfo"; setTextColor(Color.WHITE); setHintTextColor(colors.fourth); setSingleLine(true) }
        panel.addView(input,LinearLayout.LayoutParams(-1,dp(48)))
        val actions=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        actions.addView(hubButton("ANNULER","secondary",false) { dialog.dismiss() },LinearLayout.LayoutParams(0,dp(42),1f))
        actions.addView(hubButton("CONTINUER","primary",false) {
            val path=input.text.toString().trim()
            if(path.isBlank() || path.split('/').any { it.isBlank() || it=="." || it==".." }) Toast.makeText(this@PkgInspectorHost,"Chemin interne invalide",Toast.LENGTH_SHORT).show()
            else { dialog.dismiss(); onContinue(path) }
        },LinearLayout.LayoutParams(0,dp(42),1f))
        panel.addView(actions); dialog.setContentView(panel); dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels-dp(36)).coerceAtLeast(dp(260)),-2)
    }

    private fun pickDirectReplacement(mode:String,path:String) {
        directEditorMode=mode; directEditorPath=path
        val intent=Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type="*/*"; addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) }
        startActivityForResult(intent,directEditorPick)
    }

    private fun runDirectEditorTask(title:String,operation:()->String) {
        val loading=styledLoading(title,"Écriture directe dans la source sélectionnée…")
        worker.execute {
            val result=try { "OK\n"+operation() } catch(error:Exception) { "ÉCHEC\n"+(error.message ?: error.javaClass.simpleName) }
            runOnUiThread { if(!isFinishing && !isDestroyed) { loading.dismiss(); showStyledText(title,result,false) } }
        }
    }

    private fun showDumpEditor(treeUri:Uri) {
        val platform=try { SafDumpInPlaceEditor(this,treeUri).validateDump().name } catch(error:Exception) {
            showStyledText("DUMP REFUSÉ",error.message ?: "Structure invalide",false); return
        }
        showStyledChoices("DUMP "+platform,listOf("AJOUTER UN FICHIER","REMPLACER UN FICHIER","SUPPRIMER UNE ENTRÉE")) { index ->
            val mode=listOf("add","replace","delete")[index]
            promptDirectPath("CHEMIN RELATIF AU DUMP") { path ->
                if(mode=="delete") showStyledChoices("SUPPRESSION DÉFINITIVE DANS LE DUMP",listOf("ANNULER","CONFIRMER LA SUPPRESSION")) { selected ->
                    if(selected==1) runDirectEditorTask("SUPPRESSION DIRECTE") {
                        SafDumpInPlaceEditor(this,treeUri).deleteEntry(path)
                        "Entrée supprimée dans le dump sélectionné : "+path
                    }
                } else {
                    val actionLabel=if(mode=="add") "AJOUT DIRECT DANS LE DUMP" else "REMPLACEMENT DIRECT DANS LE DUMP"
                    showStyledChoices(actionLabel+" — SOURCE MODIFIÉE SUR PLACE",listOf("ANNULER","CHOISIR LE FICHIER")) { selected ->
                        if(selected==1) {
                            directDumpUri=treeUri; directDumpPath=path; directDumpMode=mode
                            val intent=Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type="*/*"; addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) }
                            startActivityForResult(intent,directDumpFilePick)
                        }
                    }
                }
            }
        }
    }

    private fun rebuildActionStrip() {
        actionStrip.removeAllViews()
        val actions=listOf(
            Triple("📦 EXTRAIRE SÉLECTION","primary") { requestBatchExport() },
            Triple("ℹ INFORMATIONS","secondary") { showPackageInformation() },
            Triple(tr("param"),"secondary") { showPackageParameters() },
            Triple(tr("report"),"secondary") { requestMetadataReport() },
            Triple(tr("internals"),"secondary") { showPackageInternals() },
            Triple(tr("trophies"),"secondary") { showTrophies() },
            Triple(tr("activities"),"secondary") { showActivities() },
            Triple(tr("executables"),"secondary") { showExecutables() }
        )
        actions.forEach { (label,kind,action) ->
            actionStrip.addView(hubButton(label,kind,true,action),LinearLayout.LayoutParams(-2,dp(38)).apply { rightMargin=dp(7) })
        }
    }
    private fun styledInfo(raw:String):CharSequence {
        val localized=localizedInspectorText(raw)
        val out=SpannableStringBuilder(localized)
        val labelColor=themeColors().second
        // Les libellés restent bleus ; les valeurs passent en jaune chaud et en gras.
        val valueColor=android.graphics.Color.rgb(255, 211, 76)
        val lines=localized.split("\n")
        var start=0
        lines.forEachIndexed { index,line ->
            val colon=line.indexOf(':')
            if(colon>0) {
                out.setSpan(StyleSpan(Typeface.BOLD),start,start+colon,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.setSpan(ForegroundColorSpan(labelColor),start,start+colon,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                val valueStart=(start+colon+1).coerceAtMost(start+line.length)
                if(valueStart<start+line.length) {
                    out.setSpan(StyleSpan(Typeface.BOLD),valueStart,start+line.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    out.setSpan(ForegroundColorSpan(valueColor),valueStart,start+line.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            } else if(index==0 && line.isNotBlank()) {
                out.setSpan(StyleSpan(Typeface.BOLD),start,start+line.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.setSpan(ForegroundColorSpan(themeColors().third),start,start+line.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            start+=line.length+1
        }
        return out
    }
    private fun styleTree() {
        val p=themeColors()
        metadata.setTextColor(p.fourth)
        analysisStatus.setTextColor(p.third)
        analysisProgress.indeterminateTintList=android.content.res.ColorStateList.valueOf(p.third)
    }
    private fun menuText(fr:String,en:String,es:String,pt:String,de:String):String = when(currentLang){"en"->en;"es"->es;"pt"->pt;"de"->de;else->fr}
    private fun showInspectorMenu() {
        val p=themeColors()
        val includeUniverse=BuildConfig.FLAVOR!="lite"
        HubSharedMenu.show(
            activity=this,cardColor=p.card,borderColor=p.border,primaryColor=p.third,
            labels=HubSharedMenu.Labels(
                title="⚙️ "+menuText("OPTIONS & MENU","OPTIONS & MENU","OPCIONES Y MENÚ","OPÇÕES E MENU","OPTIONEN & MENÜ"),
                mode=menuText("📂 Fusion / Splitter","📂 Merger / Splitter","📂 Fusión / Divisor","📂 Fusão / Divisor","📂 Zusammenfügen / Teilen"),
                converter=menuText("🔄 Convertisseur","🔄 Converter","🔄 Convertidor","🔄 Conversor","🔄 Konverter"),
                inspector="🔍 Pkg Inspector",
                universe=menuText("🎨 Changer d'Univers","🎨 Change Universe","🎨 Cambiar universo","🎨 Mudar universo","🎨 Universum ändern"),
                language=menuText("🌐 Changer la Langue","🌐 Change Language","🌐 Cambiar idioma","🌐 Mudar idioma","🌐 Sprache ändern"),
                updates=menuText("🔄 Vérifier les mises à jour","🔄 Check for updates","🔄 Buscar actualizaciones","🔄 Verificar atualizações","🔄 Nach Updates suchen"),
                bug=menuText("🐞 Signaler un bug","🐞 Report a bug","🐞 Informar de un error","🐞 Reportar um erro","🐞 Fehler melden"),
                about=menuText("ℹ️ À propos","ℹ️ About","ℹ️ Acerca de","ℹ️ Sobre","ℹ️ Über")
            ),
            includeUniverse=includeUniverse,
            onMode={
                val prefs=getSharedPreferences("pkg_prefs",MODE_PRIVATE)
                val mode=if(prefs.getString("app_mode","MERGE")=="SPLIT") "MERGE" else "SPLIT"
                prefs.edit().putString("app_mode",mode).apply()
                inspectorReturnToConverter=false
                closePkgInspectorScreen()
            },
            onConverter={ inspectorReturnToConverter=false; hidePkgInspectorForScreenSwitch(); showConverterScreen() },
            onInspector={ Toast.makeText(this,menuText("Vous êtes déjà dans Pkg Inspector.","You are already in Pkg Inspector.","Ya estás en Pkg Inspector.","Você já está no Pkg Inspector.","Du bist bereits im Pkg Inspector."),Toast.LENGTH_SHORT).show() },
            onUniverse={ if(includeUniverse) chooseInspectorTheme() },
            // Réutiliser les fenêtres et traitements de MainActivity/Convertisseur.
            // Le retour vers Pkg Inspector est géré par return_to_inspector_after_action.
            onLanguage={ chooseInspectorLanguage() },
            onUpdates={ openMainHub("open_update_check") },
            onBug={ openMainHub("open_bug_report") },
            onAbout={ showStyledText("À PROPOS","PS PKG Freedom Hub v${BuildConfig.VERSION_NAME}\nPkg Inspector — inspection, extraction sélective, ajout et suppression de fichiers.",false) }
        )
    }
    private fun checkInspectorUpdates() {
        Toast.makeText(this,tr("toast_checking_updates"),Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val url=URL("https://api.github.com/repos/Ridagames/PS-PKG-FREEDOM-HUB/releases/latest")
                val conn=url.openConnection() as HttpURLConnection
                conn.requestMethod="GET"
                conn.setRequestProperty("User-Agent","PkgMerger-App")
                conn.connectTimeout=5000
                if(conn.responseCode==200) {
                    val response=conn.inputStream.bufferedReader().use { it.readText() }
                    val tag=Regex(""" "tag_name"\s*:\s*"([^"]+)" """.trim()).find(response)
                    if(tag!=null) {
                        val latest=tag.groupValues[1].removePrefix("v")
                        runOnUiThread {
                            if(isInspectorVersionNewer(latest,BuildConfig.VERSION_NAME)) showInspectorUpdateDialog(latest)
                            else Toast.makeText(this,tr("toast_already_up_to_date"),Toast.LENGTH_SHORT).show()
                        }
                    } else runOnUiThread { Toast.makeText(this,tr("toast_no_apk_found"),Toast.LENGTH_LONG).show() }
                } else runOnUiThread { Toast.makeText(this,"${tr("toast_server_error")} (${conn.responseCode}).",Toast.LENGTH_LONG).show() }
                conn.disconnect()
            } catch(e:Exception) {
                runOnUiThread { Toast.makeText(this,"${tr("toast_check_failed")} : ${e.message}",Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    private fun showInspectorUpdateDialog(newVersion:String) {
        val cfg=inspectorDialogTheme()
        val view=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; setPadding(dp(16),dp(16),dp(16),dp(16))
            background=GradientDrawable().apply { setColor(cfg.card); cornerRadius=dp(10).toFloat(); setStroke(dp(2),Color.parseColor(cfg.border)) }
        }
        view.addView(TextView(this).apply {
            text="🎉 Mise à jour disponible (v$newVersion) !"; textSize=14f; setTextColor(cfg.primaryText)
            setTypeface(null,Typeface.BOLD); setPadding(0,0,0,dp(8))
        })
        view.addView(TextView(this).apply {
            text="Une nouvelle version est disponible. Quelle version souhaites-tu télécharger ?"
            textSize=12f; setTextColor(Color.WHITE); setPadding(0,0,0,dp(12))
        })
        val full=Button(this).apply {
            text="⭐ Version Full (Avec univers)"; setTextColor(cfg.primaryText); textSize=12f
            setTypeface(null,Typeface.BOLD); setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { downloadAndInstallInspectorApk("https://github.com/Ridagames/Pkg-merge/releases/latest/download/PkgMerger-v${newVersion}-full.apk") }
        }
        view.addView(full,LinearLayout.LayoutParams(-1,-2))
        val lite=Button(this).apply {
            text="⚡ Version Lite (Allégée sans univers)"; setTextColor(Color.CYAN); textSize=12f
            setTypeface(null,Typeface.BOLD); setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { downloadAndInstallInspectorApk("https://github.com/Ridagames/Pkg-merge/releases/latest/download/PkgMerger-v${newVersion}-lite.apk") }
        }
        view.addView(lite,LinearLayout.LayoutParams(-1,-2))
        val later=Button(this).apply { text="Plus tard"; setTextColor(Color.GRAY); textSize=11f; setBackgroundColor(Color.TRANSPARENT) }
        view.addView(later,LinearLayout.LayoutParams(-1,-2))
        val dialog=android.app.AlertDialog.Builder(this).setView(view).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        later.setOnClickListener { dialog.dismiss() }
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
    }

    private fun downloadAndInstallInspectorApk(apkUrl:String) {
        Toast.makeText(this,"📥 Téléchargement en cours...",Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val connection=URL(apkUrl).openConnection() as HttpURLConnection
                connection.connectTimeout=15000; connection.readTimeout=30000
                connection.connect()
                val apkFile=java.io.File(getExternalFilesDir(null),"update.apk")
                if(apkFile.exists()) apkFile.delete()
                connection.inputStream.use { input -> java.io.FileOutputStream(apkFile).use { output -> input.copyTo(output) } }
                connection.disconnect()
                runOnUiThread {
                    Toast.makeText(this,"✅ Téléchargement terminé.",Toast.LENGTH_SHORT).show()
                    try {
                        val uri=if(android.os.Build.VERSION.SDK_INT>=android.os.Build.VERSION_CODES.N)
                            androidx.core.content.FileProvider.getUriForFile(this,"$packageName.fileprovider",apkFile)
                        else Uri.fromFile(apkFile)
                        startActivity(Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri,"application/vnd.android.package-archive")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        })
                    } catch(error:Exception) {
                        Toast.makeText(this,"Erreur d'installation : ${error.message}",Toast.LENGTH_LONG).show()
                    }
                }
            } catch(error:Exception) {
                runOnUiThread { Toast.makeText(this,"❌ Erreur de téléchargement : ${error.message}",Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    private fun isInspectorVersionNewer(remote: String, local: String): Boolean {
        val remoteParts = remote.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val localParts = local.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        for (index in 0 until maxOf(remoteParts.size,localParts.size)) {
            val r = remoteParts.getOrNull(index) ?: 0
            val l = localParts.getOrNull(index) ?: 0
            if (r > l) return true
            if (r < l) return false
        }
        return false
    }

    private fun showInspectorBugReportDialog() {
        val cfg=inspectorDialogTheme()
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(18),dp(16),dp(18),dp(14))
            background=GradientDrawable().apply {
                setColor(cfg.card)
                cornerRadius=dp(12).toFloat()
                setStroke(dp(2),Color.parseColor(cfg.border))
            }
        }
        val title=TextView(this).apply {
            text="🐞  "+menuText("SIGNALER UN BUG","REPORT A BUG","INFORMAR DE UN ERROR","REPORTAR UM ERRO","FEHLER MELDEN")
            textSize=15f; setTextColor(cfg.primaryText); setTypeface(null,Typeface.BOLD); setPadding(0,0,0,dp(12))
        }
        panel.addView(title)
        val descriptionLabel=TextView(this).apply {
            text=menuText("DESCRIPTION DU PROBLÈME","PROBLEM DESCRIPTION","DESCRIPCIÓN DEL PROBLEMA","DESCRIÇÃO DO PROBLEMA","PROBLEMBESCHREIBUNG")
            textSize=11f; setTextColor(cfg.secondaryText); setTypeface(Typeface.MONOSPACE,Typeface.BOLD); setPadding(0,0,0,dp(6))
        }
        panel.addView(descriptionLabel)
        val description=EditText(this).apply {
            hint=menuText("Décris le problème rencontré…","Describe the problem…","Describe el problema…","Descreva o problema…","Beschreibe das Problem…")
            minLines=4; maxLines=6; gravity=Gravity.TOP or Gravity.START; textSize=13f
            setTextColor(Color.WHITE); setHintTextColor(cfg.dim); setPadding(dp(12),dp(10),dp(12),dp(10))
            background=GradientDrawable().apply { setColor(cfg.bg); cornerRadius=dp(7).toFloat(); setStroke(dp(1),Color.parseColor(cfg.border)) }
        }
        panel.addView(description,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(12) })
        fun actionButton(label:String,colors:Pair<String,String>,action:()->Unit):Button = Button(this).apply {
            text=label; isAllCaps=false; textSize=12f; setTypeface(null,Typeface.BOLD); setTextColor(Color.WHITE)
            background=GradientDrawable().apply { setColor(Color.parseColor(colors.first)); cornerRadius=dp(7).toFloat(); setStroke(dp(2),Color.parseColor(colors.second)) }
            setPadding(dp(10),dp(8),dp(10),dp(8)); setOnClickListener { action() }
        }
        inspectorBugScreenshotUri=null
        val screenshotButton=actionButton(menuText("📎 Joindre une capture","📎 Attach a screenshot","📎 Adjuntar captura","📎 Anexar captura","📎 Screenshot anhängen"),cfg.btnDir) {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE); type="image/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            },inspectorBugScreenshotRequestCode)
        }
        panel.addView(screenshotButton,LinearLayout.LayoutParams(-1,dp(44)).apply { bottomMargin=dp(4) })
        inspectorBugScreenshotLabel=TextView(this).apply {
            text=menuText("Aucune capture sélectionnée","No screenshot selected","No hay captura seleccionada","Nenhuma captura selecionada","Kein Screenshot ausgewählt")
            textSize=11f; setTextColor(cfg.dim); setPadding(dp(4),dp(2),dp(4),dp(8))
        }
        panel.addView(inspectorBugScreenshotLabel)
        val dialog=android.app.AlertDialog.Builder(this).setView(panel).create()
        lateinit var send:Button
        send=actionButton(menuText("Envoyer","Send","Enviar","Enviar","Senden"),cfg.btnGo) {
            val report=description.text.toString().trim()
            if(report.isBlank()) {
                description.error=menuText("Décris le problème","Describe the problem","Describe el problema","Descreva o problema","Beschreibe das Problem")
                return@actionButton
            }
            send.isEnabled=false; send.text=menuText("Envoi en cours…","Sending…","Enviando…","A enviar…","Wird gesendet…")
            sendInspectorBugReport(report,inspectorBugScreenshotUri,send,dialog)
        }
        panel.addView(send,LinearLayout.LayoutParams(-1,dp(48)).apply { bottomMargin=dp(6) })
        val cancel=actionButton(menuText("Annuler","Cancel","Cancelar","Cancelar","Abbrechen"),cfg.btnCancel) { dialog.dismiss() }
        panel.addView(cancel,LinearLayout.LayoutParams(-1,dp(44)))
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
    }

    private fun inspectorScreenshotName(uri:Uri):String {
        return try {
            contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
                if(it.moveToFirst()) it.getString(0).orEmpty() else ""
            }.orEmpty().ifBlank { "screenshot.jpg" }
        } catch (_:Exception) { "screenshot.jpg" }
    }

    private fun sendInspectorBugReport(description:String,screenshot:Uri?,sendButton:Button,dialog:Dialog) {
        val diagnostics=buildString {
            appendLine("Application : PS PKG Freedom Hub / Pkg Inspector")
            appendLine("Version : ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            appendLine("Edition : ${BuildConfig.FLAVOR}")
            appendLine("Android : ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
            appendLine("Device : ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
            appendLine("Source format : ${selectedExtension}")
            appendLine("Universe : ${currentTheme}")
            appendLine("Language : ${currentLang}")
        }
        Thread {
            var connection:HttpURLConnection?=null
            var responseCode=-1
            var responseText=""
            try {
                if(screenshot==null) {
                    val payload=JSONObject().apply {
                        put("service_id","service_fgrpqil")
                        put("template_id","template_bchg944")
                        put("user_id","07lousmtZhhwtJZAG")
                        put("template_params",JSONObject().apply {
                            put("subject","Bug report - PS PKG Freedom Hub ${BuildConfig.VERSION_NAME} / Inspector")
                            put("message",description)
                            put("diagnostics",diagnostics)
                        })
                    }
                    connection=(URL("https://api.emailjs.com/api/v1.0/email/send").openConnection() as HttpURLConnection).apply {
                        requestMethod="POST"
                        connectTimeout=15000
                        readTimeout=30000
                        doOutput=true
                        setRequestProperty("Accept","application/json")
                        setRequestProperty("Content-Type","application/json; charset=utf-8")
                    }
                    connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                } else {
                    val imageBytes=contentResolver.openInputStream(screenshot)?.use { it.readBytes() }
                        ?: throw IllegalStateException("Impossible de lire la capture sélectionnée")
                    if(imageBytes.isEmpty()) throw IllegalStateException("La capture sélectionnée est vide")
                    if(imageBytes.size>5*1024*1024) throw IllegalStateException("La capture dépasse la limite de 5 Mo")
                    val rawName=inspectorScreenshotName(screenshot)
                    val safeName=rawName.replace("\\","_").replace("\"","").replace("\r","").replace("\n","")
                    val payload=JSONObject().apply {
                        put("token","RIDA_PKG_HUB_2026_PRIVATE_TOKEN")
                        put("description",description)
                        put("diagnostics",diagnostics)
                        put("fileName",safeName)
                        put("mimeType",contentResolver.getType(screenshot) ?: "image/jpeg")
                        put("screenshotBase64",android.util.Base64.encodeToString(imageBytes,android.util.Base64.NO_WRAP))
                    }
                    connection=(URL("https://script.google.com/macros/s/AKfycbwmqwamqIUSd5eIpIHy8JBKOPk9pWzHgY1HnVl7qzyjU-6UvtpmKkLdlQu2zWYpMgo/exec").openConnection() as HttpURLConnection).apply {
                        requestMethod="POST"
                        connectTimeout=20000
                        readTimeout=60000
                        doOutput=true
                        instanceFollowRedirects=true
                        setRequestProperty("Accept","text/plain")
                        setRequestProperty("Content-Type","application/json; charset=utf-8")
                    }
                    connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                }
                responseCode=connection.responseCode
                responseText=try {
                    val stream=if(responseCode in 200..299) connection.inputStream else connection.errorStream
                    stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                } catch (_:Exception) { "" }
                val success=if(screenshot==null) responseCode==HttpURLConnection.HTTP_OK && responseText.trim().equals("OK",true)
                    else responseCode in 200..299 && responseText.trim().equals("OK",true)
                runOnUiThread {
                    if(isFinishing || isDestroyed) return@runOnUiThread
                    if(success) {
                        inspectorBugScreenshotUri=null
                        inspectorBugScreenshotLabel=null
                        dialog.dismiss()
                        Toast.makeText(this,menuText("Signalement envoyé.","Report sent.","Informe enviado.","Relatório enviado.","Meldung gesendet."),Toast.LENGTH_LONG).show()
                    } else {
                        sendButton.isEnabled=true
                        sendButton.text=menuText("ENVOYER","SEND","ENVIAR","ENVIAR","SENDEN")
                        Toast.makeText(this,menuText("Échec de l'envoi : ","Sending failed: ","Error al enviar: ","Falha no envio: ","Senden fehlgeschlagen: ")+responseText.take(180).ifBlank { "HTTP $responseCode" },Toast.LENGTH_LONG).show()
                    }
                }
            } catch(error:Exception) {
                runOnUiThread {
                    if(isFinishing || isDestroyed) return@runOnUiThread
                    sendButton.isEnabled=true
                    sendButton.text=menuText("ENVOYER","SEND","ENVIAR","ENVIAR","SENDEN")
                    Toast.makeText(this,menuText("Échec de l'envoi : ","Sending failed: ","Error al enviar: ","Falha no envio: ","Senden fehlgeschlagen: ")+(error.message ?: "Network error"),Toast.LENGTH_LONG).show()
                }
            } finally {
                connection?.disconnect()
            }
        }.start()
    }

    private fun openMainHub(action:String) {
        val intent=Intent(this,MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(action,true)
            if(action=="open_bug_report" || action=="open_update_check") putExtra("return_to_inspector_after_action",true)
        }
        startActivity(intent)
    }
    private fun chooseInspectorLanguage() {
        val cfg=inspectorDialogTheme()
        HubSharedMenu.showLanguagePicker(this,cfg.card,cfg.border,cfg.primaryText,currentLang) { selected ->
            if(selected!=currentLang) {
                // Le sélecteur est déjà partagé avec le Convertisseur.
                // La confirmation de redémarrage est affichée par MainActivity,
                // exactement comme dans le flux du Convertisseur.
                getSharedPreferences("pkg_prefs",MODE_PRIVATE).edit()
                    .putString("lang",selected)
                    .putBoolean("reopen_pkg_inspector_after_restart",true)
                    .apply()
                currentLang=selected
                openMainHub("open_inspector_language_restart")
            }
        }
    }

    private fun chooseInspectorTheme() {
        val p=themeColors()
        HubSharedMenu.showUniversePicker(this,p.card,p.border,p.third,currentTheme,currentLang) { selected ->
            getSharedPreferences("pkg_prefs",MODE_PRIVATE).edit().putString("theme",selected).apply()
            currentTheme=selected
            recreate()
        }
    }

    private fun choosePackage() {
        val i=Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type="*/*"; addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) }
        startActivityForResult(i,7412)
    }
    @Deprecated("Compatibilité avec la structure actuelle du projet")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==directEditorPick) {
            val mode=directEditorMode; val path=directEditorPath
            directEditorMode=null; directEditorPath=null
            val replacement=data?.data
            if(resultCode!=RESULT_OK || mode==null || path==null || replacement==null) return
            try { contentResolver.takePersistableUriPermission(replacement,Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_:Exception) {}
            val source=selectedUri ?: return
            if(mode=="pkg_add") showStyledChoices("AJOUT PKG DIRECT — ESPACE PRÉALLOUÉ NUL OBLIGATOIRE — SOURCE NON REDIMENSIONNÉE — SIGNATURE INVALIDÉE",listOf("ANNULER","CONFIRMER L'AJOUT EXPERT")) { selected ->
                if(selected==1) runDirectEditorTask("AJOUT PKG") {
                    val result=PkgInPlaceEditor(this,source).addEntry(path,replacement,true)
                    "Entrée "+path+" ajoutée directement au PKG source. ID "+result.entryId+" ; "+result.length+" octets ; "+result.newEntryCount+" entrées. Aucun fichier PKG secondaire créé ; signature et empreintes invalidées."
                }
            }
            else if(mode=="pkg") showStyledChoices("PKG : REMPLACEMENT DIRECT — CROISSANCE UNIQUEMENT DANS UN ESPACE ADJACENT NUL — SIGNATURE INVALIDÉE",listOf("ANNULER","CONFIRMER L'ÉCRITURE DIRECTE")) { selected ->
                if(selected==1) runDirectEditorTask("REMPLACEMENT PKG") {
                    val result=PkgInPlaceEditor(this,source).replaceEntryByName(path,replacement,true)
                    "Entrée "+path+" modifiée directement dans le PKG d'origine (taille identique, réduite ou agrandie uniquement dans un espace adjacent vérifié nul). Signature et empreintes invalidées, non recalculées. "+result.length+" octets."
                }
            } else if(mode=="ffpkg") showStyledChoices("FFPKG : HASHES / MANIFESTES EXTERNES À VÉRIFIER",listOf("ANNULER","CONFIRMER L'ÉCRITURE DIRECTE")) { selected ->
                if(selected==1) runDirectEditorTask("REMPLACEMENT FFPKG") {
                    val result=FfpkgInPlaceEditor(this,source).replaceFileByPath(path,replacement)
                    "Fichier "+path+" modifié directement dans la source. Inode "+result.inodeNumber+" ; "+result.segmentCount+" segments. Les éventuels hashes ou manifestes externes ne sont pas recalculés."
                }
            }
            else if(mode=="exfat_add") showStyledChoices("AJOUT exFAT : ALLOCATION CONTIGUË NoFatChain — VOLUME MODIFIÉ SUR PLACE",listOf("ANNULER","CONFIRMER L'AJOUT")) { selected ->
                if(selected==1) runDirectEditorTask("AJOUT exFAT") {
                    val result=ExfatPathEditor(this,source,selectedExfatPartitionOffset,selectedExfatPartitionLength).addPath(path,replacement)
                    "Fichier "+path+" ajouté directement dans le volume exFAT. "+result.bytes+" octets ; "+result.clusters+" clusters alloués. Bitmap, checksum de répertoire et PercentInUse actualisés."
                }
            }
            else if(mode=="exfat") showStyledChoices("ÉCRITURE DIRECTE DANS LE VOLUME exFAT",listOf("ANNULER","CONFIRMER L'ÉCRITURE")) { selected ->
                if(selected==1) runDirectEditorTask("REMPLACEMENT exFAT") {
                    val result=ExfatPathEditor(this,source,selectedExfatPartitionOffset,selectedExfatPartitionLength).replacePath(path,replacement)
                    "Fichier "+path+" remplacé directement dans le volume exFAT. "+result.length+" octets ; "+result.segmentCount+" segments."
                }
            }
            else if(mode=="ffpfs") showStyledChoices("PFS : CRC / MANIFESTES NON MIS À JOUR",listOf("ANNULER","CONFIRMER L'ÉCRITURE EXPERTE")) { selected ->
                if(selected==1) runDirectEditorTask("REMPLACEMENT FFPFS") {
                    val result=PfsInPlaceEditor(this,source).replaceFileByPath(path,replacement)
                    "Fichier "+path+" remplacé directement dans l'image PFS. Inode "+result.inodeNumber+" ; "+result.length+" octets ; "+result.segmentCount+" segments. Indicateur read-only de l'image : "+result.filesystemReadOnly+" ; inode marqué read-only : "+result.fileReadOnly+". L'écriture experte reste autorisée ; les CRC et manifestes externes ne sont pas recalculés."
                }
            }
            return
        }
        if(requestCode==directDumpTreePick) {
            if(resultCode!=RESULT_OK) return
            val treeUri=data?.data ?: return
            try { contentResolver.takePersistableUriPermission(treeUri,Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } catch (_:Exception) {}
            showDumpEditor(treeUri); return
        }
        if(requestCode==directDumpFilePick) {
            val treeUri=directDumpUri; val path=directDumpPath; val mode=directDumpMode
            directDumpUri=null; directDumpPath=null; directDumpMode=null
            val replacement=data?.data
            if(resultCode!=RESULT_OK || treeUri==null || path==null || mode==null || replacement==null) return
            try { contentResolver.takePersistableUriPermission(replacement,Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_:Exception) {}
            showStyledChoices(if(mode=="add") "AJOUT DIRECT DANS LE DUMP" else "REMPLACEMENT DIRECT DANS LE DUMP",listOf("ANNULER","CONFIRMER L'ÉCRITURE")) { selected ->
                if(selected==1) runDirectEditorTask("ÉDITION DIRECTE DU DUMP") {
                    val editor=SafDumpInPlaceEditor(this,treeUri)
                    if(mode=="add") editor.addFile(path,replacement) else editor.replaceFile(path,replacement)
                    (if(mode=="add") "Ajout" else "Remplacement")+" direct terminé : "+path
                }
            }
            return
        }
        if(requestCode==inspectorBugScreenshotRequestCode) {
            if(resultCode==RESULT_OK) {
                val screenshot=data?.data
                if(screenshot!=null) {
                    try { contentResolver.takePersistableUriPermission(screenshot,Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_:Exception) {}
                    inspectorBugScreenshotUri=screenshot
                    inspectorBugScreenshotLabel?.text=inspectorScreenshotName(screenshot)
                }
            }
            return
        }
        if(requestCode==batchExportRequestCode) {
            val entries = pendingBatchEntries
            val source = pendingBatchSource
            val extension = pendingBatchExtension
            val generation = pendingBatchGeneration
            pendingBatchEntries = null
            pendingBatchSource = null
            pendingBatchExtension = null
            pendingBatchGeneration = null
            if (resultCode == RESULT_OK && entries != null && source != null && extension != null && generation != null) {
                val destinationTree = data?.data ?: return
                try { contentResolver.takePersistableUriPermission(destinationTree,Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } catch (_:Exception) {}
                exportBatchToTree(destinationTree,entries,source,extension,generation)
            }
            return
        }
        if(requestCode==reportRequestCode) {
            val report=pendingReport
            pendingReport=null
            if(resultCode==RESULT_OK && report!=null) {
                val destination=data?.data
                if(destination!=null) saveMetadataReport(destination,report)
            }
            return
        }
        if(requestCode==exportRequestCode) {
            val entry=pendingExport
            val source=pendingExportSource
            val extension=pendingExportExtension
            val generation=pendingExportGeneration
            pendingExport=null
            pendingExportSource=null
            pendingExportExtension=null
            pendingExportGeneration=null
            if(resultCode==RESULT_OK && entry!=null && source!=null && extension!=null && generation!=null) {
                val destination=data?.data
                if(destination!=null) exportSingleFile(destination,entry,source,extension,generation)
            }
            return
        }
        if(requestCode!=7412 || resultCode!=RESULT_OK) return
        val uri=data?.data ?: return
        try { contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_:Exception) {}
        val name=try { contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use { if(it.moveToFirst()) it.getString(0) ?: "package.pkg" else "package.pkg" } ?: "package.pkg" } catch (_:Exception) { "package.pkg" }
        val ext=name.substringAfterLast('.',"").lowercase(Locale.ROOT)
        if(ext !in setOf("pkg","fpkg","exfat","ffpkg","ffpfs")) {
            analysisPulseAnimator?.cancel(); analysisStatus.visibility=View.GONE; analysisProgress.visibility=View.GONE
            inspectionGeneration++
            selectedUri=null
            selectedForBatch.clear()
            inspection=null
            treeEntries=emptyList()
            childrenByParent=emptyMap()
            indexedTrophies=emptyList()
            indexedActivities=emptyList()
            indexedExecutables=emptyList()
            coverGlowAnimator?.cancel()
            coverFrame.visibility=View.GONE
            coverImage.setImageDrawable(null)
            tree.removeAllViews()
            metadata.text=styledInfo("FORMAT NON PRIS EN CHARGE\nFormats acceptés : PKG, FPKG, EXFAT, FFPKG et FFPFS.")
            Toast.makeText(this,localizedInspectorText("Format non pris en charge. Formats acceptés : PKG, EXFAT, FFPKG et FFPFS."),Toast.LENGTH_LONG).show()
            return
        }
        coverGlowAnimator?.cancel()
        coverFrame.visibility=View.GONE
        coverImage.setImageDrawable(null)
        val sourceExt=if(ext=="fpkg") "pkg" else ext
        selectedUri=uri
        selectedForBatch.clear()
        selectedExtension=sourceExt
        val generation=++inspectionGeneration
        inspection=null
        treeEntries=emptyList()
        childrenByParent=emptyMap()
        indexedTrophies=emptyList()
        indexedActivities=emptyList()
        indexedExecutables=emptyList()
        val displayFormat=ext.uppercase(Locale.ROOT)
        analysisStatus.text="◈  ANALYSE DU $displayFormat…"
        analysisStatus.visibility=View.VISIBLE
        analysisProgress.visibility=View.VISIBLE
        analysisStatus.alpha=1f
        analysisPulseAnimator?.cancel()
        analysisPulseAnimator=ValueAnimator.ofFloat(0.45f,1f).apply {
            duration=760L; repeatMode=ValueAnimator.REVERSE; repeatCount=ValueAnimator.INFINITE
            addUpdateListener { value -> if(analysisStatus.visibility==View.VISIBLE) analysisStatus.alpha=value.animatedValue as Float }
            start()
        }
        metadata.text=styledInfo("ANALYSE DU $displayFormat\nLecture des index internes, sans extraction.")
        tree.removeAllViews()
        worker.execute {
            val result=runCatching { DumpForgeInspector.inspectFile(this,uri,sourceExt) }.getOrNull()
            val otherFormatInfo=if(result==null && (sourceExt=="ffpkg" || sourceExt=="ffpfs" || sourceExt=="exfat")) {
                try { OtherFormatInspector(this,uri).inspect(sourceExt) } catch (_:Exception) { null }
            } else null
            val index=runCatching { result?.let { buildTreeIndex(it) } }.getOrNull()
            val classification=if(result!=null) runCatching { classifyPackage(uri,sourceExt) }.getOrDefault("") else ""
            runOnUiThread {
                if(isFinishing || isDestroyed || generation!=inspectionGeneration) return@runOnUiThread
                analysisPulseAnimator?.cancel(); analysisPulseAnimator=null
                analysisStatus.visibility=View.GONE
                analysisProgress.visibility=View.GONE
                if(result==null) {
                    inspection=null
                    treeEntries=emptyList()
                    childrenByParent=emptyMap()
                    tree.removeAllViews()
                    if(otherFormatInfo!=null) {
                        treeStatus.text="IMAGE RECONNUE • EN-TÊTE VALIDÉ • ARBORESCENCE NON INDEXÉE"
                        metadata.text=styledInfo("FORMAT : "+sourceExt.uppercase(Locale.ROOT)+"\nEN-TÊTE NATIF VALIDÉ\n"+otherFormatInfo.toString(2)+"\n\nL'éditeur direct reste disponible. Cette vue ne prétend pas afficher tous les fichiers internes.")
                    } else {
                        treeStatus.text="INSPECTION IMPOSSIBLE"
                        metadata.text=styledInfo(if(sourceExt=="exfat") "Volume exFAT invalide, illisible ou non pris en charge." else "Package chiffré, illisible ou non pris en charge.")
                    }
                    return@runOnUiThread
                }
                inspection=result
                indexedTrophies=result.files.filter { isTrophyFile(it.path) }
                indexedActivities=result.files.filter { isActivityFile(it.path) }
                indexedExecutables=result.files.filter { isExecutableFile(it.path) }
                treeEntries=index?.first.orEmpty()
                childrenByParent=index?.second.orEmpty()
                val indexedFiles=treeEntries.count { !it.directory }
                val indexedDirs=treeEntries.count { it.directory }
                val sourceFiles=result.files.size
                val duplicateCount=(sourceFiles-indexedFiles).coerceAtLeast(0)
                treeStatus.text=localizedInspectorText("INDEX DUMP FORGE")+"  •  $sourceFiles "+menuText("entrées source","source entries","entradas de origen","entradas de origem","Quelleinträge")+"  •  $indexedFiles "+menuText("fichiers uniques","unique files","archivos únicos","ficheiros únicos","eindeutige Dateien")+"  •  $indexedDirs "+menuText("dossiers","folders","carpetas","pastas","Ordner")+
                    if(duplicateCount>0) "  •  $duplicateCount chemin(s) fusionné(s)" else ""
                expanded.clear()
                metadata.text=styledInfo(buildString {
                    append("FICHIER : ").append(name)
                    append("\nTYPE : ").append(result.kind)
                    append("\nPLATEFORME : ").append(result.platform)
                    append("\nJEU : ").append(result.title.ifBlank { "—" })
                    append("\nTITLE ID : ").append(result.titleId.ifBlank { "—" })
                    append("\nCONTENT ID : ").append(result.contentId.ifBlank { "—" })
                    append("\nRÉGION : ").append(result.region)
                    append("\nVERSION : ").append(result.version.ifBlank { "—" })
                    append("\nFIRMWARE : ").append(result.firmware.ifBlank { "—" })
                    append("\nSDK : ").append(result.sdk.ifBlank { "—" })
                    append("\nTYPE PS4 : ").append(result.ps4Kind.ifBlank { "—" })
                    append("\nFICHIERS : ").append(result.files.size)
                    append("\nTAILLE DES DONNÉES : ").append(humanSize(result.totalBytes))
                    if(result.sourceBytes>0) append("\nTAILLE DU CONTENEUR : ").append(humanSize(result.sourceBytes))
                    if(result.entitlementKey.isNotBlank()) append("\nENTITLEMENT KEY : ").append(result.entitlementKey)
                    if(result.applicationCategoryType.isNotBlank()) append("\nCATÉGORIE : ").append(if(result.applicationCategoryType=="0") "Application (APP)" else result.applicationCategoryType)
                    if(result.masterVersion.isNotBlank()) append("\nMASTER VERSION : ").append(result.masterVersion)
                    if(result.conceptId.isNotBlank()) append("\nCONCEPT ID : ").append(result.conceptId)
                    if(result.applicationDrmType.isNotBlank()) append("\nDRM : ").append(result.applicationDrmType)
                    if(classification.isNotBlank()) append("\nPACKAGE : ").append(classification)
                    result.details.forEach { append("\n• ").append(it) }
                    result.findings.forEach { append("\n⚠ ").append(it) }
                })
                showArtwork()
                renderTree()
            }
        }
    }

    private fun showPackageInternals() {
        val uri = selectedUri ?: run {
            Toast.makeText(this, localizedInspectorText("Sélectionne d'abord un package."), Toast.LENGTH_SHORT).show()
            return
        }
        val ext = selectedExtension
        val generation = inspectionGeneration
        val inspectedSourceLength = inspection?.sourceBytes ?: 0L
        worker.execute {
            val report = try {
                val header = DumpForgeInspector.readSourceRange(this, uri, ext, 0L, 0x100)
                if (header == null || header.size < 8) {
                "Impossible de lire l'en-tête du conteneur."
            } else {
                val magic = header.copyOfRange(0, 4).toString(Charsets.US_ASCII)
                buildString {
                    append("EN-TÊTE DU CONTENEUR\n")
                    append("Signature : ").append(magic).append('\n')
                    append("Taille lue : ").append(header.size).append(" octets\n\n")
                    val bootSectorProbe = DumpForgeInspector.readSourceRange(this@PkgInspectorHost, uri, ext, 0L, 512)
                    fun isExfatBoot(bytes: ByteArray?) = bytes != null && bytes.size >= 512 &&
                        bytes.copyOfRange(3, 11).toString(Charsets.US_ASCII) == "EXFAT   " &&
                        (ByteBuffer.wrap(bytes, 510, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF) == 0xAA55
                    var exfatBootOffset = if (isExfatBoot(bootSectorProbe)) 0L else -1L
                    var exfatPartitionStart = 0L
                    var exfatPartitionScheme = ""
                    if (exfatBootOffset < 0L && bootSectorProbe != null && bootSectorProbe.size >= 512 &&
                        (ByteBuffer.wrap(bootSectorProbe, 510, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF) == 0xAA55) {
                        for (partitionIndex in 0 until 4) {
                            val entry = 446 + partitionIndex * 16
                            val partitionType = bootSectorProbe[entry + 4].toInt() and 255
                            val startLba = ByteBuffer.wrap(bootSectorProbe, entry + 8, 4)
                                .order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                            if (partitionType == 0x07 && startLba > 0L && startLba <= Long.MAX_VALUE / 512L) {
                                val candidateOffset = startLba * 512L
                                if (isExfatBoot(DumpForgeInspector.readSourceRange(this@PkgInspectorHost, uri, ext, candidateOffset, 512))) {
                                    exfatBootOffset = candidateOffset
                                    exfatPartitionStart = startLba
                                    exfatPartitionScheme = "MBR"
                                    break
                                }
                            }
                        }
                    }
                    // Le moteur exFAT accepte aussi les images GPT de type Microsoft Basic Data.
                    if (exfatBootOffset < 0L) {
                        val gpt = DumpForgeInspector.readSourceRange(this@PkgInspectorHost, uri, ext, 512L, 512)
                        if (gpt != null && gpt.size >= 512 && gpt.copyOfRange(0, 8).toString(Charsets.US_ASCII) == "EFI PART") {
                            val entriesLba = ByteBuffer.wrap(gpt, 72, 8).order(ByteOrder.LITTLE_ENDIAN).long
                            val entryCount = ByteBuffer.wrap(gpt, 80, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                            val entrySize = ByteBuffer.wrap(gpt, 84, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                            val basicDataGuid = byteArrayOf(0x28,0x73,0x2A,0xC1.toByte(),0x1F,0xF8.toByte(),0xD2.toByte(),0x11,0xBA.toByte(),0x4B,0x00,0xA0.toByte(),0xC9.toByte(),0x3E,0xC9.toByte(),0x3C)
                            if (entriesLba in 0L..(Long.MAX_VALUE / 512L) && entrySize in 128L..4096L && entryCount > 0L) {
                                val entriesStart = entriesLba * 512L
                                val boundedCount = minOf(entryCount,128L)
                                for (partitionIndex in 0 until boundedCount.toInt()) {
                                    val entryOffset = entriesStart + partitionIndex.toLong() * entrySize
                                    if (entryOffset < entriesStart || entryOffset > Long.MAX_VALUE - entrySize) break
                                    val entry = DumpForgeInspector.readSourceRange(this@PkgInspectorHost, uri, ext, entryOffset, entrySize.toInt()) ?: break
                                    if (entry.size < 48 || !entry.copyOfRange(0,16).contentEquals(basicDataGuid)) continue
                                    val startLba = ByteBuffer.wrap(entry,32,8).order(ByteOrder.LITTLE_ENDIAN).long
                                    if (startLba <= 0L || startLba > Long.MAX_VALUE / 512L) continue
                                    val candidateOffset = startLba * 512L
                                    if (isExfatBoot(DumpForgeInspector.readSourceRange(this@PkgInspectorHost, uri, ext, candidateOffset, 512))) {
                                        exfatBootOffset = candidateOffset
                                        exfatPartitionStart = startLba
                                        exfatPartitionScheme = "GPT"
                                        break
                                    }
                                }
                            }
                        }
                    }
                    val exfatSignature = exfatBootOffset >= 0L
                    val pfsSignature = header.size >= 16 &&
                        ByteBuffer.wrap(header, 8, 8).order(ByteOrder.LITTLE_ENDIAN).long == 20130315L
                    val ufsMagicBytes = DumpForgeInspector.readSourceRange(this@PkgInspectorHost, uri, ext, 0x10_55CL, 4)
                    val ufs2Signature = ufsMagicBytes?.size == 4 &&
                        (ByteBuffer.wrap(ufsMagicBytes).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL) == 0x19540119L
                    val sourceLengthForProbe = inspectedSourceLength
                    val pfsScanLimit = minOf(if (sourceLengthForProbe > 0L) sourceLengthForProbe else 4L * 1024 * 1024, 64L * 1024 * 1024)
                    var pfsSuperblockOffset = if (pfsSignature) 0L else -1L
                    if (!exfatSignature && !ufs2Signature && magic != "\u007fFIH" && magic != "\u007fCNT" && pfsSuperblockOffset < 0L && pfsScanLimit >= 0x10000L) {
                        var scanOffset = 0L
                        while (scanOffset < pfsScanLimit && pfsSuperblockOffset < 0L) {
                            val chunkLength = minOf(4L * 1024 * 1024, pfsScanLimit - scanOffset).toInt()
                            val chunk = DumpForgeInspector.readSourceRange(this@PkgInspectorHost, uri, ext, scanOffset, chunkLength)
                            if (chunk == null || chunk.isEmpty()) break
                            var candidate = ((scanOffset + 0xFFFFL) / 0x10000L) * 0x10000L
                            while (candidate + 16L <= scanOffset + chunk.size && candidate + 16L <= pfsScanLimit) {
                                val local = (candidate - scanOffset).toInt()
                                if (local >= 0 && local + 16 <= chunk.size &&
                                    ByteBuffer.wrap(chunk, local + 8, 8).order(ByteOrder.LITTLE_ENDIAN).long == 20130315L) {
                                    pfsSuperblockOffset = candidate
                                    break
                                }
                                candidate += 0x10000L
                            }
                            scanOffset += chunk.size
                            if (chunk.size < chunkLength) break
                        }
                    }
                    if (exfatSignature) {
                        val boot = DumpForgeInspector.readSourceRange(this@PkgInspectorHost, uri, ext, exfatBootOffset, 512)
                        append("FORMAT EXFAT\n")
                        append("Secteur de démarrage absolu : 0x").append(exfatBootOffset.toString(16).uppercase()).append('\n')
                        if (exfatPartitionStart > 0L) append("Partition ").append(exfatPartitionScheme).append(" : LBA ").append(exfatPartitionStart).append('\n')
                        if (boot == null || boot.size < 512) {
                            append("Secteur de démarrage incomplet : lecture refusée.")
                        } else {
                            fun exU16(p: Int) = ByteBuffer.wrap(boot, p, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
                            fun exU32(p: Int) = ByteBuffer.wrap(boot, p, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                            fun exU64(p: Int) = ByteBuffer.wrap(boot, p, 8).order(ByteOrder.LITTLE_ENDIAN).long.toULong()
                            val sectorShift = boot[108].toInt() and 255
                            val clusterShift = boot[109].toInt() and 255
                            val sectorSize = if (sectorShift in 9..12) 1L shl sectorShift else 0L
                            val clusterSize = if (sectorSize > 0L && clusterShift <= 25 && sectorShift + clusterShift <= 25) sectorSize shl clusterShift else 0L
                            val volumeLength = exU64(72)
                            val volumeLengthLong = if (volumeLength <= Long.MAX_VALUE.toULong()) volumeLength.toLong() else -1L
                            val fatOffset = exU32(80)
                            val fatLength = exU32(84)
                            val heapOffset = exU32(88)
                            val clusterCount = exU32(92)
                            val rootCluster = exU32(96)
                            append("OEM ID : ").append(boot.copyOfRange(3, 11).toString(Charsets.US_ASCII)).append('\n')
                            append("Partition offset : ").append(exU64(64)).append(" secteurs\n")
                            append("Volume length : ").append(volumeLength).append(" secteurs\n")
                            append("FAT offset / longueur : ").append(fatOffset).append(" / ").append(fatLength).append(" secteurs\n")
                            append("Cluster heap offset : ").append(heapOffset).append(" secteurs\n")
                            append("Nombre de clusters : ").append(clusterCount).append('\n')
                            append("Cluster racine : ").append(rootCluster).append('\n')
                            append("Secteur : ").append(if (sectorSize > 0L) "$sectorSize octets" else "shift invalide").append('\n')
                            append("Cluster : ").append(if (clusterSize > 0L) "$clusterSize octets" else "shift invalide").append('\n')
                            append("Révision : 0x").append(exU16(104).toString(16).uppercase()).append('\n')
                            append("Flags volume : 0x").append(exU16(106).toString(16).uppercase()).append('\n')
                            append("FATs : ").append(boot[110].toInt() and 255).append('\n')
                            val bootSignatureValid = exU16(510) == 0xAA55
                            val fatEnd = fatOffset + fatLength
                            val fatCapacityBytes = fatLength * sectorSize
                            val requiredFatBytes = (clusterCount + 2L) * 4L
                            val volumeBytes = if (sectorSize > 0L && volumeLength <= Long.MAX_VALUE.toULong() / sectorSize.toULong())
                                (volumeLength * sectorSize.toULong()).toLong() else -1L
                            append("Signature boot 0xAA55 : ").append(if (bootSignatureValid) "valide" else "absente").append('\n')
                            append("Contrôle géométrie : ").append(when {
                                sectorSize == 0L || clusterSize == 0L -> "shifts invalides"
                                !bootSignatureValid -> "signature de démarrage invalide"
                                clusterCount < 2L || rootCluster < 2L || rootCluster >= clusterCount + 2L -> "compteurs/cluster racine invalides"
                                fatEnd < fatOffset || (volumeLengthLong < 0L || fatEnd > volumeLengthLong) -> "FAT hors volume"
                                fatCapacityBytes < requiredFatBytes -> "FAT trop petite pour les clusters déclarés"
                                (volumeLengthLong < 0L || heapOffset >= volumeLengthLong) -> "cluster heap hors volume"
                                volumeBytes < 0L -> "taille de volume hors limites numériques"
                                sourceLengthForProbe > 0L && volumeBytes > sourceLengthForProbe -> "volume déclaré plus grand que le fichier source"
                                else -> "champs de base cohérents"
                            })
                            append("\nNote : si le volume commence dans une partition, son secteur de démarrage peut être décalé ; l'indexeur natif reste la référence pour l'arborescence.")
                        }
                    } else if (pfsSuperblockOffset >= 0L) {
                        val pfs = DumpForgeInspector.readSourceRange(this@PkgInspectorHost, uri, ext, pfsSuperblockOffset, 0x5A0)
                        append("FORMAT PFS PS5\n")
                        append("Superblock trouvé au bloc : ").append(pfsSuperblockOffset / 0x10000L).append('\n')
                        append("Offset absolu : 0x").append(pfsSuperblockOffset.toString(16).uppercase()).append('\n')
                        if (pfs == null || pfs.size < 0x5A0) append("Superblock incomplet.")
                        else {
                            fun pfsU64(p: Int) = ByteBuffer.wrap(pfs, p, 8).order(ByteOrder.LITTLE_ENDIAN).long.toULong()
                            append("Version : ").append(pfsU64(0)).append('\n')
                            append("Magic : ").append(pfsU64(8)).append(" (20130315)\n")
                            val seed = pfs.copyOfRange(0x370, 0x380)
                            val seedText = seed.toString(Charsets.US_ASCII)
                            append("Seed PFS : ").append(seed.joinToString("") { "%02X".format(it) }).append('\n')
                            append("Mode : ").append(if (seedText == "PPRPLAIN-NOAUTH!") "Plain / sans authentification" else "Seed présente (décryptage XTS potentiellement requis)").append('\n')
                            append("ICV SHA3-256 présent : ").append(if (pfs.copyOfRange(0x380, 0x3A0).any { it.toInt() != 0 }) "Oui" else "Non / nul").append('\n')
                            append("Scan : ").append(pfsScanLimit).append(" octets maximum")
                        }
                    } else if (ufs2Signature) {
                        val sb = DumpForgeInspector.readSourceRange(this@PkgInspectorHost, uri, ext, 0x10000L, 0x560)
                        append("FORMAT FFPKG / UFS2\n")
                        if (sb == null || sb.size < 0x560) append("Superblock UFS2 incomplet à 0x10000.")
                        else {
                            fun ufsU32(p: Int) = ByteBuffer.wrap(sb, p, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                            fun ufsU64(p: Int) = ByteBuffer.wrap(sb, p, 8).order(ByteOrder.LITTLE_ENDIAN).long.toULong()
                            append("Magic UFS2 : 0x").append(ufsU32(1372).toString(16).uppercase()).append('\n')
                            append("Nom du volume : ").append(sb.copyOfRange(0x2A8, 0x2C8).toString(Charsets.US_ASCII).trimEnd('\u0000')).append('\n')
                            append("Point de montage : ").append(sb.copyOfRange(0xD4, 0xD4 + 468).toString(Charsets.US_ASCII).trimEnd('\u0000')).append('\n')
                            append("Taille filesystem : ").append(ufsU64(1080)).append(" fragments\n")
                            append("Fragments de données : ").append(ufsU64(0x440)).append('\n')
                            append("Taille inode : 256 octets (UFS2)\n")
                            append("Taille fournisseur : ").append(ufsU64(0x368)).append(" octets\n")
                            append("Flags filesystem : 0x").append(ufsU32(0x520).toString(16).uppercase()).append('\n')
                            append("Inode table start : ").append(ufsU32(16)).append('\n')
                            append("Nombre de groupes : ").append(ufsU32(44)).append('\n')
                            append("Taille bloc : ").append(ufsU32(48)).append(" octets\n")
                            append("Taille fragment : ").append(ufsU32(52)).append(" octets\n")
                            append("Inodes par groupe : ").append(ufsU32(184)).append('\n')
                            append("Fragments par groupe : ").append(ufsU32(188)).append('\n')
                            append("Contrôle UFS2 : ").append(if (ufsU32(1372) == 0x19540119L && ufsU32(48) in 512L..1048576L && ufsU32(52) in 512L..1048576L) "magic et tailles plausibles" else "superblock suspect ou incomplet")
                        }
                    } else if (magic == "\u007fFIH" && header.size >= 0x60) {
                        fun u64(offset: Int): ULong = ByteBuffer.wrap(header, offset, 8)
                            .order(ByteOrder.LITTLE_ENDIAN).long.toULong()
                        val signed = header[0x05].toInt() and 255
                        val cntOffset = u64(0x58)
                        append("FORMAT PS5 FIH\n")
                        append("Signed byte : 0x").append("%02X".format(signed)).append('\n')
                        append("Type : ").append(when (signed) {
                            0x00 -> "Finalized Debug"
                            0x80 -> "Finalized Retail"
                            else -> "Inconnu"
                        }).append('\n')
                        val fihVersion = ByteBuffer.wrap(header, 0x06, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
                        append("Format version : ").append(fihVersion).append('\n')
                        append("Contrôle version FIH : ").append(if (fihVersion == 3) "Version PS5 attendue" else "Version inhabituelle (référence : 3)").append('\n')
                        val pfsOffset = u64(0x10)
                        val pfsSize = u64(0x18)
                        val superblockOffset = u64(0x20)
                        val sourceLength = inspectedSourceLength
                        val pfsEnd = if (pfsOffset <= Long.MAX_VALUE.toULong() && pfsSize <= Long.MAX_VALUE.toULong() &&
                            pfsOffset + pfsSize >= pfsOffset && pfsOffset + pfsSize <= Long.MAX_VALUE.toULong()) pfsOffset + pfsSize else ULong.MAX_VALUE
                        append("PFS image offset : 0x").append(pfsOffset.toString(16).uppercase()).append('\n')
                        append("PFS image size : 0x").append(pfsSize.toString(16).uppercase()).append('\n')
                        append("Contrôle position PFS : ").append(if (pfsOffset == 0x10000uL) "Position PS5 attendue (0x10000)" else "Position inhabituelle (référence : 0x10000)").append('\n')
                        append("PFS superblock offset : 0x").append(superblockOffset.toString(16).uppercase()).append('\n')
                        append("Embedded CNT offset : 0x").append(cntOffset.toString(16).uppercase()).append('\n')
                        append("Contrôle image PFS : ").append(when {
                            sourceLength <= 0L -> "Taille source indisponible"
                            pfsSize == 0uL -> "Aucune image PFS déclarée"
                            pfsEnd == ULong.MAX_VALUE -> "Offset/taille invalides"
                            pfsEnd <= sourceLength.toULong() -> "Dans les limites du fichier"
                            else -> "Image PFS hors limites du fichier"
                        }).append('\n')
                        append("Contrôle superblock : ").append(when {
                            sourceLength <= 0L -> "Non disponible"
                            superblockOffset > Long.MAX_VALUE.toULong() -> "Offset invalide"
                            superblockOffset < sourceLength.toULong() -> "Offset dans le fichier"
                            else -> "Offset hors fichier"
                        }).append('\n')
                        val cntCanRead = cntOffset > 0uL && cntOffset <= Long.MAX_VALUE.toULong() &&
                            cntOffset + 0x5A0uL >= cntOffset && sourceLength > 0L &&
                            cntOffset + 0x5A0uL <= sourceLength.toULong()
                        if (!cntCanRead) {
                            append("\nCNT embarqué : absent ou hors limites.")
                            if (signed == 0x80 && pfsSize > 0uL) {
                                append("\nDisposition PS5 Retail sans CNT lisible : les métadonnées détaillées et l'accès PFS peuvent nécessiter la clé retail correspondante.")
                            }
                        }
                        if (cntCanRead) {
                            append("\nEN-TÊTE CNT EMBARQUÉ (0x5A0 octets)")
                            val cnt = DumpForgeInspector.readSourceRange(this@PkgInspectorHost, uri, ext, cntOffset.toLong(), 0x5A0)
                            if (cnt == null || cnt.size < 0x5A0) {
                                append("\nLecture CNT impossible, incomplète ou hors limites.")
                            } else {
                                val cntMagic = cnt.copyOfRange(0, 4).toString(Charsets.US_ASCII)
                                append("\nSignature CNT : ").append(cntMagic)
                                if (cntMagic != "\u007fCNT") {
                                    append("\n⚠ Signature inattendue : aucune interprétation CNT appliquée.")
                                } else {
                                    fun beU16(p: Int) = ByteBuffer.wrap(cnt, p, 2).order(ByteOrder.BIG_ENDIAN).short.toInt() and 0xFFFF
                                    fun beU32(p: Int) = ByteBuffer.wrap(cnt, p, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
                                    fun beU64(p: Int) = ByteBuffer.wrap(cnt, p, 8).order(ByteOrder.BIG_ENDIAN).long.toULong()
                                    val count = beU32(0x10)
                                    val tableOffset = beU32(0x18)
                                    append("\n\nCHAMPS CNT DÉCODÉS (big-endian)")
                                    append("\nVersion : ").append(beU16(0x04))
                                    append("\nFlags : 0x").append(beU16(0x06).toString(16).uppercase())
                                    append("\nConstante 0x0C : 0x").append(beU32(0x0C).toString(16).uppercase())
                                    append("\nNombre d'entrées : ").append(count)
                                    append("\nEntrées SC : ").append(beU16(0x14))
                                    append("\nDeuxième compteur : ").append(beU16(0x16))
                                    append("\nOffset table : 0x").append(tableOffset.toString(16).uppercase())
                                    append("\nTaille données principales : 0x").append(beU32(0x1C).toString(16).uppercase())
                                    append("\nBody offset : 0x").append(beU64(0x20).toString(16).uppercase())
                                    append("\nBody size : 0x").append(beU64(0x28).toString(16).uppercase())
                                    append("\nChamp 0x30 (non documenté) : 0x").append(beU64(0x30).toString(16).uppercase())
                                    append("\nPromote size : 0x").append(beU32(0x7C).toString(16).uppercase())
                                    append("\nVersion date : 0x").append(beU32(0x80).toString(16).uppercase())
                                    append("\nVersion hash : 0x").append(beU32(0x84).toString(16).uppercase())
                                    append("\nIRO tag : 0x").append(beU32(0x98).toString(16).uppercase())
                                    append("\nEKC version : 0x").append(beU32(0x9C).toString(16).uppercase())
                                    append("\nContent ID : ").append(cnt.copyOfRange(0x40, 0x64).toString(Charsets.US_ASCII).trimEnd('\u0000').ifBlank { "—" })
                                    append("\nDRM type : 0x").append(beU32(0x70).toString(16).uppercase())
                                    val ps5ContentType = beU32(0x74)
                                    append("\nContent type : 0x").append(ps5ContentType.toString(16).uppercase())
                                    append(" • ").append(when (ps5ContentType) {
                                        0x20L -> "Jeu/application PS5 (confirmé)"
                                        0x21L -> "Contenu additionnel / DLC (classification provisoire)"
                                        else -> "Type non vérifié"
                                    })
                                    append("\nContent flags : 0x").append(beU32(0x78).toString(16).uppercase())
                                    val tableLength = count * 0x20L
                                    val cntBase = cntOffset.toLong()
                                    val tableAbsolute = if (tableOffset <= Long.MAX_VALUE - cntBase) cntBase + tableOffset else -1L
                                    val tableEnd = if (tableAbsolute >= 0L && tableLength <= Long.MAX_VALUE - tableAbsolute) tableAbsolute + tableLength else -1L
                                    if (count >= 1L && count <= 0x10000L && tableOffset >= 0x5A0L &&
                                        tableLength <= 4L * 1024 * 1024 && tableAbsolute >= 0L && tableEnd >= tableAbsolute &&
                                        sourceLength > 0L && tableEnd <= sourceLength) {
                                        val table = DumpForgeInspector.readSourceRange(this@PkgInspectorHost, uri, ext,
                                            tableAbsolute, tableLength.toInt())
                                        if (table != null && table.size.toLong() == tableLength) {
                                            data class CntEntryRow(val id: Long, val nameOffset: Long, val flags1: Long, val flags2: Long, val dataOffset: Long, val dataSize: Long)
                                            val rows = ArrayList<CntEntryRow>(count.toInt())
                                            for (index in 0 until count.toInt()) {
                                                val p = index * 0x20
                                                fun field(q: Int) = ByteBuffer.wrap(table, p + q, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
                                                rows.add(CntEntryRow(field(0), field(4), field(8), field(12), field(16), field(20)))
                                            }
                                            val namesEntry = rows.firstOrNull { it.id == 0x200L }
                                            val namesAbsolute = namesEntry?.let {
                                                if (it.dataOffset <= Long.MAX_VALUE - cntBase) cntBase + it.dataOffset else -1L
                                            } ?: -1L
                                            val namesEnd = if (namesAbsolute >= 0L && namesEntry != null &&
                                                namesEntry.dataSize <= Long.MAX_VALUE - namesAbsolute) namesAbsolute + namesEntry.dataSize else -1L
                                            val names = if (namesEntry != null && namesEntry.dataSize >= 1L &&
                                                namesEntry.dataSize <= 4L * 1024 * 1024 && namesAbsolute >= 0L &&
                                                namesEnd >= namesAbsolute && namesEnd <= sourceLength) {
                                                DumpForgeInspector.readSourceRange(this@PkgInspectorHost, uri, ext,
                                                    namesAbsolute, namesEntry.dataSize.toInt())
                                            } else null
                                            val knownPs5Names = mapOf(
                                                0x1L to "digests", 0x10L to "entry-keys", 0x20L to "image-key",
                                                0x80L to "general-digests", 0x100L to "metas", 0x200L to "entry-names",
                                                0x40AL to "imagedigs.dat", 0x1001L to "playgo-chunk.dat",
                                                0x1200L to "icon0.png", 0x1220L to "pic0.png", 0x1240L to "snd0.at9",
                                                0x1280L to "icon0.dds", 0x12A0L to "pic0.dds", 0x12C0L to "pic1.dds",
                                                0x2060L to "pic2.dds",
                                                0x2000L to "param.json", 0x2010L to "playgo-hash-table.dat",
                                                0x2011L to "playgo-ficm.dat"
                                            )
                                            val packageSourceLength = inspectedSourceLength
                                            append("\n\nTABLE DES ENTRÉES CNT (").append(rows.size).append(")")
                                            rows.forEach { row ->
                                                val name = names?.let { bytes ->
                                                    if (row.nameOffset < bytes.size.toLong() && row.nameOffset <= Int.MAX_VALUE.toLong()) {
                                                        val begin = row.nameOffset.toInt()
                                                        val scanEnd = minOf(bytes.size, begin + 2048)
                                                        val finish = (begin until scanEnd).firstOrNull { bytes[it].toInt() == 0 } ?: scanEnd
                                                        if (finish > begin) bytes.copyOfRange(begin, finish).toString(Charsets.UTF_8) else ""
                                                    } else ""
                                                }.orEmpty().ifBlank { knownPs5Names[row.id] ?: "entry_0x%08X.bin".format(row.id) }
                                                append("\n\n").append(name)
                                                append("\n  ID : 0x").append(row.id.toString(16).uppercase())
                                                append("\n  Name offset : 0x").append(row.nameOffset.toString(16).uppercase())
                                                append("\n  Flags1 : 0x").append(row.flags1.toString(16).uppercase())
                                                append("\n  Flags2 : 0x").append(row.flags2.toString(16).uppercase())
                                                append("\n  Data offset : 0x").append(row.dataOffset.toString(16).uppercase())
                                                val encrypted = (row.flags1 and 0x80000000L) != 0L
                                                val storedSize = if (encrypted) (row.dataSize + 15L) and -16L else row.dataSize
                                                val absoluteData = if (row.dataOffset <= Long.MAX_VALUE - cntBase) cntBase + row.dataOffset else Long.MAX_VALUE
                                                val dataEnd = if (absoluteData <= Long.MAX_VALUE - storedSize) absoluteData + storedSize else Long.MAX_VALUE
                                                append("\n  Data size logique : ").append(row.dataSize).append(" octets")
                                                append("\n  Data size stockée : ").append(storedSize).append(" octets")
                                                val cntAvailable = if (packageSourceLength >= cntBase) packageSourceLength - cntBase else 0L
                                                val logicalEnd = row.dataOffset + row.dataSize
                                                append("\n  Contrôle des limites : ").append(when {
                                                    packageSourceLength <= 0L -> "Non disponible"
                                                    absoluteData < cntBase || dataEnd < absoluteData || dataEnd > packageSourceLength ||
                                                        logicalEnd < row.dataOffset || logicalEnd > cntAvailable -> "Hors limites CNT"
                                                    else -> "OK"
                                                })
                                                append("\n  Chiffrée : ").append(if (encrypted) "Oui" else "Non")
                                            }
                                            val cntAvailable = if (packageSourceLength >= cntBase) packageSourceLength - cntBase else 0L
                                            val cntLogicalEnd = rows.fold(0x5A0L) { maximum, row ->
                                                val end = row.dataOffset + row.dataSize
                                                if (end >= row.dataOffset && end <= cntAvailable) maxOf(maximum, end) else maximum
                                            }
                                            val cntAlignedSize = if (cntLogicalEnd <= Long.MAX_VALUE - 0xFFFFL)
                                                (cntLogicalEnd + 0xFFFFL) and -0x10000L else -1L
                                            val cntSegmentEnd = if (cntAlignedSize >= 0L && cntBase <= Long.MAX_VALUE - cntAlignedSize)
                                                cntBase + cntAlignedSize else -1L
                                            append("\n\nSEGMENTS DU PACKAGE PS5")
                                            append("\nCNT logique : offset 0x").append(cntBase.toString(16).uppercase())
                                                .append(" • taille 0x").append(cntLogicalEnd.toString(16).uppercase())
                                            if (cntAlignedSize >= 0L) {
                                                append("\nCNT aligné (0x10000) : taille 0x").append(cntAlignedSize.toString(16).uppercase())
                                                append("\nFin CNT : 0x").append(cntSegmentEnd.toString(16).uppercase())
                                                append("\nSegment SI : ").append(if (cntSegmentEnd in 0..packageSourceLength) {
                                                    "offset 0x" + cntSegmentEnd.toString(16).uppercase() +
                                                        " • taille " + (packageSourceLength - cntSegmentEnd) + " octets"
                                                } else "limites non valides")
                                                val fihPfsEnd = if (pfsOffset <= Long.MAX_VALUE.toULong() &&
                                                    pfsSize <= Long.MAX_VALUE.toULong() && pfsOffset + pfsSize >= pfsOffset &&
                                                    pfsOffset + pfsSize <= Long.MAX_VALUE.toULong()) (pfsOffset + pfsSize).toLong() else -1L
                                                append("\nContrôle FIH : ").append(if (packageSourceLength >= 0x10000L) "région 0x10000 présente" else "région FIH incomplète")
                                                append("\nContrôle PFS → CNT : ").append(if (fihPfsEnd >= 0L && fihPfsEnd == cntBase) "continuité correcte" else "écart ou offsets invalides")
                                                append("\nContrôle CNT → SI : ").append(if (cntSegmentEnd >= cntBase && cntSegmentEnd <= packageSourceLength) "segment SI dans le fichier" else "limites invalides")
                                                if (cntSegmentEnd >= 0L && cntSegmentEnd <= packageSourceLength - 4L) {
                                                    val siMagic = DumpForgeInspector.readSourceRange(this@PkgInspectorHost, uri, ext, cntSegmentEnd, 4)
                                                    append("\nSignature SI : ").append(siMagic?.toString(Charsets.US_ASCII) ?: "lecture impossible")
                                                    append(if (siMagic?.contentEquals(byteArrayOf(0x50, 0x4B, 0x03, 0x04)) == true) " • ZIP local header reconnu" else " • signature ZIP non reconnue")
                                                } else {
                                                    append("\nSignature SI : segment absent ou trop court")
                                                }
                                            } else {
                                                append("\nTaille CNT alignée : dépassement numérique, calcul refusé.")
                                            }
                                        } else append("\n\nTable d'entrées CNT incomplète ou illisible.")
                                    } else append("\n\nTable d'entrées hors limites ou trop volumineuse : lecture refusée.")
                                }
                                append("\n\nEn-tête CNT brut :")
                                var pos = 0
                                while (pos < cnt.size) {
                                    val limit = minOf(pos + 16, cnt.size)
                                    append("\n%04X".format(pos)).append("  ")
                                    for (j in pos until limit) append("%02X ".format(cnt[j].toInt() and 255))
                                    pos = limit
                                }
                            }
                        } else append("\n\nOffset CNT invalide : lecture refusée.")
                    } else if (magic == "\u007fCNT") {
                        val ps4Header = DumpForgeInspector.readSourceRange(this@PkgInspectorHost, uri, ext, 0L, 0x5A0)
                        if (ps4Header == null || ps4Header.size < 0x5A0) {
                            append("FORMAT PS4 CNT\nLecture de l'en-tête étendu impossible ou incomplète.")
                        } else {
                            fun u16(p: Int) = ByteBuffer.wrap(ps4Header, p, 2).order(ByteOrder.BIG_ENDIAN).short.toInt() and 0xFFFF
                            fun u32(p: Int) = ByteBuffer.wrap(ps4Header, p, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
                            fun u64(p: Int) = ByteBuffer.wrap(ps4Header, p, 8).order(ByteOrder.BIG_ENDIAN).long.toULong()
                            fun hex(p: Int, n: Int) = ps4Header.copyOfRange(p, p + n).joinToString("") { "%02X".format(it.toInt() and 255) }
                            val count = u32(0x10)
                            val tableOffset = u32(0x18)
                            val fileCount = u32(0x0C)
                            append("FORMAT PS4 PKG / CNT\n")
                            append("Magic : ").append(ps4Header.copyOfRange(0, 4).toString(Charsets.US_ASCII)).append('\n')
                            append("Type / Flags : 0x").append(u32(0x04).toString(16).uppercase()).append('\n')
                            append("Finalisé : ").append(if ((u32(0x04) and 0x80000000L) != 0L) "Oui" else "Non").append('\n')
                            append("Champ 0x08 : 0x").append(u32(0x08).toString(16).uppercase()).append('\n')
                            append("Nombre de fichiers : ").append(fileCount).append('\n')
                            append("Nombre d'entrées : ").append(count).append('\n')
                            append("Entrées SC : ").append(u16(0x14)).append('\n')
                            append("Second compteur : ").append(u16(0x16)).append('\n')
                            append("Offset table : 0x").append(tableOffset.toString(16).uppercase()).append('\n')
                            append("Taille données entrées : 0x").append(u32(0x1C).toString(16).uppercase()).append('\n')
                            append("Body offset : 0x").append(u64(0x20).toString(16).uppercase()).append('\n')
                            append("Body size : 0x").append(u64(0x28).toString(16).uppercase()).append('\n')
                            append("Content offset : 0x").append(u64(0x30).toString(16).uppercase()).append('\n')
                            append("Content size : 0x").append(u64(0x38).toString(16).uppercase()).append('\n')
                            val contentId = ps4Header.copyOfRange(0x40, 0x40 + 36).toString(Charsets.US_ASCII).trimEnd('\u0000')
                            append("Content ID : ").append(contentId.ifBlank { "—" }).append('\n')
                            append("DRM type : 0x").append(u32(0x70).toString(16).uppercase())
                                .append(if (u32(0x70) == 15L) " (PS4)" else " (inconnu)").append('\n')
                            append("Content type : 0x").append(u32(0x74).toString(16).uppercase()).append('\n')
                            append("Content flags : 0x").append(u32(0x78).toString(16).uppercase()).append('\n')
                            val pkgFlags = u32(0x04)
                            val contentType = u32(0x74)
                            val contentFlags = u32(0x78)
                            val dpProbe = (((contentType and 0xFFL) shl 8) or (contentFlags ushr 24)).toInt()
                            val typeProbe = ((pkgFlags ushr 16) and 0xFFFFL).toInt()
                            val state = when {
                                dpProbe == 0x1E43 -> "Official DP"
                                typeProbe == 0x8300 || typeProbe == 0x8100 -> "Official"
                                else -> "Fake"
                            }
                            val contentTypeName = when (contentType.toInt()) {
                                0x1A -> "GD • jeu"
                                0x1E -> "DP • mise à jour"
                                0x1B -> "AC • contenu additionnel"
                                0x1C -> "AL • add-on sans données"
                                else -> "Type non répertorié"
                            }
                            append("Type de contenu : ").append(contentTypeName).append('\n')
                            append("État du package : ").append(state).append('\n')

                            append("Promote size : 0x").append(u32(0x7C).toString(16).uppercase()).append('\n')
                            append("Version date : 0x").append(u32(0x80).toString(16).uppercase()).append('\n')
                            append("Version hash : 0x").append(u32(0x84).toString(16).uppercase()).append('\n')
                            append("IRO tag : 0x").append(u32(0x98).toString(16).uppercase()).append('\n')
                            append("EKC version : 0x").append(u32(0x9C).toString(16).uppercase()).append('\n')
                            append("PFS image count : ").append(u32(0x404)).append('\n')
                            append("PFS flags : 0x").append(u64(0x408).toString(16).uppercase()).append('\n')
                            append("PFS image offset : 0x").append(u64(0x410).toString(16).uppercase()).append('\n')
                            append("PFS image size : 0x").append(u64(0x418).toString(16).uppercase()).append('\n')
                            append("Mount image offset : 0x").append(u64(0x420).toString(16).uppercase()).append('\n')
                            append("Mount image size : 0x").append(u64(0x428).toString(16).uppercase()).append('\n')
                            append("Package size : 0x").append(u64(0x430).toString(16).uppercase()).append('\n')
                            append("PFS signed size : 0x").append(u32(0x438).toString(16).uppercase()).append('\n')
                            append("PFS cache size : 0x").append(u32(0x43C).toString(16).uppercase()).append('\n')
                            append("PFS image digest : ").append(hex(0x440, 32)).append('\n')
                            append("PFS signed digest : ").append(hex(0x460, 32)).append('\n')
                            append("PFS split size #0 : 0x").append(u64(0x480).toString(16).uppercase()).append('\n')
                            append("PFS split size #1 : 0x").append(u64(0x488).toString(16).uppercase()).append('\n')
                            append("Digest table entries #1 : ").append(hex(0x100, 32)).append('\n')
                            append("Digest table entries #2 : ").append(hex(0x120, 32)).append('\n')
                            append("Digest table : ").append(hex(0x140, 32)).append('\n')
                            append("Body digest : ").append(hex(0x160, 32)).append('\n')
                            val tableLength = count * 0x20L
                            if (count >= 1L && count <= 0x10000L && tableOffset >= 0x5A0L &&
                                tableLength <= 4L * 1024 * 1024 && tableOffset + tableLength <= Long.MAX_VALUE) {
                                val table = DumpForgeInspector.readSourceRange(this@PkgInspectorHost, uri, ext,
                                    tableOffset, tableLength.toInt())
                                if (table != null && table.size.toLong() == tableLength) {
                                    data class Ps4EntryRow(val id: Long, val nameOffset: Long, val flags1: Long, val flags2: Long, val dataOffset: Long, val dataSize: Long)
                                    val rows = ArrayList<Ps4EntryRow>(count.toInt())
                                    for (index in 0 until count.toInt()) {
                                        val p = index * 0x20
                                        fun field(q: Int) = ByteBuffer.wrap(table, p + q, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
                                        rows.add(Ps4EntryRow(field(0), field(4), field(8), field(12), field(16), field(20)))
                                    }
                                    val namesEntry = rows.firstOrNull { it.id == 0x200L }
                                    val names = if (namesEntry != null && namesEntry.dataSize in 1..(4L * 1024 * 1024) &&
                                        namesEntry.dataOffset <= Long.MAX_VALUE) {
                                        DumpForgeInspector.readSourceRange(this@PkgInspectorHost, uri, ext,
                                            namesEntry.dataOffset, namesEntry.dataSize.toInt())
                                    } else null
                                    val knownNames = mapOf(
                                        0x400L to "license.dat", 0x401L to "license.info", 0x402L to "nptitle.dat",
                                        0x403L to "npbind.dat", 0x404L to "selfinfo.dat", 0x406L to "imageinfo.dat",
                                        0x409L to "psreserved.dat", 0x1000L to "param.sfo", 0x1001L to "playgo-chunk.dat",
                                        0x1002L to "playgo-chunk.sha", 0x1003L to "playgo-manifest.xml",
                                        0x408L to "origin-deltainfo.dat", 0x409L to "psreserved.dat",
                                        0x1004L to "pronunciation.xml", 0x1005L to "pronunciation.sig",
                                        0x1006L to "pic1.png", 0x1008L to "app/playgo-chunk.dat",
                                        0x100BL to "shareparam.json", 0x100CL to "shareoverlayimage.png",
                                        0x100DL to "save_data.png", 0x1200L to "icon0.png",
                                        0x1220L to "pic0.png", 0x1240L to "snd0.at9",
                                        0x1260L to "changeinfo/changeinfo.xml", 0x1280L to "icon0.dds",
                                        0x12A0L to "pic0.dds", 0x12C0L to "pic1.dds",
                                        0x1400L to "trophy/trophy00.trp"
                                    )
                                    append("\n\nTABLE DES ENTRÉES PS4 (").append(rows.size).append(")")
                                    rows.forEach { row ->
                                        val resolvedName = names?.let { bytes ->
                                            if (row.nameOffset < bytes.size.toLong() && row.nameOffset <= Int.MAX_VALUE.toLong()) {
                                                val begin = row.nameOffset.toInt()
                                                val scanEnd = minOf(bytes.size, begin + 2048)
                                                val finish = (begin until scanEnd).firstOrNull { bytes[it].toInt() == 0 } ?: scanEnd
                                                if (finish > begin) bytes.copyOfRange(begin, finish).toString(Charsets.US_ASCII) else ""
                                            } else ""
                                        }.orEmpty()
                                        val name = resolvedName.ifBlank { knownNames[row.id] ?: "entry_0x%08X.bin".format(row.id) }
                                        append("\n\n").append(name)
                                        append("\n  ID : 0x").append(row.id.toString(16).uppercase())
                                        append("\n  Name offset : 0x").append(row.nameOffset.toString(16).uppercase())
                                        append("\n  Flags1 : 0x").append(row.flags1.toString(16).uppercase())
                                        append("\n  Flags2 : 0x").append(row.flags2.toString(16).uppercase())
                                        append("\n  Data offset : 0x").append(row.dataOffset.toString(16).uppercase())
                                        val encrypted = (row.flags1 and 0x80000000L) != 0L
                                        val storedSize = if (encrypted) (row.dataSize + 15L) and -16L else row.dataSize
                                        append("\n  Data size logique : ").append(row.dataSize).append(" octets")
                                        append("\n  Data size stockée : ").append(storedSize).append(" octets")
                                        val sourceLength = inspectedSourceLength
                                        val entryEnd = if (row.dataOffset <= Long.MAX_VALUE - storedSize) row.dataOffset + storedSize else Long.MAX_VALUE
                                        val inBounds = sourceLength > 0L && row.dataOffset >= 0L && entryEnd <= sourceLength
                                        append("\n  Contrôle des limites : ").append(when {
                                            sourceLength <= 0L -> "Non disponible"
                                            inBounds -> "OK"
                                            else -> "Hors fichier"
                                        })
                                        append("\n  Stockage chiffré : ").append(if (encrypted) "Oui" else "Non")
                                        append("\n  Index de clé : ").append((row.flags2 ushr 12) and 0x0FL)
                                    }
                                } else append("\n\nTable d'entrées inaccessible ou incomplète.")
                            } else append("\n\nTable d'entrées hors limites ou trop volumineuse : lecture refusée.")
                            append("\n\nEn-tête PS4 brut (0x5A0 octets) :")
                            var rawPos = 0
                            while (rawPos < ps4Header.size) {
                                val limit = minOf(rawPos + 16, ps4Header.size)
                                append("\n%04X".format(rawPos)).append("  ")
                                for (j in rawPos until limit) append("%02X ".format(ps4Header[j].toInt() and 255))
                                rawPos = limit
                            }
                        }

                        append("En-tête brut (premiers 128 octets)\n")
                        val limit = minOf(header.size, 128)
                        var offset = 0
                        while (offset < limit) {
                            val end = minOf(offset + 16, limit)
                            append("%08X".format(offset)).append("  ")
                            for (i in offset until end) append("%02X ".format(header[i].toInt() and 255))
                            append('\n')
                            offset = end
                        }
                        append("\nAucune interprétation de champs non vérifiés n'est appliquée à ce format.")
                    }
                }
            }
            } catch (_:Exception) {
                "Analyse des en-têtes interrompue : structure invalide ou lecture SAF impossible."
            } catch (_:OutOfMemoryError) {
                "Analyse interrompue : mémoire Android insuffisante pour lire ces métadonnées."
            }
            runOnUiThread {
                if (!isFinishing && !isDestroyed && generation == inspectionGeneration) showTextPreview("En-tête / Internes", report)
            }
        }
    }

    private fun classifyPackage(uri:Uri,extension:String):String {
        if(extension.lowercase(Locale.ROOT)!="pkg") return ""
        val header=DumpForgeInspector.readSourceRange(this,uri,extension,0L,0x100) ?: return ""
        if(header.size<8) return ""
        val magic=header.copyOfRange(0,4).toString(Charsets.US_ASCII)
        return when(magic) {
            "\u007fFIH" -> if(header.size>5 && (header[5].toInt() and 255)==0x80) "OFC (Official)" else "FPKG (Fake)"
            "\u007fLIH" -> "Backport (LIH)"
            "\u007fCNT" -> {
                val contentId=if(header.size>=0x64) header.copyOfRange(0x40,0x64).toString(Charsets.US_ASCII).substringBefore('\u0000') else ""
                val titleSegment=contentId.substringAfter('-', "").take(9)
                if(titleSegment.startsWith("PPSA",true)) {
                    "PS5 CNT • classification non déterminée"
                } else {
                    val pkgType=((header[4].toLong() and 255) shl 24) or ((header[5].toLong() and 255) shl 16) or ((header[6].toLong() and 255) shl 8) or (header[7].toLong() and 255)
                    if((pkgType and 0x80000000L)!=0L) "OFC (Official)" else "FPKG (Fake)"
                }
            }
            else -> ""
        }
    }

        private fun buildTreeIndex(data:DumpForgeInfo):Pair<List<TreeEntry>,Map<String,List<TreeEntry>>> {
        fun normalize(path:String)=path.replace('\\','/').trim().trim('/').replace(Regex("/+"),"/")
        // Les chemins sont sensibles à la casse : ne jamais fusionner deux fichiers
        // distincts uniquement parce que leur nom ne diffère que par les majuscules.
        fun logicalPath(raw:String):String = normalize(raw)
        val byPath=linkedMapOf<String,TreeEntry>()
        data.files.forEach { file ->
            val raw=normalize(file.path)
            val logical=logicalPath(raw)
            if(logical.isNotBlank()) {
                // Une même entrée physique ne doit apparaître qu'une fois, mais les
                // variantes de casse et Image0/Sc0 restent toutes visibles.
                byPath.putIfAbsent(logical,TreeEntry(logical,false,file.size,raw))
            }
        }
        val dirsByPath=linkedMapOf<String,String>()
        fun addDirectoryAndParents(path:String) {
            if(path.isBlank()) return
            val parts=path.split('/')
            for(i in 1..parts.size) {
                val directory=parts.take(i).joinToString("/")
                dirsByPath.putIfAbsent(directory,directory)
            }
        }
        byPath.values.forEach { entry ->
            val parent=entry.path.substringBeforeLast('/',"")
            if(parent.isNotBlank()) addDirectoryAndParents(parent)
        }
        data.emptyDirs.forEach { raw ->
            val logical=logicalPath(raw)
            if(logical.isNotBlank()) addDirectoryAndParents(logical)
        }
        val canonicalFiles=byPath.values.map { entry ->
            val parts=entry.path.split('/')
            val canonicalPath=parts.mapIndexed { index,part ->
                if(index==parts.lastIndex) part
                else {
                    val parent=parts.take(index+1).joinToString("/")
                    dirsByPath[parent] ?: parent
                }
            }.joinToString("/")
            TreeEntry(canonicalPath,false,entry.size,entry.rawPath)
        }
        val entries=(dirsByPath.values.map { TreeEntry(it,true,0L,it) }+canonicalFiles)
            .distinctBy { it.path }
        val sorted=entries.sortedWith(compareBy<TreeEntry>({ !it.directory },{ it.path.substringAfterLast('/').lowercase(Locale.ROOT) },{it.path}))
        val grouped=sorted.groupBy { it.path.substringBeforeLast('/',"") }
        return Pair(sorted,grouped)
    }

        private fun renderTree() {
        if(inspection==null) return
        tree.removeAllViews()
        val rows=ArrayList<Pair<TreeEntry,Int>>()
        if(filter.isNotEmpty()) {
            val matchingDirs=treeEntries.filter { it.directory && it.path.contains(filter,ignoreCase=true) }
            val matchingDirPaths=matchingDirs.map { it.path }
            matchingDirs.forEach { rows.add(it to it.path.count { c->c=='/' }.coerceAtMost(7)) }
            treeEntries.filter { !it.directory && (it.path.contains(filter,ignoreCase=true) || matchingDirPaths.any { dir->it.path.startsWith("$dir/",ignoreCase=true) }) }
                .forEach { rows.add(it to it.path.count { c->c=='/' }.coerceAtMost(7)) }
            rows.sortWith(compareBy<Pair<TreeEntry,Int>>({it.first.path.lowercase(Locale.ROOT)},{!it.first.directory}))
        } else {
            fun appendChildren(parent:String,depth:Int) {
                childrenByParent[parent].orEmpty().forEach { entry ->
                    rows.add(entry to depth.coerceAtMost(7))
                    if(entry.directory && entry.path in expanded) appendChildren(entry.path,depth+1)
                }
            }
            appendChildren("",0)
        }
        if(rows.isEmpty()) {
            val empty=TextView(this).apply { text=if(filter.isEmpty()) "Aucun fichier indexé." else "Aucun résultat."; textSize=12f; setTextColor(themeColors().fourth); setPadding(dp(8),dp(14),dp(8),dp(14)) }
            tree.addView(empty); return
        }
        rows.forEachIndexed { rowIndex, (entry,depth) ->
            val isDir=entry.directory
            val row=LinearLayout(this).apply {
                orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL
                setPadding(dp(8)+dp(depth*13),dp(8),dp(8),dp(8))
                val p=themeColors()
                background=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,intArrayOf(if(isDir) Color.argb(105,Color.red(p.second),Color.green(p.second),Color.blue(p.second)) else Color.argb(48,Color.red(p.third),Color.green(p.third),Color.blue(p.third)),Color.argb(22,255,255,255))).apply { cornerRadius=dp(9).toFloat(); setStroke(dp(1),if(isDir) Color.argb(125,Color.red(p.second),Color.green(p.second),Color.blue(p.second)) else Color.argb(45,255,255,255)) }
            }
            val selection=CheckBox(this).apply {
                isChecked = selectedForBatch.containsKey(entry.path)
                buttonTintList = android.content.res.ColorStateList.valueOf(themeColors().second)
                contentDescription = "Sélectionner "+entry.path
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selectedForBatch[entry.path] = entry else selectedForBatch.remove(entry.path)
                    treeStatus.text = localizedInspectorText("Sélection pour extraction : ")+selectedForBatch.size
                }
            }
            val icon=TextView(this).apply { text=if(isDir) (if(entry.path in expanded) "▾ 📁" else "▸ 📁") else if(entry.path.substringAfterLast('.').lowercase(Locale.ROOT) in setOf("png","jpg","jpeg","webp","bmp")) "🖼" else "📄"; textSize=13f; setPadding(0,0,dp(8),0) }
            val name=TextView(this).apply {
                text=entry.path.substringAfterLast('/')+(if(isDir) "" else "  ·  "+humanSize(entry.size))
                textSize=12f; setTextColor(if(isDir) themeColors().second else themeColors().third)
                typeface=if(isDir) Typeface.DEFAULT_BOLD else Typeface.MONOSPACE
                maxLines=2; ellipsize=android.text.TextUtils.TruncateAt.END
            }
            row.addView(selection,LinearLayout.LayoutParams(dp(34),dp(40)))
            row.addView(icon)
            row.addView(name,LinearLayout.LayoutParams(0,-2,1f))
            row.setOnClickListener {
                if(isDir && filter.isEmpty()) { if(!expanded.add(entry.path)) expanded.remove(entry.path); renderTree() }
                else if(!isDir) showFileActions(entry)
            }
            row.setOnTouchListener { v,event -> if(event.action==MotionEvent.ACTION_DOWN) v.animate().scaleX(.99f).scaleY(.99f).setDuration(55).start() else if(event.action==MotionEvent.ACTION_UP || event.action==MotionEvent.ACTION_CANCEL) v.animate().scaleX(1f).scaleY(1f).setDuration(75).start(); false }
            row.alpha=0f
            row.translationY=dp(5).toFloat()
            tree.addView(row,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(5) })
            row.animate().alpha(1f).translationY(0f).setStartDelay((rowIndex.coerceAtMost(12)*18L)).setDuration(190L).start()
        }
    }

    private fun showFileActions(entry:TreeEntry) {
        // Un fichier sélectionné propose uniquement les deux opérations demandées.
        showStyledChoices(
            entry.path.substringAfterLast('/')+" • "+humanSize(entry.size),
            listOf("🗑  SUPPRIMER","♻  REMPLACER")
        ) { choice ->
            when(choice) {
                0 -> deleteSelectedTreeFile(entry)
                1 -> replaceSelectedTreeFile(entry)
            }
        }
    }

    private fun replaceSelectedTreeFile(entry:TreeEntry) {
        val mode=when(selectedExtension.lowercase(Locale.ROOT).removePrefix(".")) {
            "pkg","fpkg" -> "pkg"
            "ffpkg" -> "ffpkg"
            "exfat" -> "exfat"
            "ffpfs" -> "ffpfs"
            else -> null
        }
        if(mode==null) {
            showStyledText("REMPLACEMENT","Ce format ne permet pas le remplacement direct depuis l'arborescence.",false)
            return
        }
        val source=selectedUri ?: return
        if(mode=="exfat") {
            val partition=detectExfatPartition(source,selectedExtension)
            if(partition==null) {
                showStyledText("REMPLACEMENT","Aucun volume exFAT valide n'a été détecté.",false)
                return
            }
            selectedExfatPartitionOffset=partition.first
            selectedExfatPartitionLength=partition.second
        }
        pickDirectReplacement(mode,entry.rawPath)
    }

    private fun deleteSelectedTreeFile(entry:TreeEntry) {
        val source=selectedUri ?: return
        val mode=when(selectedExtension.lowercase(Locale.ROOT).removePrefix(".")) {
            "pkg","fpkg" -> "pkg"
            "ffpkg" -> "ffpkg"
            "exfat" -> "exfat"
            "ffpfs" -> "ffpfs"
            else -> null
        }
        if(mode==null) {
            showStyledText("SUPPRESSION","Ce format ne permet pas cette opération depuis l'arborescence.",false)
            return
        }
        if(mode=="exfat") {
            val partition=detectExfatPartition(source,selectedExtension)
            if(partition==null) {
                showStyledText("SUPPRESSION","Aucun volume exFAT valide n'a été détecté.",false)
                return
            }
            selectedExfatPartitionOffset=partition.first
            selectedExfatPartitionLength=partition.second
        }
        showStyledChoices("SUPPRIMER « "+entry.path+" » ?",listOf("ANNULER","CONFIRMER LA SUPPRESSION")) { choice ->
            if(choice==1) runDirectEditorTask("SUPPRESSION") {
                when(mode) {
                    "pkg" -> {
                        val result=PkgInPlaceEditor(this,source).deleteEntryByName(entry.rawPath,true,entry.size)
                        "Entrée "+entry.rawPath+" retirée de la table du PKG. "+result.newEntryCount+" entrées restantes."
                    }
                    "ffpkg" -> {
                        val result=FfpkgInPlaceEditor(this,source).deleteFileByPath(entry.rawPath)
                        "Entrée "+entry.rawPath+" retirée du répertoire UFS2. Inode "+result.targetInode+"."
                    }
                    "exfat" -> {
                        val result=ExfatPathEditor(this,source,selectedExfatPartitionOffset,selectedExfatPartitionLength).deletePath(entry.rawPath)
                        "Fichier supprimé : "+entry.rawPath+" ; clusters libérés : "+result.clustersReclaimed+"."
                    }
                    "ffpfs" -> {
                        val result=PfsInPlaceEditor(this,source).deleteFileByPath(entry.rawPath)
                        "Entrée "+entry.rawPath+" retirée du répertoire PFS. Inode "+result.inodeNumber+"."
                    }
                    else -> throw IOException("Format non pris en charge")
                }
            }
        }
    }

    private fun showAddFile() {
        val source=selectedUri ?: run {
            showStyledText("AJOUTER UN FICHIER","Sélectionne d'abord un PKG ou un volume pris en charge.",false)
            return
        }
        val mode=when(selectedExtension.lowercase(Locale.ROOT).removePrefix(".")) {
            "pkg","fpkg" -> "pkg_add"
            "exfat" -> "exfat_add"
            else -> null
        }
        if(mode==null) {
            showStyledText("AJOUTER UN FICHIER","L'ajout depuis l'arborescence est actuellement disponible pour PKG et exFAT. Le format sélectionné ne dispose pas encore d'un moteur d'ajout compatible.",false)
            return
        }
        if(mode=="exfat_add") {
            val partition=detectExfatPartition(source,selectedExtension)
            if(partition==null) {
                showStyledText("AJOUTER UN FICHIER","Aucun volume exFAT valide n'a été détecté.",false)
                return
            }
            selectedExfatPartitionOffset=partition.first
            selectedExfatPartitionLength=partition.second
        }
        promptDirectPath("EMPLACEMENT ET NOM DU NOUVEAU FICHIER") { path ->
            pickDirectReplacement(mode,path)
        }
    }

    private fun showFileInformation(entry:TreeEntry) {
        val extension=entry.path.substringAfterLast('.', "").lowercase(Locale.ROOT).ifBlank { "sans extension" }
        val rawPath=entry.rawPath
        val details=buildString {
            append("Nom : ").append(entry.path.substringAfterLast('/'))
            append("\nChemin dans le package : ").append(entry.path)
            if(rawPath!=entry.path) append("\nChemin source : ").append(rawPath)
            append("\nExtension : ").append(extension)
            append("\nTaille exacte : ").append(entry.size).append(" octets")
            append("\nTaille lisible : ").append(humanSize(entry.size))
            append("\nTaille hexadécimale : 0x").append(entry.size.toString(16).uppercase(Locale.ROOT))
            append("\nType : fichier\nSource : lecture directe dans le package")
        }
        showStyledText("Informations du fichier",details,true)
    }

    private fun requestSingleFileExport(entry:TreeEntry) {
        if(entry.size<=0L) {
            Toast.makeText(this,localizedInspectorText("Ce fichier est vide."),Toast.LENGTH_SHORT).show()
            return
        }
        pendingExport=entry
        pendingExportSource=selectedUri
        pendingExportExtension=selectedExtension
        pendingExportGeneration=inspectionGeneration
        val safeName=entry.path.substringAfterLast('/').replace('/', '_').replace('\\','_').replace(':','_').ifBlank { "fichier.bin" }
        val intent=Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type="application/octet-stream"
            putExtra(Intent.EXTRA_TITLE,safeName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        try { startActivityForResult(intent,exportRequestCode) }
        catch (_:Exception) {
            pendingExport=null
            pendingExportSource=null
            pendingExportExtension=null
            pendingExportGeneration=null
            Toast.makeText(this,localizedInspectorText("Impossible d'ouvrir le sélecteur d'enregistrement."),Toast.LENGTH_LONG).show()
        }
    }

    private fun exportSingleFile(destination:Uri,entry:TreeEntry,source:Uri,extension:String,generation:Int) {
        metadata.text=localizedInspectorText("Extraction du fichier : ")+entry.path.substringAfterLast('/')+"\n"+humanSize(entry.size)+"\n"+localizedInspectorText("Le reste du package n'est pas extrait.")
        worker.execute {
            var written=0L
            var failure:String?=null
            try {
                if(entry.size<0L) throw IOException("Taille de fichier négative")
                val sourceDigest=java.security.MessageDigest.getInstance("SHA-256")
                contentResolver.openOutputStream(destination,"w")?.use { output ->
                    val chunkSize=1024*1024
                    while(written<entry.size) {
                        val count=minOf(chunkSize.toLong(),entry.size-written).toInt()
                        val bytes=DumpForgeInspector.readRange(this,source,extension,entry.rawPath,written,count)
                            ?: throw IllegalStateException("Lecture impossible à l'offset "+written)
                        if(bytes.isEmpty() || bytes.size>count || bytes.size.toLong()>entry.size-written) throw IllegalStateException("Bloc de données invalide")
                        output.write(bytes)
                        sourceDigest.update(bytes)
                        written=Math.addExact(written,bytes.size.toLong())
                    }
                    output.flush()
                } ?: throw IllegalStateException("Impossible d'écrire dans le fichier de destination")
                if(written!=entry.size) throw IOException("Taille écrite incorrecte")
                val destinationDigest=java.security.MessageDigest.getInstance("SHA-256")
                var verified=0L
                contentResolver.openInputStream(destination)?.use { input ->
                    val buffer=ByteArray(1024*1024)
                    while(true) {
                        val count=input.read(buffer)
                        if(count<0) break
                        if(count==0) continue
                        verified=Math.addExact(verified,count.toLong())
                        if(verified>entry.size) throw IOException("La destination contient plus de données que prévu")
                        destinationDigest.update(buffer,0,count)
                    }
                } ?: throw IOException("Relecture du fichier extrait impossible")
                if(verified!=entry.size || !sourceDigest.digest().contentEquals(destinationDigest.digest())) {
                    throw IOException("Vérification SHA-256 après extraction échouée")
                }
            } catch (e:Exception) {
                failure=e.message ?: "Erreur inconnue"
            }
            runOnUiThread {
                if(isFinishing || isDestroyed || generation!=inspectionGeneration) return@runOnUiThread
                if(failure==null && written==entry.size) {
                    metadata.text=localizedInspectorText("Extraction terminée : ")+entry.path.substringAfterLast('/')+"\n"+humanSize(written)
                    Toast.makeText(this,localizedInspectorText("Fichier extrait : ")+humanSize(written),Toast.LENGTH_LONG).show()
                } else {
                    metadata.text=localizedInspectorText("Échec de l'extraction : ")+failure+"\n"+humanSize(written)+localizedInspectorText(" écrits sur ")+humanSize(entry.size)+"."
                    Toast.makeText(this,localizedInspectorText("Extraction incomplète : ")+failure,Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun requestBatchExport() {
        val source = selectedUri
        val currentInspection = inspection
        if (source == null || currentInspection == null) {
            Toast.makeText(this, localizedInspectorText("Sélectionne d'abord un package indexé."), Toast.LENGTH_SHORT).show()
            return
        }
        if (selectedForBatch.isEmpty()) {
            Toast.makeText(this, localizedInspectorText("Coche au moins un fichier ou un dossier."), Toast.LENGTH_SHORT).show()
            return
        }
        val files = linkedMapOf<String,TreeEntry>()
        selectedForBatch.values.forEach { selected ->
            if (selected.directory) {
                val prefix = selected.path.trimEnd('/') + "/"
                treeEntries.filter { !it.directory && it.path.startsWith(prefix) }.forEach { files.putIfAbsent(it.path,it) }
            } else {
                files.putIfAbsent(selected.path,selected)
            }
        }
        val entries = files.values.sortedBy { it.path }
        if (entries.isEmpty()) {
            Toast.makeText(this, localizedInspectorText("La sélection ne contient aucun fichier."), Toast.LENGTH_SHORT).show()
            return
        }
        pendingBatchEntries = entries
        pendingBatchSource = source
        pendingBatchExtension = selectedExtension
        pendingBatchGeneration = inspectionGeneration
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try { startActivityForResult(intent,batchExportRequestCode) }
        catch (_:Exception) {
            pendingBatchEntries = null
            pendingBatchSource = null
            pendingBatchExtension = null
            pendingBatchGeneration = null
            Toast.makeText(this,localizedInspectorText("Impossible d'ouvrir le dossier de destination."),Toast.LENGTH_LONG).show()
        }
    }

    private fun exportBatchToTree(
        treeUri: Uri,
        entries: List<TreeEntry>,
        source: Uri,
        extension: String,
        generation: Int
    ) {
        val root = DocumentFile.fromTreeUri(this,treeUri)
            ?: run { showStyledText("EXTRACTION GROUPÉE","Dossier de destination inaccessible.",false); return }
        metadata.text = localizedInspectorText("Extraction groupée en cours : ")+entries.size+" fichiers."
        worker.execute {
            var completed = 0
            var totalWritten = 0L
            var failure: String? = null
            try {
                for (entry in entries) {
                    var parent = root
                    val parts = entry.path.replace('\\','/').split('/')
                    if (parts.isEmpty() || parts.any { it.isBlank() || it=="." || it==".." }) {
                        throw IOException("Chemin interne invalide : "+entry.path)
                    }
                    for (directoryName in parts.dropLast(1)) {
                        val matches = parent.listFiles().filter { it.name == directoryName }
                        if (matches.size > 1) throw IOException("Dossier de destination ambigu : "+directoryName)
                        val directory = matches.singleOrNull() ?: parent.createDirectory(directoryName)
                            ?: throw IOException("Création du dossier impossible : "+directoryName)
                        if (!directory.isDirectory) throw IOException("Un fichier bloque le dossier : "+directoryName)
                        parent = directory
                    }
                    val fileName = parts.last()
                    if (parent.listFiles().any { it.name == fileName }) {
                        throw IOException("Le fichier existe déjà dans la destination : "+entry.path)
                    }
                    if(entry.size<0L) throw IOException("Taille de fichier négative : "+entry.path)
                    val destination = parent.createFile("application/octet-stream",fileName)
                        ?: throw IOException("Création du fichier impossible : "+entry.path)
                    var written = 0L
                    val sourceDigest = java.security.MessageDigest.getInstance("SHA-256")
                    try {
                        contentResolver.openOutputStream(destination.uri,"w")?.use { output ->
                            val chunkSize = 1024 * 1024
                            while (written < entry.size) {
                                val count = minOf(chunkSize.toLong(),entry.size-written).toInt()
                                val bytes = DumpForgeInspector.readRange(this,source,extension,entry.rawPath,written,count)
                                    ?: throw IOException("Lecture impossible : "+entry.path+" à l'offset "+written)
                                if (bytes.isEmpty() || bytes.size > count || bytes.size.toLong()>entry.size-written) {
                                    throw IOException("Bloc de données invalide : "+entry.path)
                                }
                                output.write(bytes)
                                sourceDigest.update(bytes)
                                written = Math.addExact(written,bytes.size.toLong())
                            }
                            output.flush()
                        } ?: throw IOException("Ouverture de destination impossible : "+entry.path)
                        if (written != entry.size || destination.length() != entry.size) {
                            throw IOException("Vérification de taille échouée : "+entry.path)
                        }
                        val destinationDigest=java.security.MessageDigest.getInstance("SHA-256")
                        var verified=0L
                        contentResolver.openInputStream(destination.uri)?.use { input ->
                            val buffer=ByteArray(1024*1024)
                            while(true) {
                                val count=input.read(buffer)
                                if(count<0) break
                                if(count==0) continue
                                verified=Math.addExact(verified,count.toLong())
                                if(verified>entry.size) throw IOException("La destination contient plus de données que prévu : "+entry.path)
                                destinationDigest.update(buffer,0,count)
                            }
                        } ?: throw IOException("Relecture de destination impossible : "+entry.path)
                        if(verified!=entry.size || !sourceDigest.digest().contentEquals(destinationDigest.digest())) {
                            throw IOException("Vérification SHA-256 après extraction échouée : "+entry.path)
                        }
                    } catch (failureForFile: Exception) {
                        if (!destination.delete()) {
                            throw IOException("Extraction interrompue ; fichier partiel impossible à supprimer : "+entry.path,failureForFile)
                        }
                        throw failureForFile
                    }
                    completed++
                    totalWritten = Math.addExact(totalWritten,written)
                }
            } catch (error: Exception) {
                failure = error.message ?: error.javaClass.simpleName
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || generation != inspectionGeneration) return@runOnUiThread
                if (failure == null) {
                    metadata.text = localizedInspectorText("Extraction groupée terminée : ")+completed+"/"+entries.size+" fichiers\n"+humanSize(totalWritten)
                    Toast.makeText(this,localizedInspectorText("Extraction groupée terminée : ")+completed+" fichiers",Toast.LENGTH_LONG).show()
                } else {
                    metadata.text = localizedInspectorText("Extraction groupée interrompue : ")+failure+"\n"+completed+"/"+entries.size+" fichiers ; "+humanSize(totalWritten)
                    Toast.makeText(this,localizedInspectorText("Extraction groupée interrompue : ")+failure,Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun isTrophyFile(path:String):Boolean {
        val p=path.lowercase(Locale.ROOT)
        return p.contains("trophy") || p.endsWith(".trp") || p.endsWith(".ucp")
    }

    private fun isActivityFile(path:String):Boolean {
        val p=path.lowercase(Locale.ROOT)
        return p.contains("/activity/") || p.contains("/activities/") || p.startsWith("activity/") || p.startsWith("activities/") || p.endsWith("/uds/uds00.ucp") || p=="uds/uds00.ucp"
    }

    private fun isExecutableFile(path:String):Boolean {
        val p=path.lowercase(Locale.ROOT)
        val name=p.substringAfterLast('/')
        return name=="eboot.bin" || name.endsWith(".self") || name.endsWith(".sprx") || name.endsWith(".prx") || name.endsWith(".elf")
    }

    private data class TrophyEntry(val id:String,val name:String,val detail:String,val grade:String,val hidden:Boolean,val icon:ByteArray?,val type:String="")


    private fun readTrpTrophies(file:DumpForgeFile,uri:Uri,sourceExtension:String,sourceFiles:List<DumpForgeFile>):Pair<String,List<TrophyEntry>>? {
        fun read(path:String,offset:Long,length:Int)=DumpForgeInspector.readRange(this,uri,sourceExtension,path,offset,length)
        fun be32(b:ByteArray,p:Int):Long {
            if(p<0 || p+4>b.size) return -1L
            return ((b[p].toLong() and 255) shl 24) or ((b[p+1].toLong() and 255) shl 16) or ((b[p+2].toLong() and 255) shl 8) or (b[p+3].toLong() and 255)
        }
        fun be64(b:ByteArray,p:Int):Long {
            if(p<0 || p+8>b.size) return -1L
            var v=0L
            for(i in 0 until 8) { if(v>(Long.MAX_VALUE ushr 8)) return -1L; v=(v shl 8) or (b[p+i].toLong() and 255) }
            return v
        }
        val header=read(file.path,0L,0x60) ?: return null
        if(header.size<0x38 || !header.copyOfRange(0,4).contentEquals(byteArrayOf(0xDC.toByte(),0xA2.toByte(),0x4D,0x00))) return null
        val entries=ArrayList<Triple<String,Long,Long>>()
        fun addEntry(name:String,offset:Long,size:Long):Boolean {
            if(name.isBlank() || offset<0 || size<0 || offset>file.size || size>file.size-offset) return false
            entries.add(Triple(name,offset,size))
            return true
        }

        // Loopayeh retail TRP layout: 0x38-byte header and 24-byte entry names.
        run {
            val count=be32(header,4)
            val declared=be64(header,8)
            val entrySize=be32(header,0x14)
            if(count in 1L..10000L && declared==file.size && entrySize==0x40L) {
                val tableLength=count*entrySize
                if(tableLength<=4L*1024L*1024L && 0x38L+tableLength<=file.size) {
                    val table=read(file.path,0x38L,tableLength.toInt())
                    if(table!=null && table.size==tableLength.toInt()) {
                        val candidate=ArrayList<Triple<String,Long,Long>>()
                        var valid=true
                        for(i in 0 until count.toInt()) {
                            val at=i*0x40
                            val offset=be64(table,at+8)
                            val size=be64(table,at+16)
                            val name=table.copyOfRange(at+40,at+64).toString(Charsets.US_ASCII).substringBefore('\u0000')
                            if(name.isBlank() || offset<0 || size<0 || offset>file.size || size>file.size-offset) { valid=false; break }
                            candidate.add(Triple(name,offset,size))
                        }
                        if(valid && candidate.any { it.first.endsWith(".ESFM",true) || it.first.endsWith(".SFM",true) || it.first.endsWith(".PNG",true) }) entries.addAll(candidate)
                    }
                }
            }
        }

        // PkgViewer / PS4PKGTool TRP layout: versions 1-2 use 0x40 header,
        // version 3 uses 0x60; entry name[36], offset u32@36, size u64@40.
        if(entries.isEmpty()) {
            val version=be32(header,4)
            val declared=be64(header,8)
            val count=be32(header,16)
            val entrySize=be32(header,20)
            val headerSize=if(version==3L) 0x60L else 0x40L
            if(version in 1L..3L && declared==file.size && count in 1L..10000L &&
                entrySize in 0x40L..4096L && headerSize+count*entrySize<=file.size &&
                count*entrySize<=4L*1024L*1024L) {
                val table=read(file.path,headerSize,(count*entrySize).toInt())
                if(table!=null && table.size==(count*entrySize).toInt()) {
                    val candidate=ArrayList<Triple<String,Long,Long>>()
                    var valid=true
                    for(i in 0 until count.toInt()) {
                        val at=i*entrySize.toInt()
                        val name=table.copyOfRange(at,at+36).toString(Charsets.UTF_8).substringBefore('\u0000')
                        val offset=be32(table,at+36)
                        val size=be64(table,at+40)
                        if(name.isBlank() || offset<0 || size<0 || offset>file.size || size>file.size-offset) { valid=false; break }
                        candidate.add(Triple(name,offset,size))
                    }
                    if(valid) entries.addAll(candidate)
                }
            }
        }
        if(entries.isEmpty()) return null

        val npidPaths=sourceFiles.filter {
            val n=it.path.substringAfterLast('/').lowercase(Locale.ROOT)
            n=="npbind.dat" || n=="nptitle.dat"
        }
        var knownNpid:String?=null
        for(npFile in npidPaths) {
            val bytes=read(npFile.path,0L,minOf(npFile.size,1024L*1024L).toInt()) ?: continue
            val match=Regex("NPWR\\d{5}_\\d{2}").find(bytes.toString(Charsets.ISO_8859_1))
            if(match!=null) { knownNpid=match.value; break }
        }

        val orderedNames=listOf("TROP.ESFM","TROP.SFM","TROPCONF.ESFM","TROPCONF.SFM")
        val metadata=orderedNames.mapNotNull { wanted -> entries.firstOrNull { it.first.equals(wanted,true) } } +
            entries.filter { e -> e.first.uppercase(Locale.ROOT).startsWith("TROP") &&
                (e.first.endsWith(".ESFM",true) || e.first.endsWith(".SFM",true)) }
                .filter { e -> orderedNames.none { it.equals(e.first,true) } }
        var npid=knownNpid.orEmpty()
        var trophies:List<TrophyEntry> = emptyList()
        for(entry in metadata.distinctBy { it.first }.take(12)) {
            if(entry.third !in 1L..(32L*1024L*1024L)) continue
            val blob=read(file.path,entry.second,entry.third.toInt()) ?: continue
            val plainHead=blob.copyOfRange(0,minOf(200,blob.size)).toString(Charsets.UTF_8).trimStart()
            val xml=if(plainHead.startsWith("<?xml") || plainHead.startsWith("<trophy") || plainHead.startsWith("<!--")) {
                knownNpid.orEmpty() to blob
            } else decryptTrophyEsfm(blob,knownNpid)
            if(xml!=null) {
                val parsed=parseTrophyXml(xml.second)
                if(parsed.isNotEmpty()) {
                    npid=xml.first.ifBlank { npid }
                    trophies=parsed
                    if(parsed.any { it.name.isNotBlank() }) break
                }
            }
        }
        if(trophies.isEmpty()) return null
        val icons=readTrpIcons(file,uri,sourceExtension,entries)
        val ordered=trophies.sortedWith(compareBy<TrophyEntry>({ it.id.toIntOrNull() ?: Int.MAX_VALUE },{ it.id }))
        val iconById=ordered.mapIndexedNotNull { index,t -> icons.getOrNull(index)?.let { t.id to it } }.toMap()
        return npid to trophies.map { it.copy(icon=iconById[it.id] ?: it.icon) }
    }

        private fun readTrpIcons(file:DumpForgeFile,uri:Uri,sourceExtension:String,entries:List<Triple<String,Long,Long>>):List<ByteArray> {
        val signature=byteArrayOf(0x89.toByte(),0x50,0x4E,0x47,0x0D,0x0A,0x1A,0x0A)
        fun be32(data:ByteArray,at:Int):Long {
            if(at<0 || at.toLong()+4L>data.size.toLong()) return -1L
            return ((data[at].toLong() and 255) shl 24) or ((data[at+1].toLong() and 255) shl 16) or ((data[at+2].toLong() and 255) shl 8) or (data[at+3].toLong() and 255)
        }
        val icons=ArrayList<Pair<Long,ByteArray>>()
        var totalBytes=0L
        entries.asSequence()
            .filter { it.first.substringAfterLast('/').endsWith(".png",true) && it.third in 33L..(4L*1024L*1024L) }
            .sortedBy { it.second }
            .take(500)
            .forEach { entry ->
                if(totalBytes+entry.third>32L*1024L*1024L) return@forEach
                val bytes=DumpForgeInspector.readRange(this,uri,sourceExtension,file.path,entry.second,entry.third.toInt()) ?: return@forEach
                if(bytes.size!=entry.third.toInt() || bytes.size<33 || !bytes.copyOfRange(0,8).contentEquals(signature)) return@forEach
                if(bytes.copyOfRange(12,16).toString(Charsets.US_ASCII)!="IHDR" || be32(bytes,16)!=240L || be32(bytes,20)!=240L) return@forEach
                var position=8
                var valid=false
                while(position.toLong()+12L<=bytes.size.toLong()) {
                    val chunkLength=be32(bytes,position)
                    if(chunkLength<0L || chunkLength>bytes.size.toLong()-position.toLong()-12L) break
                    val chunkType=bytes.copyOfRange(position+4,position+8).toString(Charsets.US_ASCII)
                    position+=(12L+chunkLength).toInt()
                    if(chunkType=="IEND") { valid=position==bytes.size || bytes.size-position<8; break }
                }
                if(valid) {
                    icons.add(entry.second to bytes)
                    totalBytes+=bytes.size
                }
            }
        return icons.sortedBy { it.first }.map { it.second }
    }

    private fun decryptTrophyEsfm(blob:ByteArray,knownNpid:String?=null):Pair<String,ByteArray>? {
        if(blob.size<32 || blob.size%16!=0) return null
        val trophyKey=byteArrayOf(0x21,0xF4.toByte(),0x1A,0x6B,0xAD.toByte(),0x8A.toByte(),0x1D,0x3E,0xCA.toByte(),0x7A,0xD5.toByte(),0x86.toByte(),0xC1.toByte(),0x01,0xB7.toByte(),0xA9.toByte())
        val keyCipher=Cipher.getInstance("AES/ECB/NoPadding")
        keyCipher.init(Cipher.ENCRYPT_MODE,SecretKeySpec(trophyKey,"AES"))
        val quickCipher=Cipher.getInstance("AES/ECB/NoPadding")
        // PkgViewer resolves the NP Communication ID from npbind.dat / nptitle.dat.
        // Never brute-force 100,000 IDs: if metadata is absent, report trophies as unavailable.
        val validNpid=knownNpid?.takeIf { Regex("^NPWR\\d{5}_\\d{2}$").matches(it) } ?: return null
        val candidates=sequenceOf(validNpid)
        fun unpad(input:ByteArray):ByteArray? {
            if(input.isEmpty()) return null
            val padding=input.last().toInt() and 255
            if(padding !in 1..16 || padding>input.size) return null
            for(i in input.size-padding until input.size) if((input[i].toInt() and 255)!=padding) return null
            return input.copyOfRange(0,input.size-padding)
        }
        fun validXml(bytes:ByteArray):ByteArray? {
            var xml=bytes
            var leading=0
            while(leading<xml.size && xml[leading]==0.toByte()) leading++
            if(leading==16) xml=xml.copyOfRange(16,xml.size)
            val text=xml.copyOfRange(0,minOf(200,xml.size)).toString(Charsets.UTF_8).trimStart()
            if(!(text.startsWith("<?xml") || text.startsWith("<trophy") || text.startsWith("<!--"))) return null
            val printable=xml.count { val c=it.toInt() and 255; c in 32..126 || c==9 || c==10 || c==13 }
            if(printable<xml.size*0.7) return null
            return xml
        }
        for(candidate in candidates) {
            val padded=ByteArray(16)
            candidate.toByteArray(Charsets.US_ASCII).copyInto(padded)
            val derived=keyCipher.doFinal(padded)
            quickCipher.init(Cipher.DECRYPT_MODE,SecretKeySpec(derived,"AES"))

            // Loopayeh format: first 16 bytes are the IV; XML follows after CBC decryption.
            val loopIv=blob.copyOfRange(0,16)
            val loopFirst=quickCipher.doFinal(blob.copyOfRange(16,32))
            val loopCandidate=(loopFirst[0].toInt() xor loopIv[0].toInt()) and 255
            if(loopCandidate==0x3C) {
                val cipher=Cipher.getInstance("AES/CBC/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE,SecretKeySpec(derived,"AES"),IvParameterSpec(loopIv))
                val plain=unpad(cipher.doFinal(blob.copyOfRange(16,blob.size)))
                val xml=plain?.let { validXml(it) }
                if(xml!=null) return candidate to xml
            }

            // PkgViewer / PS4PKGTool variant: the full ESFM is CBC-encrypted with a zero IV
            // and decrypts to a 16-byte zero prefix followed by TROP.SFM XML.
            val first=quickCipher.doFinal(blob.copyOfRange(0,16))
            if(first.all { it==0.toByte() }) {
                val cipher=Cipher.getInstance("AES/CBC/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE,SecretKeySpec(derived,"AES"),IvParameterSpec(ByteArray(16)))
                val plain=unpad(cipher.doFinal(blob))
                val xml=plain?.let { validXml(it) }
                if(xml!=null) return candidate to xml
            }
        }
        return null
    }

        private fun parseTrophyXml(xml:ByteArray):List<TrophyEntry> {
        val result=ArrayList<TrophyEntry>()
        try {
            val parser=Xml.newPullParser()
            parser.setInput(ByteArrayInputStream(xml),"UTF-8")
            var event=parser.eventType
            var id:String?=null
            var type=""
            var hidden=false
            var name=""
            var detail=""
            var capture=""
            val value=StringBuilder()
            while(event!=XmlPullParser.END_DOCUMENT) {
                when(event) {
                    XmlPullParser.START_TAG -> {
                        val tag=parser.name
                        if(tag=="trophy") {
                            id=parser.getAttributeValue(null,"id") ?: "?"
                            type=(parser.getAttributeValue(null,"ttype") ?: "?").uppercase(Locale.ROOT)
                            hidden=(parser.getAttributeValue(null,"hidden") ?: "").equals("yes",true)
                            name=""
                            detail=""
                        } else if(id!=null && (tag=="name" || tag=="detail")) {
                            capture=tag
                            value.setLength(0)
                        }
                    }
                    XmlPullParser.TEXT -> if(capture.isNotEmpty()) value.append(parser.text)
                    XmlPullParser.END_TAG -> {
                        val tag=parser.name
                        if(tag==capture) {
                            if(capture=="name") name=value.toString().trim()
                            if(capture=="detail") detail=value.toString().trim()
                            capture=""
                        }
                        if(tag=="trophy" && id!=null) {
                            val grade=when(type) { "P"->"Platine"; "G"->"Or"; "S"->"Argent"; "B"->"Bronze"; else->type }
                            result.add(TrophyEntry(id,name,detail,grade,hidden,null,type))
                            id=null
                        }
                    }
                }
                event=parser.next()
            }
        } catch (_:Exception) {}
        return result
    }

    private fun readUcpTrophies(file:DumpForgeFile,uri:Uri,sourceExtension:String):Pair<String,List<TrophyEntry>>? {
        fun read(offset:Long,length:Int)=DumpForgeInspector.readRange(this,uri,sourceExtension,file.path,offset,length)
        fun be32(b:ByteArray,p:Int):Long {
            if(p<0 || p+4>b.size) return -1L
            return ((b[p].toLong() and 255) shl 24) or ((b[p+1].toLong() and 255) shl 16) or ((b[p+2].toLong() and 255) shl 8) or (b[p+3].toLong() and 255)
        }
        fun be64(b:ByteArray,p:Int):Long {
            if(p<0 || p+8>b.size) return -1L
            var value=0L
            for(i in 0 until 8) { if(value>(Long.MAX_VALUE ushr 8)) return -1L; value=(value shl 8) or (b[p+i].toLong() and 255) }
            return value
        }
        val header=read(0,0x60) ?: return null
        if(header.size<0x60 || !header.copyOfRange(0,4).contentEquals(byteArrayOf(0xB2.toByte(),0x28,0xC6.toByte(),0x0A))) return null
        val version=be32(header,4)
        val declared=be64(header,8)
        val count=be32(header,16)
        val entrySize=be32(header,20)
        if(version!=1L || declared!=file.size || count<1L || count>100000L || entrySize<48L || entrySize>4096L) return null
        val tableBytes=count*entrySize
        if(tableBytes>4L*1024L*1024L || 0x60L+tableBytes>file.size) return null
        val table=read(0x60L,tableBytes.toInt()) ?: return null
        val entries=LinkedHashMap<String,Pair<Long,Long>>()
        var previousEnd=0x60L+tableBytes
        for(i in 0 until count.toInt()) {
            val at=i*entrySize.toInt()
            val raw=table.copyOfRange(at,at+entrySize.toInt())
            val name=raw.copyOfRange(0,32).toString(Charsets.UTF_8).substringBefore('\u0000')
            val offset=be64(raw,32)
            val size=be64(raw,40)
            if(name.isBlank() || offset<previousEnd || size<0 || offset>file.size || size>file.size-offset) return null
            entries[name]=offset to size
            previousEnd=offset+size
        }
        fun entryBytes(name:String,max:Int=2*1024*1024):ByteArray? {
            val range=entries[name] ?: return null
            if(range.second>max || range.second>Int.MAX_VALUE) return null
            return read(range.first,range.second.toInt())
        }
        val configBytes=entryBytes("tropconf.json") ?: return null
        val config=try { JSONObject(configBytes.toString(Charsets.UTF_8)) } catch (_:Exception) { return null }
        val languages=config.optJSONArray("languages")?.let { arr -> (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() } }.orEmpty()
        val preferred=config.optString("defaultLanguage")
        fun hasLanguage(language:String)=language.isNotBlank() && entries.containsKey("tropmeta_"+language+".json")
        val language=when { hasLanguage(preferred)->preferred; hasLanguage("en-US")->"en-US"; else->languages.firstOrNull(::hasLanguage).orEmpty() }
        if(language.isBlank()) return null
        val metaBytes=entryBytes("tropmeta_"+language+".json") ?: return null
        val meta=try { JSONObject(metaBytes.toString(Charsets.UTF_8)) } catch (_:Exception) { return null }
        val localized=HashMap<String,Pair<String,String>>()
        val trophyMetadata=meta.optJSONObject("metadata")?.optJSONArray("trophyMetadata")
        if(trophyMetadata!=null) for(i in 0 until trophyMetadata.length()) {
            val item=trophyMetadata.optJSONObject(i) ?: continue
            val id=item.opt("id")?.toString() ?: continue
            localized[id]=item.optString("name") to item.optString("detail")
        }
        val defs=config.optJSONArray("trophies") ?: return null
        if(defs.length()>500) return null
        val npid=config.optString("trophyNpCommId").takeUnless { it=="null" }.orEmpty()
        val result=ArrayList<TrophyEntry>()
        var iconBytesTotal=0L
        var iconCount=0
        val pngSignature=byteArrayOf(0x89.toByte(),0x50,0x4E,0x47,0x0D,0x0A,0x1A,0x0A)
        for(i in 0 until defs.length()) {
            val def=defs.optJSONObject(i) ?: continue
            val id=def.opt("id")?.toString() ?: continue
            val text=localized[id] ?: ("" to "")
            val iconRange=entries["trop"+id+".png"]
            var icon:ByteArray?=null
            if(iconRange!=null && iconCount<500 && iconRange.second in 33L..(1024L*1024L) &&
                iconBytesTotal<=32L*1024L*1024L-iconRange.second) {
                val candidate=read(iconRange.first,iconRange.second.toInt())
                if(candidate!=null && candidate.size==iconRange.second.toInt() && candidate.size>=24 &&
                    candidate.copyOfRange(0,8).contentEquals(pngSignature) &&
                    candidate.copyOfRange(12,16).toString(Charsets.US_ASCII)=="IHDR") {
                    val width=ByteBuffer.wrap(candidate,16,4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
                    val height=ByteBuffer.wrap(candidate,20,4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
                    if(width in 1L..1024L && height in 1L..1024L) {
                        icon=candidate
                        iconBytesTotal+=candidate.size
                        iconCount++
                    }
                }
            }
            val grade=when(def.optString("grade").uppercase(Locale.ROOT)) { "P"->"Platine"; "G"->"Or"; "S"->"Argent"; "B"->"Bronze"; else->def.optString("grade","Inconnu") }
            result.add(TrophyEntry(id,text.first,text.second,grade,def.optBoolean("hidden",false),icon))
        }
        return npid to result
    }

    private fun decodeTrophyIcon(icon:ByteArray):android.graphics.Bitmap? {
        if(icon.size !in 24..(1024*1024)) return null
        val signature=byteArrayOf(0x89.toByte(),0x50,0x4E,0x47,0x0D,0x0A,0x1A,0x0A)
        if(!icon.copyOfRange(0,8).contentEquals(signature) ||
            icon.copyOfRange(12,16).toString(Charsets.US_ASCII)!="IHDR") return null
        val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
        if(BitmapFactory.decodeByteArray(icon,0,icon.size,bounds)==null &&
            (bounds.outWidth<=0 || bounds.outHeight<=0)) return null
        if(bounds.outWidth !in 1..1024 || bounds.outHeight !in 1..1024) return null
        val options=BitmapFactory.Options().apply {
            inSampleSize=when {
                bounds.outWidth>512 || bounds.outHeight>512 -> 4
                bounds.outWidth>256 || bounds.outHeight>256 -> 2
                else -> 1
            }
            inPreferredConfig=Bitmap.Config.RGB_565
        }
        return try { BitmapFactory.decodeByteArray(icon,0,icon.size,options) }
            catch (_:OutOfMemoryError) { null }
            catch (_:Exception) { null }
    }

    private fun inferUcpGrade(icon:ByteArray?,trophyId:String):String {
        if(trophyId=="0" || trophyId=="0000") return "Platine"
        if(icon==null) return "Inconnu"
        val bitmap=try { BitmapFactory.decodeByteArray(icon,0,icon.size) } catch (_:Exception) { null } ?: return "Inconnu"
        try {
            if(bitmap.width<64 || bitmap.height<64) return "Inconnu"
            fun median(values:List<Float>):Float {
                if(values.isEmpty()) return 0f
                val sorted=values.sorted()
                val middle=sorted.size/2
                return if(sorted.size%2==0) (sorted[middle-1]+sorted[middle])/2f else sorted[middle]
            }
            var bestSaturation=0f
            var bestHue=0f
            var bestGray=0f
            var radius=0.30
            while(radius<=0.485) {
                val saturations=ArrayList<Float>()
                val hues=ArrayList<Float>()
                val values=ArrayList<Float>()
                var angle=0
                while(angle<360) {
                    val radians=Math.toRadians(angle.toDouble())
                    val x=(bitmap.width/2.0+radius*bitmap.width*kotlin.math.cos(radians)).toInt()
                    val y=(bitmap.height/2.0+radius*bitmap.width*kotlin.math.sin(radians)).toInt()
                    if(x in 0 until bitmap.width && y in 0 until bitmap.height) {
                        val hsv=FloatArray(3)
                        Color.colorToHSV(bitmap.getPixel(x,y),hsv)
                        hues.add(hsv[0])
                        saturations.add(hsv[1])
                        values.add(hsv[2])
                    }
                    angle+=15
                }
                if(saturations.isNotEmpty()) {
                    val sat=median(saturations)
                    val hue=median(hues)
                    val value=median(values)
                    if(sat>bestSaturation) { bestSaturation=sat; bestHue=hue }
                    if(sat<0.25f && value>bestGray) bestGray=value
                }
                radius+=0.02
            }
            return when {
                bestSaturation>0.30f && bestHue in 32f..55f -> "Or"
                bestGray>0.45f -> "Argent"
                bestSaturation>0.30f && (bestHue<=25f || bestHue>=340f) -> "Bronze"
                else -> "Inconnu"
            }
        } finally { bitmap.recycle() }
    }

    private fun readUcpTrophiesLoopayeh(file:DumpForgeFile,uri:Uri,sourceExtension:String):Pair<String,List<TrophyEntry>>? {
        fun read(offset:Long,length:Int)=DumpForgeInspector.readRange(this,uri,sourceExtension,file.path,offset,length)
        fun be32(b:ByteArray,p:Int):Long {
            if(p<0 || p+4>b.size) return -1L
            return ((b[p].toLong() and 255) shl 24) or ((b[p+1].toLong() and 255) shl 16) or ((b[p+2].toLong() and 255) shl 8) or (b[p+3].toLong() and 255)
        }
        val header=read(0,0x40) ?: return null
        if(header.size<0x40 || !header.copyOfRange(0,4).contentEquals(byteArrayOf(0xB2.toByte(),0x28,0xC6.toByte(),0x0A))) return null
        val tableLength=minOf((file.size-0x40L).coerceAtLeast(0L),64L*10000L).toInt()
        if(tableLength<64) return null
        val table=read(0x40L,tableLength) ?: return null
        val entries=LinkedHashMap<String,Pair<Long,Long>>()
        var i=0
        while(i+64<=table.size && entries.size<10000) {
            val at=i
            val name=table.copyOfRange(at+32,at+64).toString(Charsets.US_ASCII).substringBefore('\u0000')
            if(name.isBlank() || name.any { it.code !in 32..126 }) break
            val offset=be32(table,at+4)
            val size=be32(table,at+12)
            if(offset<0 || size<0 || offset>file.size || size>file.size-offset) break
            if(size>0) entries[name]=offset to size
            else if(offset!=0L) break
            i+=64
        }
        if(entries.isEmpty()) return null
        val metaNames=entries.keys.filter { it.startsWith("tropmeta_",true) && it.endsWith(".json",true) }.sorted()
        val picked=listOf("tropmeta_en-US.json","tropmeta_en-GB.json").firstOrNull { entries.containsKey(it) }
            ?: metaNames.firstOrNull() ?: return null
        val range=entries[picked] ?: return null
        if(range.second !in 1L..(2L*1024L*1024L)) return null
        val bytes=read(range.first,range.second.toInt()) ?: return null
        val root=try { JSONObject(bytes.toString(Charsets.UTF_8)) } catch (_:Exception) { return null }
        val npid=root.optString("trophyNpCommId").takeUnless { it=="null" }.orEmpty()
        val trophyMetadata=root.optJSONObject("metadata")?.optJSONArray("trophyMetadata") ?: return null
        if(trophyMetadata.length()>500) return null
        val result=ArrayList<TrophyEntry>()
        var iconBytesTotal=0L
        var iconCount=0
        val pngSignature=byteArrayOf(0x89.toByte(),0x50,0x4E,0x47,0x0D,0x0A,0x1A,0x0A)
        for(index in 0 until trophyMetadata.length()) {
            val item=trophyMetadata.optJSONObject(index) ?: continue
            val id=item.opt("id")?.toString() ?: continue
            val iconRange=entries["trop"+id+".png"]
            var icon:ByteArray?=null
            if(iconRange!=null && iconCount<500 && iconRange.second in 33L..(1024L*1024L) &&
                iconBytesTotal<=32L*1024L*1024L-iconRange.second) {
                val candidate=read(iconRange.first,iconRange.second.toInt())
                if(candidate!=null && candidate.size==iconRange.second.toInt() && candidate.size>=24 &&
                    candidate.copyOfRange(0,8).contentEquals(pngSignature) &&
                    candidate.copyOfRange(12,16).toString(Charsets.US_ASCII)=="IHDR") {
                    val width=ByteBuffer.wrap(candidate,16,4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
                    val height=ByteBuffer.wrap(candidate,20,4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
                    if(width in 1L..1024L && height in 1L..1024L) {
                        icon=candidate
                        iconBytesTotal+=candidate.size
                        iconCount++
                    }
                }
            }
            result.add(TrophyEntry(id,item.optString("name"),item.optString("detail"),inferUcpGrade(icon,id),false,icon))
        }
        return if(result.isEmpty()) null else npid to result
    }

    private fun readExecutableSummary(file:DumpForgeFile,uri:Uri,sourceExtension:String,sourceExecutables:List<DumpForgeFile>):String {
        val length=minOf(file.size,4L*1024L*1024L).toInt()
        val bytes=DumpForgeInspector.readRange(this,uri,sourceExtension,file.path,0L,length) ?: return "Lecture de eboot.bin impossible."
        if(bytes.size<4) return "eboot.bin est trop petit pour contenir un en-tête ELF."
        val buffer=ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        fun u16(at:Int)=if(at>=0 && at.toLong()+2L<=bytes.size) buffer.getShort(at).toInt() and 0xffff else -1
        fun u32(at:Int)=if(at>=0 && at.toLong()+4L<=bytes.size) buffer.getInt(at).toLong() and 0xffffffffL else -1L
        fun u64(at:Int)=if(at>=0 && at.toLong()+8L<=bytes.size) buffer.getLong(at) else -1L
        fun findElf():Int {
            for(i in 0..bytes.size-4) if(bytes[i]==0x7f.toByte() && bytes[i+1]==0x45.toByte() && bytes[i+2]==0x4c.toByte() && bytes[i+3]==0x46.toByte()) return i
            return -1
        }
        val magic=u32(0)
        val isSelf=magic==0xEEF51454L || magic==0x1D3D154FL
        val segmentCount=if(isSelf) u16(0x18) else -1
        var elfOffset=-1
        if(isSelf && segmentCount in 1..512) {
            val candidate=0x20L+segmentCount.toLong()*0x20L
            if(candidate<=bytes.size-64L) {
                val at=candidate.toInt()
                if(bytes[at]==0x7f.toByte() && bytes[at+1]==0x45.toByte() && bytes[at+2]==0x4c.toByte() && bytes[at+3]==0x46.toByte()) elfOffset=at
            }
        }
        if(elfOffset<0) elfOffset=findElf()
        if(elfOffset<0 || elfOffset.toLong()+16L>bytes.size) return buildString {
            append("SELF : ").append(isSelf).append("\nAucun en-tête ELF lisible dans les 4 premiers Mio.")
            if(isSelf) append("\nLe SELF peut être chiffré ou son ELF se trouve au-delà de la fenêtre de lecture.")
        }
        val elf=elfOffset
        val elfClass=bytes[elf+4].toInt() and 255
        val endian=bytes[elf+5].toInt() and 255
        if(endian!=1) return "Seuls les ELF little-endian sont pris en charge."
        if(elfClass !in 1..2) return "Classe ELF inconnue : $elfClass."
        val is64=elfClass==2
        val headerSize=if(is64) 64 else 52
        if(elf.toLong()+headerSize>bytes.size) return "En-tête ELF tronqué."
        val phoff=if(is64) u64(elf+0x20) else u32(elf+0x1c)
        val shoff=if(is64) u64(elf+0x28) else u32(elf+0x20)
        val phentsize=u16(elf+if(is64) 0x36 else 0x2a)
        val phnum=u16(elf+if(is64) 0x38 else 0x2c)
        val shentsize=u16(elf+if(is64) 0x3a else 0x2e)
        val shnum=u16(elf+if(is64) 0x3c else 0x30)
        val minimumPhSize=if(is64) 56 else 32
        val out=StringBuilder("PS5 EXECUTABLE / SELF\n")
        out.append("Fichier : ").append(file.path).append("\nTaille : ").append(humanSize(file.size))
            .append("\nFormat : ").append(if(isSelf) "SELF" else "ELF").append("\n")
        if(isSelf) {
            out.append("SELF magic : 0x").append(magic.toString(16).uppercase(Locale.ROOT))
                .append("\nVersion : ").append(bytes[4].toInt() and 255)
                .append("\nProgram type : 0x").append(u32(8).toString(16).uppercase(Locale.ROOT))
                .append("\nEn-tête SELF : ").append(u16(0x0c)).append(" octets")
                .append("\nMétadonnées SELF : ").append(u16(0x0e)).append(" octets")
                .append("\nSegments SELF : ").append(segmentCount)
                .append("\nTaille déclarée : ").append(u64(0x10)).append(" octets\n")
        }
        out.append("\nELF\nClasse : ").append(if(is64) "64 bits" else "32 bits")
            .append("\nEndianness : Little-endian\nType : 0x")
            .append(u16(elf+16).toString(16).uppercase(Locale.ROOT))
            .append("\nMachine : 0x").append(u16(elf+18).toString(16).uppercase(Locale.ROOT))
            .append("\nPoint d’entrée : 0x")
            .append((if(is64) u64(elf+24) else u32(elf+24)).toString(16).uppercase(Locale.ROOT))
            .append("\nOffset des Program Headers : 0x").append(phoff.toString(16).uppercase(Locale.ROOT))
            .append("\nProgram Headers : ").append(phnum)
            .append("\nOffset des Section Headers : 0x").append(shoff.toString(16).uppercase(Locale.ROOT))
            .append("\nSection Headers : ").append(shnum)
        if(phoff>=0L && phentsize>=minimumPhSize && phnum>0) {
            val tableLength=phentsize.toLong()*phnum.toLong()
            val tableEnd=if(phoff<=Long.MAX_VALUE-tableLength) phoff+tableLength else -1L
            if(tableEnd>=phoff && phoff<=Int.MAX_VALUE && tableEnd<=bytes.size.toLong()-elf.toLong()) {
                out.append("\n\nPROGRAM HEADERS")
                val shown=minOf(phnum,128)
                for(i in 0 until shown) {
                    val at=elf+phoff.toInt()+i*phentsize
                    val type=u32(at)
                    val flags=if(is64) u32(at+4) else u32(at+24)
                    val offset=if(is64) u64(at+8) else u32(at+4)
                    val fileSize=if(is64) u64(at+32) else u32(at+16)
                    out.append("\n• #").append(i).append(" type=0x").append(type.toString(16))
                        .append(" flags=0x").append(flags.toString(16))
                        .append(" offset=0x").append(offset.toString(16))
                        .append(" taille=").append(fileSize)
                }
                if(phnum>shown) out.append("\n… ").append(phnum-shown).append(" entrée(s) supplémentaires non affichées.")
            } else out.append("\n\nProgram headers : table tronquée, invalide ou hors de la fenêtre de lecture de 4 Mio.")
        } else if(phnum>0) out.append("\n\nProgram headers : taille d’entrée invalide.")
        val modules=sourceExecutables.filter { it.path.endsWith(".prx",true) || it.path.endsWith(".sprx",true) }
        if(modules.isNotEmpty()) {
            out.append("\n\nMODULES PRX / SPRX")
            modules.take(200).forEach { out.append("\n• ").append(it.path).append(" — ").append(humanSize(it.size)) }
            if(modules.size>200) out.append("\n… ").append(modules.size-200).append(" module(s) supplémentaires.")
        }
        return out.toString()
    }

    private fun showExecutables() {
        val uri=selectedUri ?: return
        val sourceExtension=selectedExtension
        val generation=inspectionGeneration
        val executableFiles=indexedExecutables.toList()
        val eboot=executableFiles.firstOrNull { it.path.substringAfterLast('/').equals("eboot.bin",true) }
        if(eboot==null) { showCategoryFiles("Exécutables",executableFiles); return }
        val loading=styledLoading("Exécutable PS5","Analyse de eboot.bin…")
        worker.execute {
            val content=try { readExecutableSummary(eboot,uri,sourceExtension,executableFiles) } catch (_:Exception) { "Analyse de l'exécutable impossible : structure invalide ou lecture interrompue." }
            runOnUiThread { loading.dismiss(); if(!isFinishing && !isDestroyed && generation==inspectionGeneration) showTextPreview("Exécutable PS5",content) }
        }
    }

    private fun readUdsSummary(file:DumpForgeFile,uri:Uri,sourceExtension:String):String? {
        fun read(offset:Long,length:Int)=DumpForgeInspector.readRange(this,uri,sourceExtension,file.path,offset,length)
        fun be32(b:ByteArray,p:Int):Long {
            if(p<0 || p+4>b.size) return -1L
            return ((b[p].toLong() and 255) shl 24) or ((b[p+1].toLong() and 255) shl 16) or ((b[p+2].toLong() and 255) shl 8) or (b[p+3].toLong() and 255)
        }
        fun be64(b:ByteArray,p:Int):Long {
            if(p<0 || p+8>b.size) return -1L
            var v=0L; for(i in 0 until 8) { if(v>(Long.MAX_VALUE ushr 8)) return -1L; v=(v shl 8) or (b[p+i].toLong() and 255) }; return v
        }
        val header=read(0,0x60) ?: return null
        if(header.size<0x60 || !header.copyOfRange(0,4).contentEquals(byteArrayOf(0xB2.toByte(),0x28,0xC6.toByte(),0x0A))) return null
        val version=be32(header,4); val declared=be64(header,8); val count=be32(header,16); val entrySize=be32(header,20)
        if(version!=1L || declared!=file.size || count<1L || count>100000L || entrySize<48L || entrySize>4096L) return null
        val tableBytes=count*entrySize
        if(tableBytes>4L*1024L*1024L || 0x60L+tableBytes>file.size) return null
        val table=read(0x60L,tableBytes.toInt()) ?: return null
        val entries=HashMap<String,Pair<Long,Long>>()
        var previousEnd=0x60L+tableBytes
        for(i in 0 until count.toInt()) {
            val at=i*entrySize.toInt(); val row=table.copyOfRange(at,at+entrySize.toInt())
            val name=row.copyOfRange(0,32).toString(Charsets.UTF_8).substringBefore('\u0000')
            val offset=be64(row,32); val size=be64(row,40)
            if(name.isBlank() || offset<previousEnd || size<0 || offset>file.size || size>file.size-offset) return null
            entries[name]=offset to size; previousEnd=offset+size
        }
        fun json(name:String):JSONObject? {
            val range=entries[name] ?: return null
            if(range.second !in 1..(2L*1024L*1024L)) return null
            val bytes=read(range.first,range.second.toInt()) ?: return null
            return try { JSONObject(bytes.toString(Charsets.UTF_8)) } catch (_:Exception) { null }
        }
        val enums=json("enum_definition.json") ?: return null
        val events=json("events_definition.json") ?: return null
        val stats=json("stats_definition.json") ?: return null
        val rules=json("stats_extraction.json") ?: return null
        val npid=stats.optString("npCommunicationId").ifBlank { enums.optString("npCommunicationId") }
        val eventArray=events.optJSONArray("events")
        val statArray=stats.optJSONArray("statDefinitionArray")
        val enumArray=enums.optJSONArray("enumArray")
        val ruleArray=rules.optJSONArray("statsExtractionRuleArray")
        val out=StringBuilder("PS5 ACTIVITIES / UDS\n")
        if(npid.isNotBlank()) out.append("NP Communication ID : ").append(npid).append("\n")
        out.append("Groupes enum : ").append(enumArray?.length() ?: 0).append("\n")
        out.append("Événements : ").append(eventArray?.length() ?: 0).append("\n")
        out.append("Statistiques : ").append(statArray?.length() ?: 0).append("\n")
        out.append("Règles d’extraction : ").append(ruleArray?.length() ?: 0).append("\n\n")
        if(eventArray!=null) { out.append("ÉVÉNEMENTS\n"); for(i in 0 until minOf(eventArray.length(),150)) { val item=eventArray.optJSONObject(i) ?: continue; val name=item.optString("eventName"); val type=item.optString("eventType"); val props=item.optJSONArray("properties"); out.append("• ").append(name).append(" — ").append(type).append(" — ").append(props?.length() ?: 0).append(" propriété(s)\n") } }
        if(statArray!=null) { out.append("\nSTATISTIQUES\n"); for(i in 0 until minOf(statArray.length(),150)) { val item=statArray.optJSONObject(i) ?: continue; out.append("• #").append(item.opt("statId")?.toString() ?: "?").append(" ").append(item.optString("statName")).append(" — ").append(item.optString("dataType")).append(" / ").append(item.optString("aggregation")).append("\n") } }
        if(ruleArray!=null) { out.append("\nRÈGLES\n"); for(i in 0 until minOf(ruleArray.length(),100)) { val item=ruleArray.optJSONObject(i) ?: continue; val condition=item.optJSONObject("condition"); val action=item.optJSONObject("action"); out.append("• #").append(item.opt("ruleId")?.toString() ?: "?").append(" ").append(condition?.optString("eventName").orEmpty()).append(" → ").append(action?.optJSONObject("output")?.optString("statName").orEmpty()).append("\n") } }
        return out.toString()
    }

    private fun showActivities() {
        val uri=selectedUri ?: return
        val sourceExtension=selectedExtension
        val generation=inspectionGeneration
        val activityFiles=indexedActivities.toList()
        val uds=activityFiles.firstOrNull { it.path.endsWith("uds00.ucp",true) }
        if(uds==null) { showCategoryFiles("Activités",activityFiles); return }
        val loading=styledLoading("Activités PS5","Lecture des données UDS…")
        worker.execute {
            val content=try { readUdsSummary(uds,uri,sourceExtension) } catch (_:Exception) { null }
            runOnUiThread {
                loading.dismiss()
                if(isFinishing || isDestroyed || generation!=inspectionGeneration) return@runOnUiThread
                if(content==null) { Toast.makeText(this,localizedInspectorText("Les données Activities UDS n’ont pas pu être décodées."),Toast.LENGTH_LONG).show(); showCategoryFiles("Activités",activityFiles) }
                else showTextPreview("Activités PS5",content)
            }
        }
    }
    private fun showTrophies() {
        val uri=selectedUri ?: return
        val sourceExtension=selectedExtension
        val generation=inspectionGeneration
        val trophyFiles=indexedTrophies.toList()
        val sourceFiles=inspection?.files.orEmpty().toList()
        val packs=trophyFiles.filter { it.path.endsWith(".ucp",true) || it.path.endsWith(".trp",true) }
        if(packs.isEmpty()) { showCategoryFiles("Trophées",trophyFiles); return }
        val loading=styledLoading("Trophées","Lecture et décryptage des trophées…")
        worker.execute {
            val parsed=try {
                packs.firstNotNullOfOrNull { file ->
                    if(file.path.endsWith(".ucp",true)) readUcpTrophies(file,uri,sourceExtension) ?: readUcpTrophiesLoopayeh(file,uri,sourceExtension) else readTrpTrophies(file,uri,sourceExtension,sourceFiles)
                }
            } catch (_:Exception) { null }
            runOnUiThread {
                loading.dismiss()
                if(isFinishing || isDestroyed || generation!=inspectionGeneration) return@runOnUiThread
                if(parsed==null) { Toast.makeText(this,localizedInspectorText("Aucun pack de trophées décodable dans ce package."),Toast.LENGTH_LONG).show(); showCategoryFiles("Trophées",trophyFiles); return@runOnUiThread }
                val (npid,entries)=parsed
                if(entries.isEmpty()) { Toast.makeText(this,localizedInspectorText("Aucun trophée défini dans ce package."),Toast.LENGTH_LONG).show(); return@runOnUiThread }
                val title="Trophées • "+npid.ifBlank { entries.size.toString()+" trouvés" }
                val labels=entries.map { "🏆 "+it.id+" • "+it.name.ifBlank { "Sans nom" }+" • "+it.grade+if(it.hidden) " • Caché" else "" }
                showStyledChoices(title,labels) { which ->
                    val trophy=entries[which]
                    val details=buildString {
                        append("ID : ").append(trophy.id).append("\nGrade : ").append(trophy.grade)
                        if(trophy.type.isNotBlank()) append("\nType : ").append(trophy.type)
                        if(trophy.hidden) append("\nTrophée caché")
                        if(trophy.detail.isNotBlank()) append("\n\n").append(trophy.detail)
                    }
                    showStyledText(trophy.name.ifBlank { "Trophée "+trophy.id },details,true)
                }
            }
        }
    }

    private fun showCategoryFiles(title:String, files:List<DumpForgeFile>) {
        val sourceUri=selectedUri ?: return
        val sourceExtension=selectedExtension
        val generation=inspectionGeneration
        val snapshot=files.toList()
        if(snapshot.isEmpty()) {
            Toast.makeText(this,localizedInspectorText("Aucun fichier ")+localizedInspectorText(title)+" "+localizedInspectorText("détecté dans l’index du package."),Toast.LENGTH_LONG).show()
            return
        }
        val ordered=snapshot.sortedBy { it.path.lowercase(Locale.ROOT) }
        val labels=ordered.map { it.path.substringAfterLast('/')+"  •  "+humanSize(it.size) }
        showStyledChoices(title+" • "+ordered.size+" fichier(s)",labels) { which ->
            if(generation==inspectionGeneration) previewFile(ordered[which].path,ordered[which].size,sourceUri,sourceExtension,generation)
        }
    }

    private fun showPackageInformation() {
        metadata.visibility=View.VISIBLE
    }

    // Même taille, coins arrondis et lueur animée que ConverterActivity.startCoverGlow().
    private fun applyPackageCover(bitmap:Bitmap) {
        coverImage.setImageBitmap(bitmap)
        coverFrame.visibility=View.VISIBLE
        coverGlowAnimator?.cancel()
        val base=Color.parseColor(themeColors().border)
        coverGlowAnimator=ValueAnimator.ofArgb(base,Color.WHITE).apply {
            duration=950L
            repeatCount=ValueAnimator.INFINITE
            repeatMode=ValueAnimator.REVERSE
            addUpdateListener { animator ->
                val color=animator.animatedValue as Int
                (coverFrame.background as? GradientDrawable)?.setStroke(dp(2),color)
                coverFrame.invalidate()
            }
            start()
        }
    }

    private fun showArtwork() {
        val data=inspection?.coverDataUrl.orEmpty()
        val encoded=data.substringAfter(',',"")
        val bitmap=if(encoded.isNotBlank()) runCatching {
            val bytes=Base64.decode(encoded,Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes,0,bytes.size)
        }.getOrNull() else null
        if(bitmap!=null) {
            applyPackageCover(bitmap)
            return
        }
        val artwork=inspection?.files.orEmpty().firstOrNull {
            it.path.substringAfterLast('/').equals("icon0.png",true) || it.path.substringAfterLast('/').equals("pic0.png",true)
        }
        if(artwork==null) {
            Toast.makeText(this,localizedInspectorText("Aucune jaquette reconnue dans ce package."),Toast.LENGTH_SHORT).show()
            return
        }
        val uri=selectedUri ?: return
        val ext=selectedExtension
        val generation=inspectionGeneration
        worker.execute {
            val bytes=runCatching { DumpForgeInspector.readRange(this,uri,ext,artwork.path,0L,minOf(artwork.size,8L*1024L*1024L).toInt()) }.getOrNull()
            val decoded=bytes?.let { BitmapFactory.decodeByteArray(it,0,it.size) }
            runOnUiThread {
                if(generation!=inspectionGeneration) return@runOnUiThread
                if(decoded==null) Toast.makeText(this,localizedInspectorText("Jaquette illisible."),Toast.LENGTH_SHORT).show()
                else {
                    applyPackageCover(decoded)
                }
            }
        }
    }

        private fun requestMetadataReport() {
        val data=inspection
        if(data==null) {
            Toast.makeText(this,localizedInspectorText("Sélectionne d'abord un package."),Toast.LENGTH_SHORT).show()
            return
        }
        val report=buildString {
            append("PS PKG FREEDOM HUB — PKG INSPECTOR\n")
            append("RAPPORT D'INSPECTION\n")
            append("========================================\n\n")
            append("TYPE : ").append(data.kind).append('\n')
            append("PLATEFORME : ").append(data.platform).append('\n')
            append("JEU : ").append(data.title.ifBlank { "—" }).append('\n')
            append("TITLE ID : ").append(data.titleId.ifBlank { "—" }).append('\n')
            append("CONTENT ID : ").append(data.contentId.ifBlank { "—" }).append('\n')
            append("RÉGION : ").append(data.region).append('\n')
            append("VERSION : ").append(data.version.ifBlank { "—" }).append('\n')
            append("FIRMWARE : ").append(data.firmware.ifBlank { "—" }).append('\n')
            append("SDK : ").append(data.sdk.ifBlank { "—" }).append('\n')
            append("TAILLE DES DONNÉES : ").append(humanSize(data.totalBytes)).append('\n')
            if(data.sourceBytes>0) append("TAILLE DU CONTENEUR : ").append(humanSize(data.sourceBytes)).append('\n')
            if(data.ps4Kind.isNotBlank()) append("TYPE PS4 : ").append(data.ps4Kind).append('\n')
            if(data.entitlementKey.isNotBlank()) append("ENTITLEMENT KEY : ").append(data.entitlementKey).append('\n')
            if(data.applicationCategoryType.isNotBlank()) append("CATÉGORIE : ").append(data.applicationCategoryType).append('\n')
            if(data.masterVersion.isNotBlank()) append("MASTER VERSION : ").append(data.masterVersion).append('\n')
            if(data.conceptId.isNotBlank()) append("CONCEPT ID : ").append(data.conceptId).append('\n')
            if(data.applicationDrmType.isNotBlank()) append("DRM : ").append(data.applicationDrmType).append('\n')
            append("\nDÉTAILS\n----------------------------------------\n")
            if(data.details.isEmpty()) append("Aucun détail supplémentaire.\n")
            else data.details.forEach { append("• ").append(it).append('\n') }
            append("\nAVERTISSEMENTS\n----------------------------------------\n")
            if(data.findings.isEmpty()) append("Aucun avertissement signalé.\n")
            else data.findings.forEach { append("• ").append(it).append('\n') }
            append("\nARBORESCENCE DES FICHIERS (").append(data.files.size).append(")\n")
            append("----------------------------------------\n")
            data.files.sortedBy { it.path.lowercase(Locale.ROOT) }.forEach { file ->
                append(file.path).append("  |  ").append(file.size).append(" octets").append('\n')
            }
            append("\nRapport généré par Pkg Inspector.\n")
            append("Aucun fichier du package n'a été extrait pour créer ce rapport.\n")
        }
        pendingReport=report
        val safeId=data.titleId.ifBlank { data.contentId }.replace(Regex("[^A-Za-z0-9._-]"),"_").ifBlank { "package" }
        val intent=Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type="text/plain"
            putExtra(Intent.EXTRA_TITLE,safeId+"_inspection.txt")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        try { startActivityForResult(intent,reportRequestCode) }
        catch (_:Exception) {
            pendingReport=null
            Toast.makeText(this,localizedInspectorText("Impossible d'ouvrir le sélecteur d'enregistrement."),Toast.LENGTH_LONG).show()
        }
    }

    private fun saveMetadataReport(destination:Uri,report:String) {
        worker.execute {
            val error=try {
                contentResolver.openOutputStream(destination,"w")?.use { it.write(report.toByteArray(Charsets.UTF_8)) }
                    ?: throw java.io.IOException("Ouverture du fichier de destination impossible.")
                null
            } catch(e:Exception) { e.message ?: "Erreur d'écriture." }
            runOnUiThread {
                if(isFinishing || isDestroyed) return@runOnUiThread
                if(error==null) Toast.makeText(this,localizedInspectorText("Rapport exporté."),Toast.LENGTH_SHORT).show()
                else Toast.makeText(this,localizedInspectorText("Échec de l'export : $error"),Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showPackageParameters() {
        val sourceUri=selectedUri ?: return
        val sourceExtension=selectedExtension
        val generation=inspectionGeneration
        val files=inspection?.files.orEmpty().toList()
        val candidates=files.filter { file ->
            val name=file.path.substringAfterLast('/').lowercase(Locale.ROOT)
            name=="param.sfo" || name=="param.json"
        }.sortedWith(compareBy<DumpForgeFile>(
            { if(it.path.lowercase(Locale.ROOT).contains("sce_sys/")) 0 else 1 },
            { if(it.path.endsWith("param.sfo",true)) 0 else 1 },
            { it.path.count { ch -> ch=='/' } }
        ))
        if(candidates.isEmpty()) {
            Toast.makeText(this,localizedInspectorText("Aucun PARAM.SFO ou param.json trouvé dans ce package."),Toast.LENGTH_LONG).show()
            return
        }
        if(candidates.size==1) {
            val file=candidates.first()
            previewFile(file.path,file.size,sourceUri,sourceExtension,generation)
            return
        }
        val labels=candidates.map { file -> file.path.substringAfterLast('/')+"  •  "+file.path }
        showStyledChoices(localizedInspectorText("Paramètres du jeu"),labels) { which ->
            val file=candidates[which]
            if(generation==inspectionGeneration) previewFile(file.path,file.size,sourceUri,sourceExtension,generation)
        }
    }

    private fun previewFile(path:String,fileSize:Long,sourceUri:Uri?=selectedUri,sourceExtension:String=selectedExtension,generation:Int=inspectionGeneration) {
        val uri=sourceUri ?: return
        val ext=path.substringAfterLast('.',"").lowercase(Locale.ROOT)
        val image=ext in setOf("png","jpg","jpeg","webp","bmp")
        val isJson=ext=="json"
        val textFile=ext in setOf("txt","xml","ini","cfg","log","md","yml","yaml")
        val isSfo=path.substringAfterLast('/').equals("param.sfo",true)
        if(textFile) { showTextFileViewer(path,fileSize,uri,sourceExtension,generation); return }
        val limit=if(image) 4*1024*1024 else if(isJson) 1024*1024 else if(isSfo) 64*1024 else 512
        val count=minOf(fileSize,limit.toLong()).toInt()
        val loading=styledLoading(path.substringAfterLast('/'),"Lecture du fichier interne…")
        worker.execute {
            val bytes=try { DumpForgeInspector.readRange(this,uri,sourceExtension,path,0L,count) } catch (_:Exception) { null }
            runOnUiThread {
                loading.dismiss()
                if(isFinishing || isDestroyed || generation!=inspectionGeneration) return@runOnUiThread
                if(bytes==null) { Toast.makeText(this,localizedInspectorText("Aperçu impossible."),Toast.LENGTH_SHORT).show(); return@runOnUiThread }
                when {
                    image -> {
                        val bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.size)
                        if(bitmap==null) showTextPreview(path,"Image non décodable avec la fenêtre de lecture disponible.")
                        else showStyledImage(path,bitmap)
                    }
                    isSfo -> showTextPreview(path,parseSfo(bytes) ?: "PARAM.SFO invalide ou non reconnu.")
                    isJson -> {
                        val content=bytes.toString(Charsets.UTF_8).trimStart('\uFEFF')
                        showJsonTree(path,content,fileSize>bytes.size)
                    }
                    else -> showHexViewer(path,fileSize,uri,sourceExtension,generation)
                }
            }
        }
    }

    private fun showTextFileViewer(path:String,fileSize:Long,uri:Uri,sourceExtension:String,generation:Int) {
        val pageSize=16*1024
        val dialog=Dialog(this)
        val root=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; setPadding(dp(12),dp(12),dp(12),dp(12))
            val p=themeColors()
            background=GradientDrawable().apply { setColor(p.card); cornerRadius=dp(12).toFloat(); setStroke(dp(2),Color.parseColor(p.border)) }
            addView(TextView(this@PkgInspectorHost).apply { text=path.substringAfterLast('/')+" • TEXTE"; textSize=14f; setTextColor(p.second); typeface=Typeface.DEFAULT_BOLD; setPadding(dp(4),dp(2),dp(4),dp(10)) })
        }
        val status=TextView(this).apply { setTextColor(Color.LTGRAY); textSize=11f; setPadding(dp(4),0,dp(4),dp(8)) }
        val content=TextView(this).apply { setTextColor(Color.WHITE); textSize=12f; typeface=Typeface.MONOSPACE; setPadding(dp(8),dp(8),dp(8),dp(8)); setTextIsSelectable(true) }
        val scroll=ScrollView(this).apply { addView(content); isFillViewport=false }
        root.addView(status,LinearLayout.LayoutParams(-1,-2))
        root.addView(scroll,LinearLayout.LayoutParams(-1,dp(330)))
        val controls=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        val previous=hubButton("← PRÉCÉDENT","secondary",false) {}
        val next=hubButton("SUIVANT →","secondary",false) {}
        controls.addView(previous,LinearLayout.LayoutParams(0,dp(40),1f))
        controls.addView(next,LinearLayout.LayoutParams(0,dp(40),1f))
        root.addView(controls,LinearLayout.LayoutParams(-1,dp(46)))
        val actions=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        actions.addView(hubButton("📋 COPIER","primary",false) {
            val cb=getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cb.setPrimaryClip(android.content.ClipData.newPlainText(path,content.text.toString()))
            Toast.makeText(this@PkgInspectorHost,localizedInspectorText("Page copiée."),Toast.LENGTH_SHORT).show()
        },LinearLayout.LayoutParams(0,dp(40),1f))
        actions.addView(hubButton("FERMER","secondary",false) { dialog.dismiss() },LinearLayout.LayoutParams(0,dp(40),1f))
        root.addView(actions,LinearLayout.LayoutParams(-1,dp(46)))
        dialog.setContentView(root)
        var currentOffset=0L
        var busy=false
        lateinit var loadPage:(Long)->Unit
        loadPage={ requested ->
            if(busy || requested<0L || requested>=fileSize && fileSize>0L) Unit
            else {
                busy=true; currentOffset=requested; previous.isEnabled=false; next.isEnabled=false
                status.text=localizedInspectorText("Lecture ")+humanSize(requested)+" / "+humanSize(fileSize)+"…"
                worker.execute {
                    val amount=minOf(pageSize.toLong(),(fileSize-requested).coerceAtLeast(0L)).toInt()
                    val bytes=try { DumpForgeInspector.readRange(this,uri,sourceExtension,path,requested,amount) } catch (_:Exception) { null }
                    val rendered=bytes?.toString(Charsets.UTF_8)?.replace("\u0000","")
                    runOnUiThread {
                        busy=false
                        if(isFinishing || isDestroyed || generation!=inspectionGeneration || !dialog.isShowing) return@runOnUiThread
                        content.text=rendered ?: ""
                        status.text=localizedInspectorText(if(rendered==null) "Lecture impossible à cet offset." else "Offset 0x"+requested.toString(16).uppercase(Locale.ROOT).padStart(8,'0')+" • "+bytes!!.size+" octets / "+humanSize(fileSize))
                        scroll.scrollTo(0,0)
                        previous.isEnabled=currentOffset>0L
                        next.isEnabled=currentOffset+pageSize<fileSize
                    }
                }
            }
        }
        previous.setOnClickListener { loadPage((currentOffset-pageSize).coerceAtLeast(0L)) }
        next.setOnClickListener { loadPage(currentOffset+pageSize) }
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels-dp(24)).coerceAtLeast(dp(280)),dp(520))
        loadPage(0L)
    }

    private fun showHexViewer(path:String,fileSize:Long,uri:Uri,sourceExtension:String,generation:Int) {
        val pageSize=4096
        val dialog=Dialog(this)
        val root=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; setPadding(dp(12),dp(12),dp(12),dp(12))
            val p=themeColors()
            background=GradientDrawable().apply { setColor(p.card); cornerRadius=dp(12).toFloat(); setStroke(dp(2),Color.parseColor(p.border)) }
            addView(TextView(this@PkgInspectorHost).apply { text=path.substringAfterLast('/')+" • HEX"; textSize=14f; setTextColor(p.second); typeface=Typeface.DEFAULT_BOLD; setPadding(dp(4),dp(2),dp(4),dp(10)) })
        }
        val status=TextView(this).apply { setTextColor(Color.LTGRAY); textSize=11f; setPadding(dp(4),0,dp(4),dp(8)) }
        val content=TextView(this).apply { setTextColor(Color.rgb(220,230,242)); textSize=10.5f; typeface=Typeface.MONOSPACE; setPadding(dp(8),dp(8),dp(8),dp(8)); setBackgroundColor(Color.rgb(15,23,42)); setTextIsSelectable(true) }
        val scroll=ScrollView(this).apply { addView(content); isFillViewport=false }
        root.addView(status,LinearLayout.LayoutParams(-1,-2))
        root.addView(scroll,LinearLayout.LayoutParams(-1,dp(330)))
        val controls=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        val previous=hubButton("← PRÉCÉDENT","secondary",false) {}
        val next=hubButton("SUIVANT →","secondary",false) {}
        controls.addView(previous,LinearLayout.LayoutParams(0,dp(40),1f))
        controls.addView(next,LinearLayout.LayoutParams(0,dp(40),1f))
        root.addView(controls,LinearLayout.LayoutParams(-1,dp(46)))
        val actions=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        actions.addView(hubButton("📋 COPIER","primary",false) {
            val cb=getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cb.setPrimaryClip(android.content.ClipData.newPlainText(path,content.text.toString()))
            Toast.makeText(this@PkgInspectorHost,localizedInspectorText("Page hex copiée."),Toast.LENGTH_SHORT).show()
        },LinearLayout.LayoutParams(0,dp(40),1f))
        actions.addView(hubButton("FERMER","secondary",false) { dialog.dismiss() },LinearLayout.LayoutParams(0,dp(40),1f))
        root.addView(actions,LinearLayout.LayoutParams(-1,dp(46)))
        dialog.setContentView(root)
        var currentOffset=0L
        var busy=false
        lateinit var loadPage:(Long)->Unit
        loadPage={ requested ->
            if(busy || requested<0L || requested>=fileSize && fileSize>0L) Unit
            else {
                busy=true; currentOffset=requested; previous.isEnabled=false; next.isEnabled=false
                status.text=localizedInspectorText("Lecture ")+humanSize(requested)+" / "+humanSize(fileSize)+"…"
                worker.execute {
                    val amount=minOf(pageSize.toLong(),(fileSize-requested).coerceAtLeast(0L)).toInt()
                    val bytes=try { DumpForgeInspector.readRange(this,uri,sourceExtension,path,requested,amount) } catch (_:Exception) { null }
                    val rendered=bytes?.let { data ->
                        buildString {
                            append(String.format(Locale.ROOT,"OFFSET     HEX BYTES                                           ASCII%n"))
                            append("────────────────────────────────────────────────────────────────────────\n")
                            data.indices.step(16).forEach { row ->
                                val end=minOf(row+16,data.size)
                                append(String.format(Locale.ROOT,"%08X   ",requested+row))
                                for(i in row until row+16) { if(i<end) append(String.format(Locale.ROOT,"%02X ",data[i].toInt() and 255)) else append("   ") }
                                append(" ")
                                for(i in row until end) { val value=data[i].toInt() and 255; append(if(value in 32..126) value.toChar() else '.') }
                                append('\n')
                            }
                        }
                    }
                    runOnUiThread {
                        busy=false
                        if(isFinishing || isDestroyed || generation!=inspectionGeneration || !dialog.isShowing) return@runOnUiThread
                        content.text=rendered ?: ""
                        status.text=localizedInspectorText(if(rendered==null) "Lecture impossible à cet offset." else "Offset 0x"+requested.toString(16).uppercase(Locale.ROOT).padStart(8,'0')+" • "+bytes!!.size+" octets / "+humanSize(fileSize))
                        scroll.scrollTo(0,0)
                        previous.isEnabled=currentOffset>0L
                        next.isEnabled=currentOffset+pageSize<fileSize
                    }
                }
            }
        }
        previous.setOnClickListener { loadPage((currentOffset-pageSize).coerceAtLeast(0L)) }
        next.setOnClickListener { loadPage(currentOffset+pageSize) }
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels-dp(24)).coerceAtLeast(dp(280)),dp(520))
        loadPage(0L)
    }

    private fun showJsonTree(title:String, json:String, truncated:Boolean) {
        val rootValue=try { org.json.JSONTokener(json).nextValue() } catch (_:Exception) {
            showTextPreview(title,"JSON invalide ou incomplet.")
            return
        }
        val content=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(8),dp(8),dp(8),dp(8)) }
        val scroll=ScrollView(this).apply { addView(content); isFillViewport=false }
        var rendered=0
        fun addNode(parent:LinearLayout,name:String,value:Any?,depth:Int) {
            if(rendered>=10000) return
            rendered++
            val isObject=value is JSONObject
            val isArray=value is org.json.JSONArray
            val container=isObject || isArray
            val count=when(value) { is JSONObject -> value.length(); is org.json.JSONArray -> value.length(); else -> 0 }
            val row=TextView(this).apply {
                text=(if(container) "▶ " else "• ")+name+(if(container) "  ("+count+")" else " : "+when(value) {
                    null,JSONObject.NULL -> "null"
                    is String -> value
                    else -> value.toString()
                })
                textSize=13f
                setTextColor(if(container) Color.rgb(125,190,255) else Color.WHITE)
                setPadding(dp(8+depth*14),dp(7),dp(6),dp(7))
                setBackgroundColor(if(depth%2==0) Color.rgb(30,41,59) else Color.rgb(22,33,50))
            }
            parent.addView(row,LinearLayout.LayoutParams(-1,-2))
            if(!container) return
            val children=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; visibility=View.GONE }
            parent.addView(children,LinearLayout.LayoutParams(-1,-2))
            var opened=false
            row.setOnClickListener {
                opened=!opened
                children.visibility=if(opened) View.VISIBLE else View.GONE
                row.text=(if(opened) "▼ " else "▶ ")+name+"  ("+count+")"
                if(opened && children.childCount==0) {
                    when(value) {
                        is JSONObject -> {
                            val iterator=value.keys()
                            while(iterator.hasNext() && rendered<10000) {
                                val key=iterator.next()
                                addNode(children,key,value.opt(key),depth+1)
                            }
                        }
                        is org.json.JSONArray -> for(i in 0 until minOf(value.length(),10000-rendered)) addNode(children,"[$i]",value.opt(i),depth+1)
                    }
                    if(rendered>=10000) children.addView(TextView(this).apply { text=localizedInspectorText("… limite d’affichage atteinte"); setTextColor(Color.LTGRAY); setPadding(dp(12),dp(8),dp(8),dp(8)) })
                }
            }
        }
        addNode(content,"racine",rootValue,0)
        if(truncated) content.addView(TextView(this).apply { text=localizedInspectorText("Aperçu limité : le fichier dépasse 1 Mio."); setTextColor(Color.YELLOW); setPadding(dp(8),dp(10),dp(8),dp(8)) })
        val dialog=Dialog(this)
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; setPadding(dp(12),dp(12),dp(12),dp(12))
            val p=themeColors()
            background=GradientDrawable().apply { setColor(p.card); cornerRadius=dp(12).toFloat(); setStroke(dp(2),Color.parseColor(p.border)) }
            addView(TextView(this@PkgInspectorHost).apply { text=localizedInspectorText(title); textSize=14f; setTextColor(p.second); typeface=Typeface.DEFAULT_BOLD; setPadding(dp(4),dp(2),dp(4),dp(8)) })
        }
        panel.addView(scroll,LinearLayout.LayoutParams(-1,dp(340)))
        if(truncated) panel.addView(TextView(this).apply { text=localizedInspectorText("Aperçu limité à 1 Mio."); setTextColor(Color.YELLOW); textSize=11f })
        val actions=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        actions.addView(hubButton("📋 COPIER JSON","primary",false) {
            val cb=getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cb.setPrimaryClip(android.content.ClipData.newPlainText(title,json))
            Toast.makeText(this@PkgInspectorHost,localizedInspectorText("JSON copié."),Toast.LENGTH_SHORT).show()
        },LinearLayout.LayoutParams(0,dp(40),1f))
        actions.addView(hubButton("FERMER","secondary",false) { dialog.dismiss() },LinearLayout.LayoutParams(0,dp(40),1f))
        panel.addView(actions,LinearLayout.LayoutParams(-1,dp(46)))
        dialog.setContentView(panel); dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels-dp(24)).coerceAtLeast(dp(280)),dp(460))
    }

    private fun parseSfo(bytes:ByteArray):String? {
        fun u16(at:Int):Int {
            if(at<0 || at.toLong()+2L>bytes.size.toLong()) return -1
            return (bytes[at].toInt() and 255) or ((bytes[at+1].toInt() and 255) shl 8)
        }
        fun u32(at:Int):Long {
            if(at<0 || at.toLong()+4L>bytes.size.toLong()) return -1L
            return (bytes[at].toLong() and 255) or ((bytes[at+1].toLong() and 255) shl 8) or
                ((bytes[at+2].toLong() and 255) shl 16) or ((bytes[at+3].toLong() and 255) shl 24)
        }
        if(bytes.size<20 || bytes[0]!=0.toByte() || bytes[1]!='P'.code.toByte() ||
            bytes[2]!='S'.code.toByte() || bytes[3]!='F'.code.toByte()) return null
        val keyStart=u32(8)
        val dataStart=u32(12)
        val count=u32(16)
        if(keyStart !in 20L..bytes.size.toLong() || dataStart !in keyStart..bytes.size.toLong() ||
            count !in 1L..512L || 20L+count*16L>bytes.size.toLong()) return null
        val out=StringBuilder("PARAM.SFO\n\n")
        repeat(count.toInt()) { i ->
            val at=20+i*16
            val keyOffset=u16(at)
            val format=u16(at+2)
            val length=u32(at+4)
            val valueOffset=u32(at+12)
            if(keyOffset<0 || length<0L || valueOffset<0L) return@repeat
            val keyAt=keyStart+keyOffset.toLong()
            val valueAt=dataStart+valueOffset
            if(keyAt<keyStart || keyAt>=dataStart || valueAt<dataStart ||
                valueAt>bytes.size.toLong() || length>bytes.size.toLong()-valueAt ||
                keyAt>=bytes.size.toLong()) return@repeat
            val keyBegin=keyAt.toInt()
            val keyLimit=dataStart.toInt()
            var keyEnd=keyBegin
            while(keyEnd<keyLimit && bytes[keyEnd].toInt()!=0) keyEnd++
            if(keyEnd>=keyLimit) return@repeat
            val key=bytes.copyOfRange(keyBegin,keyEnd).toString(Charsets.UTF_8)
            val valueBytes=bytes.copyOfRange(valueAt.toInt(),(valueAt+length).toInt())
            val value=when(format) {
                0x0204 -> valueBytes.toString(Charsets.UTF_8).trimEnd('\u0000')
                0x0404 -> if(valueBytes.size>=4) {
                    ((valueBytes[0].toLong() and 255) or ((valueBytes[1].toLong() and 255) shl 8) or
                        ((valueBytes[2].toLong() and 255) shl 16) or ((valueBytes[3].toLong() and 255) shl 24)).toString()
                } else valueBytes.joinToString(" ") { "%02X".format(it.toInt() and 255) }
                else -> valueBytes.joinToString(" ") { "%02X".format(it.toInt() and 255) }
            }
            if(key.isNotBlank()) out.append(key).append(" = ").append(value).append('\n')
            if(key.equals("PUBTOOLINFO",true) && value.isNotBlank()) {
                out.append("\nINFORMATIONS DE BUILD\n")
                val fields=value.split(',').mapNotNull { token ->
                    val pair=token.trim().split('=',limit=2)
                    if(pair.size==2 && pair[0].isNotBlank()) pair[0].trim() to pair[1].trim() else null
                }
                fields.forEach { (name,fieldValue) ->
                    val label=when {
                        name.contains("date",true) -> "Date de création"
                        name.contains("time",true) -> "Heure de création"
                        name.contains("sdk",true) -> "Version SDK"
                        name.contains("storage",true) -> "Type de stockage"
                        else -> name
                    }
                    out.append(label).append(" : ").append(fieldValue).append('\n')
                }
            }
        }
        return out.toString().takeIf { it.lines().size>2 }
    }

    private fun showTextPreview(path:String, content:String) {
        showStyledText(path.substringAfterLast('/'),content,true)
    }

    private fun showStyledText(title:String,content:String,copy:Boolean=true) {
        val dialog=Dialog(this)
        val shownTitle=localizedInspectorText(title)
        val shownContent=localizedInspectorText(content)
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; setPadding(dp(14),dp(14),dp(14),dp(14))
            val p=themeColors()
            background=GradientDrawable().apply { setColor(p.card); cornerRadius=dp(12).toFloat(); setStroke(dp(2),Color.parseColor(p.border)) }
            addView(TextView(this@PkgInspectorHost).apply { text=shownTitle; textSize=15f; setTextColor(p.second); typeface=Typeface.DEFAULT_BOLD; setPadding(dp(4),dp(2),dp(4),dp(12)) })
        }
        val text=TextView(this).apply { this.text=shownContent; textSize=11.5f; typeface=Typeface.MONOSPACE; setTextColor(Color.WHITE); setTextIsSelectable(true); setPadding(dp(10),dp(10),dp(10),dp(10)) }
        panel.addView(ScrollView(this).apply { addView(text); isFillViewport=false },LinearLayout.LayoutParams(-1,dp(340)))
        val buttons=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER }
        if(copy) buttons.addView(hubButton("📋 COPIER","primary",false) {
            val cb=getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cb.setPrimaryClip(android.content.ClipData.newPlainText(shownTitle,shownContent))
            Toast.makeText(this@PkgInspectorHost,localizedInspectorText("Informations copiées."),Toast.LENGTH_SHORT).show()
        },LinearLayout.LayoutParams(0,dp(42),1f))
        buttons.addView(hubButton("FERMER","secondary",false) { dialog.dismiss() },LinearLayout.LayoutParams(0,dp(42),1f))
        panel.addView(buttons,LinearLayout.LayoutParams(-1,dp(48)))
        dialog.setContentView(panel); dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels-dp(36)).coerceAtLeast(dp(260)),-2)
    }

    private fun showStyledChoices(title:String,items:List<String>,onSelect:(Int)->Unit) {
        val dialog=Dialog(this)
        val shownTitle=localizedInspectorText(title)
        val shownItems=items.map(::localizedInspectorText)
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; setPadding(dp(14),dp(14),dp(14),dp(14))
            val p=themeColors()
            background=GradientDrawable().apply { setColor(p.card); cornerRadius=dp(12).toFloat(); setStroke(dp(2),Color.parseColor(p.border)) }
            addView(TextView(this@PkgInspectorHost).apply { text=shownTitle; textSize=15f; setTextColor(p.second); typeface=Typeface.DEFAULT_BOLD; setPadding(dp(4),dp(2),dp(4),dp(12)) })
        }
        val list=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        val scroll=ScrollView(this).apply { addView(list) }
        shownItems.forEachIndexed { index,label ->
            list.addView(hubButton(label,"secondary",false) { dialog.dismiss(); onSelect(index) },LinearLayout.LayoutParams(-1,dp(42)).apply { bottomMargin=dp(6) })
        }
        panel.addView(scroll,LinearLayout.LayoutParams(-1,dp((shownItems.size.coerceAtMost(7)*48).coerceIn(100,336))))
        panel.addView(hubButton("FERMER","secondary",false) { dialog.dismiss() },LinearLayout.LayoutParams(-1,dp(40)))
        dialog.setContentView(panel); dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels-dp(36)).coerceAtLeast(dp(260)),-2)
    }

    private fun styledLoading(title:String,message:String):Dialog {
        val dialog=Dialog(this)
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; gravity=Gravity.CENTER; setPadding(dp(20),dp(18),dp(20),dp(18))
            val p=themeColors()
            background=GradientDrawable().apply { setColor(p.card); cornerRadius=dp(12).toFloat(); setStroke(dp(2),Color.parseColor(p.border)) }
            addView(TextView(this@PkgInspectorHost).apply { text=localizedInspectorText(title); textSize=15f; setTextColor(p.second); typeface=Typeface.DEFAULT_BOLD })
            addView(TextView(this@PkgInspectorHost).apply { text=localizedInspectorText(message); textSize=12f; setTextColor(p.fourth); setPadding(0,dp(8),0,dp(10)) })
            addView(android.widget.ProgressBar(this@PkgInspectorHost).apply { isIndeterminate=true })
        }
        dialog.setContentView(panel); dialog.setCancelable(false); dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels-dp(56)).coerceAtLeast(dp(240)),-2)
        return dialog
    }

    private fun showStyledImage(title:String,bitmap:Bitmap) {
        val dialog=Dialog(this)
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL; setPadding(dp(12),dp(12),dp(12),dp(12))
            val p=themeColors()
            background=GradientDrawable().apply { setColor(p.card); cornerRadius=dp(12).toFloat(); setStroke(dp(2),Color.parseColor(p.border)) }
            addView(TextView(this@PkgInspectorHost).apply { text=localizedInspectorText(title); textSize=15f; setTextColor(p.second); typeface=Typeface.DEFAULT_BOLD; setPadding(dp(4),dp(2),dp(4),dp(8)) })
        }
        val image=ImageView(this).apply { setImageBitmap(bitmap); adjustViewBounds=true; scaleType=ImageView.ScaleType.FIT_CENTER }
        panel.addView(ScrollView(this).apply { addView(image) },LinearLayout.LayoutParams(-1,dp(340)))
        panel.addView(hubButton("FERMER","secondary",false) { dialog.dismiss() },LinearLayout.LayoutParams(-1,dp(42)))
        dialog.setContentView(panel); dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels-dp(36)).coerceAtLeast(dp(260)),-2)
    }

    private fun addTreeRow(label:String, action:(()->Unit)?=null) { tree.addView(TextView(this).apply { text=label; textSize=12f; setTextColor(Color.WHITE); setPadding(dp(8),dp(9),dp(8),dp(9)); if(action!=null) { isClickable=true; isFocusable=true; setOnClickListener { action() } } }) }
    private fun humanSize(bytes:Long):String { if(bytes<1024) return "$bytes B"; val units=arrayOf("KB","MB","GB","TB"); var n=bytes.toDouble(); var i=-1; do { n/=1024.0; i++ } while(n>=1024.0 && i<units.lastIndex); return String.format(Locale.ROOT,"%.2f %s",n,units[i]) }
    override fun onDestroy() { inspectorScreenVisible=false; inspectorResumed=false; stopInspectorBusAnimation(); coverGlowAnimator?.cancel(); runCatching { universeVideo?.stopPlayback() }; universeVideo=null; runCatching { universeMusicPlayer?.stop() }; runCatching { universeMusicPlayer?.release() }; universeMusicPlayer=null; inspectionGeneration++; worker.shutdownNow(); super.onDestroy() }
}
EOF

write app/src/main/java/com/venice/pkgmerger/HubSharedMenu.kt <<'EOF'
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
 * Menu et sélecteur d'univers communs aux écrans Fusionneur/Splitter et Convertisseur.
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
        onInspector: () -> Unit,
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
        item(labels.mode, onMode)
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

EOF
