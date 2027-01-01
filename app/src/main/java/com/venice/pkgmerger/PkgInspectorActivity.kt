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
import android.os.SystemClock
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
import java.io.File
import java.io.FileOutputStream
import java.io.BufferedWriter
import java.io.OutputStreamWriter
import androidx.core.content.FileProvider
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
    private var treeRootAddButton: View? = null
    private lateinit var inspectorScroll: ScrollView
    private var pendingTreeRows: List<Pair<TreeEntry,Int>> = emptyList()
    private var renderedTreeRows = 0
    private val treeRenderChunkSize = 80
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
    private var pendingBatchDirectories: List<String>? = null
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
    private data class TreeEntry(val path:String,val directory:Boolean,val size:Long,val rawPath:String=path,val sourceOffset:Long=0L,val readable:Boolean=true)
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
    private val dumpFolderPick=7423
    private val directDumpFilePick=7417
    private val fakePkgOutputTreePick=7419
    private val pfsRebuildOutputTreePick=7421
    private val ps3PkgOutputTreePick=7422
    private var pendingPs3PkgEdits:String?=null
    private var pendingPs3PkgAddUris:Map<String,Uri> = emptyMap()
    private var pendingPs3PkgSource:Uri?=null
    private val pendingPfsRebuildAdds=mutableListOf<Pair<String,Uri>>()
    private var pendingPfsRebuildSource:Uri?=null
    private var pfsRebuildNoticeShown=false
    private var pfsRebuildButton:View?=null
    private var pendingFakePkgEditsJson:String?=null
    private var pendingFakePkgOutputName:String?=null
    private var pendingFakePkgAddUris:Map<String,Uri> = emptyMap()
    private var pendingFakePkgSourceUri:Uri?=null
    private var queuedPs3PkgEditsJson:String?=null
    private var queuedPs3PkgAddUris:MutableMap<String,Uri> = linkedMapOf()
    private var queuedPs3PkgSource:Uri?=null
    private var queuedFakePkgEditsJson:String?=null
    private var queuedFakePkgAddUris:MutableMap<String,Uri> = linkedMapOf()
    private var queuedFakePkgSource:Uri?=null
    private var directEditorMode:String?=null
    private var directEditorPath:String?=null
    private var directDumpUri:Uri?=null
    private var directDumpPath:String?=null
    private var directDumpMode:String?=null
    private fun treeEntryKey(entry:TreeEntry):String =
        if(entry.directory) "DIR:${entry.path}" else "FILE:${entry.path}:${entry.sourceOffset}:${entry.size}:${System.identityHashCode(entry)}"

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
        runCatching { universeVideo?.currentPosition?.let { if (it > 0) universeVideoPositionMs = it } }
        runCatching { universeMusicPlayer?.currentPosition?.let { if (it > 0) universeMusicPositionMs = it } }
        (this as? MainActivity)?.setThemeVideoPositionFromConverter(universeVideoPositionMs)
        (this as? MainActivity)?.setThemeMusicPositionFromConverter(universeMusicPositionMs)
        inspectorBusHandler.removeCallbacksAndMessages(null)
        coverGlowAnimator?.cancel()
        coverGlowAnimator = null
        runCatching { universeVideo?.pause() }
        // Annuler tout seek asynchrone avant de céder la lecture au Convertisseur.
        // Sans cela, un callback peut relancer cette piste après le changement d'écran.
        runCatching { universeMusicPlayer?.setOnSeekCompleteListener(null) }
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
        if (inspectorReturnToConverter) pauseConverterUniverseMediaForScreenSwitch()
        onInspectorScreenOpening()
        val mainHost = this as? MainActivity
        mainHost?.consumeThemeVideoPositionForConverter()?.takeIf { it > 0 }?.let { universeVideoPositionMs = it }
        mainHost?.consumeThemeMusicPositionForConverter()?.takeIf { it > 0 }?.let { universeMusicPositionMs = it }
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
            showToolView(rootFrame)
            resumeInspectorUniverseMedia()
            if (::coverFrame.isInitialized && coverFrame.visibility == View.VISIBLE) startPackageCoverGlow()
            return
        }
        val cfg=themeColors()
        window.statusBarColor=cfg.first
        window.navigationBarColor=cfg.first
        if (::rootFrame.isInitialized) {
            (rootFrame.parent as? android.view.ViewGroup)?.removeView(rootFrame)
        }
        rootPanel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            clipChildren=false
            clipToPadding=false
            setPadding(dp(16),dp(16),dp(16),dp(24))
            setBackgroundColor(if(currentTheme=="CLASSIC") cfg.first else Color.TRANSPARENT)
            elevation=dp(1).toFloat()
        }
        val header=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL; setPadding(0,dp(4),0,dp(10)); clipChildren=false; clipToPadding=false }
        val heading=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; clipChildren=false; clipToPadding=false;  }
        titleView=TextView(this).apply { text="✦  PKG\n    INSPECTOR"; textSize=18f; maxLines=2; includeFontPadding=false; setLineSpacing(dp(1).toFloat(),1.0f); setTextColor(cfg.third); typeface=Typeface.create("sans-serif-black",Typeface.BOLD); letterSpacing=.045f; setPadding(dp(20),dp(10),dp(20),dp(10)); setShadowLayer(dp(20).toFloat(),0f,0f,cfg.second) }
        heading.addView(titleView)
        heading.addView(TextView(this).apply { text="PS PKG FREEDOM HUB  •  ADVANCED PACKAGE EXPLORER"; textSize=8.5f; letterSpacing=.12f; setTextColor(cfg.second); typeface=Typeface.DEFAULT_BOLD })
        header.addView(heading,LinearLayout.LayoutParams(0,-2,1f))
        header.addView(hubButton("⚙️ MENU", "secondary",true) { showInspectorMenu() },LinearLayout.LayoutParams(-2,-2).apply { leftMargin=dp(8) })
        inspectorScroll=ScrollView(this).apply {
            isFillViewport=false
            overScrollMode=View.OVER_SCROLL_IF_CONTENT_SCROLLS
            clipChildren=false
            clipToPadding=false
            setOnScrollChangeListener { view, _, scrollY, _, _ ->
                val scroll=view as ScrollView
                val contentHeight=scroll.getChildAt(0)?.height ?: 0
                if(contentHeight>0 && scrollY+scroll.height>=contentHeight-dp(500)) appendTreeRows()
            }
        }
        val content=inspectorScroll
        val column=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        column.addView(header)
        val selectCard=hubCard()
        val selectRow=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        val sourceButtons=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; gravity=Gravity.CENTER_VERTICAL }
        sourceButtons.addView(hubButton("📂  "+tr("select"),"primary",true) { choosePackage() },LinearLayout.LayoutParams(-1,0,1f).apply { bottomMargin=dp(4) })
        sourceButtons.addView(hubButton("🗂  "+menuText("SÉLECTIONNER UN DUMP","SELECT A DUMP","SELECCIONAR UN DUMP","SELECIONAR UM DUMP","DUMP AUSWÄHLEN"),"secondary",true) { chooseDumpFolder() },LinearLayout.LayoutParams(-1,0,1f))
        selectRow.addView(sourceButtons,LinearLayout.LayoutParams(0,dp(102),1f))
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
            copyPackageInformation()
        },LinearLayout.LayoutParams(-1,dp(44)))
        infoCard.addView(infoActions,LinearLayout.LayoutParams(-1,dp(48)))
        column.addView(infoCard,cardLp())
        val actionCard=hubCard().apply { clipChildren=false; clipToPadding=false; setPadding(dp(6),0,dp(6),0) }
        actionStrip=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            gravity=Gravity.CENTER_VERTICAL
            clipChildren=false
            clipToPadding=false
            setPadding(dp(5),dp(2),dp(8),dp(2))
        }
        val horizontal=HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled=false
            overScrollMode=View.OVER_SCROLL_NEVER
            clipChildren=false
            clipToPadding=false
            setPadding(dp(4),dp(2),dp(4),dp(2))
            addView(actionStrip,LinearLayout.LayoutParams(-2,-2))
        }
        actionCard.addView(horizontal,LinearLayout.LayoutParams(-1,dp(58)))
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
        val rootAddButton = hubButton("＋ AJOUTER","primary",true) { showAddOptions("") }
        treeRootAddButton = rootAddButton
        treeCard.addView(rootAddButton,
            LinearLayout.LayoutParams(-1,dp(40)).apply { topMargin=dp(6) })
        val treeControls=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL; gravity=Gravity.CENTER_VERTICAL }
        treeControls.addView(hubButton("＋ OUVRIR TOUT","secondary",true) {
            expanded.clear()
            expanded.addAll(treeEntries.filter { it.directory }.map { it.path })
            renderTree()
        },LinearLayout.LayoutParams(0,dp(44),1f))
        treeControls.addView(hubButton("－ FERMER TOUT","secondary",true) {
            expanded.clear(); renderTree()
        },LinearLayout.LayoutParams(0,dp(44),1f).apply { leftMargin=dp(6) })
        treeCard.addView(treeControls,LinearLayout.LayoutParams(-1,dp(50)))
        treeStatus=TextView(this).apply {
            text="Aucun package chargé"; textSize=10.5f; setTextColor(cfg.fourth)
            setPadding(dp(4),dp(7),dp(4),dp(2))
        }
        treeCard.addView(treeStatus,LinearLayout.LayoutParams(-1,-2))
        val rebuildPfsButton=hubButton("RECONSTRUIRE LE FFPFS","primary",true) { startPfsRebuild() }.apply { visibility=if(pendingPfsRebuildAdds.isEmpty()) View.GONE else View.VISIBLE }
        pfsRebuildButton=rebuildPfsButton
        treeCard.addView(rebuildPfsButton,LinearLayout.LayoutParams(-1,dp(44)).apply { topMargin=dp(6) })
        tree=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(0,dp(8),0,0) }
        treeCard.addView(tree)
        column.addView(treeCard,cardLp())
        content.addView(column)
        rootPanel.addView(content,LinearLayout.LayoutParams(-1,0,1f))
        // Navigation conservée dans le menu supérieur.
        rootFrame=FrameLayout(this).apply { clipChildren=false; clipToPadding=false }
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
                elevation=dp(1000).toFloat()
                translationZ=dp(1000).toFloat()
                isClickable=true
                isFocusable=true
                contentDescription="Bus Fortnite interactif"
            }
            rootFrame.addView(inspectorBusView,FrameLayout.LayoutParams(dp(180),dp(110),Gravity.TOP or Gravity.START))
        }
        showToolView(rootFrame)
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
        runCatching { universeMusicPlayer?.setOnSeekCompleteListener(null) }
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
        bus.elevation=dp(1000).toFloat()
        bus.translationZ=dp(1000).toFloat()
        bus.isClickable=true
        bus.isFocusable=true
        bus.bringToFront()
        bus.setOnClickListener {
            runCatching {
                val vibrator=getSystemService(android.content.Context.VIBRATOR_SERVICE) as? android.os.Vibrator
                if(android.os.Build.VERSION.SDK_INT>=android.os.Build.VERSION_CODES.O) {
                    vibrator?.vibrate(android.os.VibrationEffect.createOneShot(100,android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator?.vibrate(100L)
                }
            }
            bus.animate().scaleX(if(goRight) 1.4f else -1.4f).scaleY(1.4f).setDuration(80L).withEndAction {
                bus.animate().scaleX(if(goRight) 1.2f else -1.2f).scaleY(1.2f).setDuration(80L).start()
            }.start()
            val message=localizedInspectorText("Tout le monde descend !")
            val host=this as? MainActivity
            if(host==null || runCatching { host.showInteractivePopup(message) }.isFailure) {
                Toast.makeText(this,message,Toast.LENGTH_SHORT).show()
            }
        }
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
                setOnCompletionListener { player ->
                    if(inspectorResumed && inspectorScreenVisible && !player.isPlaying) {
                        runCatching { player.start() }
                    }
                }
            }
        }
        resumeInspectorUniverseMedia()
    }

    private fun resumeInspectorUniverseMedia() {
        if(!inspectorResumed || !inspectorScreenVisible) return
        runCatching {
            universeVideo?.takeIf { it.visibility==View.VISIBLE && !it.isPlaying }?.start()
        }
        runCatching {
            universeMusicPlayer?.let { player ->
                if(!player.isPlaying) {
                    if(universeMusicPositionMs>0) {
                        val position=universeMusicPositionMs
                        player.setOnSeekCompleteListener { completed ->
                            completed.setOnSeekCompleteListener(null)
                            universeMusicPositionMs=0
                            if(inspectorResumed && inspectorScreenVisible) {
                                runCatching { if(!completed.isPlaying) completed.start() }
                            } else {
                                runCatching { completed.pause() }
                            }
                        }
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
            "Taille inconnue" to listOf("Unknown size","Tamaño desconocido","Tamanho desconhecido","Unbekannte Größe"),
            "inconnue" to listOf("unknown","desconocido","desconhecido","unbekannt"),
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
            setPadding(0,dp(4),0,dp(4))
        }
        val isMenu=label.contains("MENU",ignoreCase=true)
        val content=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            gravity=Gravity.CENTER
            setPadding(if(isMenu) dp(16) else dp(11),if(isMenu) dp(14) else dp(8),
                if(isMenu) dp(16) else dp(11),if(isMenu) dp(14) else dp(8))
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
            text=localizedInspectorText(label); setTextColor(Color.WHITE); textSize=if(label.contains("MENU",ignoreCase=true)) 13f else 11f
            setShadowLayer(dp(5).toFloat(),0f,0f,Color.argb(110,255,255,255))
            setTypeface(null,Typeface.BOLD); gravity=Gravity.CENTER
            maxLines=1
        },LinearLayout.LayoutParams(-2,-2))
        container.addView(content,LinearLayout.LayoutParams(-2,-2))
        container.isClickable=true
        container.isFocusable=true
        container.setOnClickListener {
            runCatching {
                if(android.os.Build.VERSION.SDK_INT>=26) {
                    (getSystemService(VIBRATOR_SERVICE) as? android.os.Vibrator)?.vibrate(
                        android.os.VibrationEffect.createOneShot(120,android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                }
            }
            onClick()
        }
        content.setOnClickListener { container.performClick() }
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
        val isPkgContainer = ext=="pkg"
        // Fake PKG writes are exposed only after classification; reconstruction writes a
        // separate output package and leaves the selected original untouched.
        val fakePkgWritable = isPkgContainer && isSelectedFakePackage(source,"pkg")
        val ps3DebugWritable = inspection?.platform=="PS3" && isSelectedPs3DebugPackage(source)
        val capabilities=if(inspection?.platform=="PS3") listOf(
            EditorFormatSupport.Capability(EditorFormatSupport.Operation.INSPECT,true,"PKG PS3 NPDRM : métadonnées, arborescence, aperçu et extraction."),
            EditorFormatSupport.Capability(EditorFormatSupport.Operation.ADD,ps3DebugWritable,if(ps3DebugWritable) "Ajout par reconstruction d'un nouveau PKG DEBUG ; original conservé." else "PKG retail signé : signature Sony requise pour reconstruire."),
            EditorFormatSupport.Capability(EditorFormatSupport.Operation.DELETE,ps3DebugWritable,if(ps3DebugWritable) "Suppression par reconstruction d'un nouveau PKG DEBUG ; original conservé." else "PKG retail signé : signature Sony requise pour reconstruire."),
            EditorFormatSupport.Capability(EditorFormatSupport.Operation.REPLACE,ps3DebugWritable,if(ps3DebugWritable) "Remplacement par reconstruction d'un nouveau PKG DEBUG ; original conservé." else "PKG retail signé : signature Sony requise pour reconstruire.")
        ) else if(isPkgContainer && !fakePkgWritable) listOf(
            EditorFormatSupport.Capability(EditorFormatSupport.Operation.INSPECT,true,"Lecture seule : package retail officiel, format inconnu ou classification non vérifiable."),
            EditorFormatSupport.Capability(EditorFormatSupport.Operation.ADD,false,"Seuls les PKG fake (.pkg) vérifiés peuvent être modifiés."),
            EditorFormatSupport.Capability(EditorFormatSupport.Operation.DELETE,false,"Seuls les PKG fake (.pkg) vérifiés peuvent être modifiés."),
            EditorFormatSupport.Capability(EditorFormatSupport.Operation.REPLACE,false,"Seuls les PKG fake (.pkg) vérifiés peuvent être modifiés.")
        ) else if(fakePkgWritable) listOf(
            EditorFormatSupport.Capability(EditorFormatSupport.Operation.INSPECT,true,"Fake PKG PS4/PS5 vérifié : lecture, arborescence et extraction."),
            EditorFormatSupport.Capability(EditorFormatSupport.Operation.ADD,true,"Ajout par reconstruction complète vers un nouveau .pkg ; original conservé."),
            EditorFormatSupport.Capability(EditorFormatSupport.Operation.DELETE,true,"Suppression par reconstruction complète vers un nouveau .pkg ; original conservé."),
            EditorFormatSupport.Capability(EditorFormatSupport.Operation.REPLACE,true,"Remplacement par reconstruction complète vers un nouveau .pkg ; original conservé.")
        ) else EditorFormatSupport.forExtension(ext)
        val caps=capabilities.joinToString("\n") { c ->
            val label=when(c.operation) { EditorFormatSupport.Operation.INSPECT->"LECTURE"; EditorFormatSupport.Operation.ADD->"AJOUT"; EditorFormatSupport.Operation.DELETE->"SUPPRESSION"; EditorFormatSupport.Operation.REPLACE->"REMPLACEMENT" }
            label+" : "+(if(c.enabled) "DISPONIBLE" else "NON DISPONIBLE")+"\n"+c.limit
        }
        val options=mutableListOf<String>()
        if(ps3DebugWritable) {
            options.add("AJOUTER UN FICHIER DANS LE PKG PS3")
            options.add("CRÉER UN DOSSIER DANS LE PKG PS3")
        }
        if(fakePkgWritable) {
            options.add("AJOUTER UN FICHIER DANS LE FAKE PKG")
            options.add("CRÉER UN DOSSIER DANS LE FAKE PKG")
            options.add("REMPLACER UN FICHIER DANS LE FAKE PKG")
            options.add("SUPPRIMER UN FICHIER DU FAKE PKG")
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
        if(inspection?.platform!="PS3") options.add("ÉDITER UN DUMP PS4 / PS5")
        options.add("CAPACITÉS ET LIMITES")
        showStyledChoices("ÉDITEUR DIRECT",options) { choice ->
            when(options[choice]) {
                "AJOUTER UN FICHIER DANS LE PKG PS3" -> showAddOptions("")
                "CRÉER UN DOSSIER DANS LE PKG PS3" -> createPs3PkgDirectory("")
                "AJOUTER UN FICHIER DANS LE FAKE PKG" -> showAddOptions("")
                "CRÉER UN DOSSIER DANS LE FAKE PKG" -> promptDirectPath("CHEMIN DU NOUVEAU DOSSIER") { path ->
                    queueOrStartFakePkgEdit(
                        org.json.JSONArray().put(org.json.JSONObject().put("op","mkdir").put("path",path)).toString(),
                        source
                    )
                }
                "REMPLACER UN FICHIER DANS LE FAKE PKG" -> promptDirectPath("CHEMIN INTERNE DU FICHIER À REMPLACER") { path -> pickDirectReplacement("pkg_rebuild_replace",path) }
                "SUPPRIMER UN FICHIER DU FAKE PKG" -> promptDirectPath("CHEMIN INTERNE DU FICHIER À SUPPRIMER") { path ->
                    queueOrStartFakePkgEdit(
                        org.json.JSONArray().put(org.json.JSONObject().put("op","delete").put("path",path)).toString(),
                        source
                    )
                }
                "AJOUTER UN FICHIER exFAT" -> showAddOptions("")
                "REMPLACER UN FICHIER UFS2" -> promptDirectPath("CHEMIN INTERNE FFPKG") { path -> pickDirectReplacement("ffpkg",path) }
                "SUPPRIMER UN FICHIER UFS2" -> promptDirectPath("CHEMIN INTERNE FFPKG À SUPPRIMER") { path ->
                    showStyledChoices("UFS2 : SUPPRESSION DÉFINITIVE\nLe système de fichiers peut devenir inutilisable. Continuer ?",listOf("ANNULER","JE CONFIRME")) { selected ->
                        if(selected==1) runDirectEditorTask("SUPPRESSION UFS2") { report ->
                            val result=FfpkgInPlaceEditor(this,source) { done,total,stage -> report(done,total,stage) }.deleteFileByPath(path)
                            "Fichier "+path+" supprimé du système de fichiers UFS2. L'inode et les blocs sont rendus disponibles pour les prochaines allocations."
                        }
                    }
                }
                "REMPLACER UN FICHIER exFAT" -> promptDirectPath("CHEMIN INTERNE exFAT") { path -> pickDirectReplacement("exfat",path) }
                "SUPPRIMER UN FICHIER exFAT" -> promptDirectPath("CHEMIN INTERNE exFAT À SUPPRIMER") { path ->
                    showStyledChoices("exFAT : SUPPRESSION DÉFINITIVE\nLe volume peut devenir inutilisable. Continuer ?",listOf("ANNULER","JE CONFIRME")) { selected ->
                        if(selected==1) runDirectEditorTask("SUPPRESSION exFAT") { report ->
                            val result=ExfatPathEditor(this,source,selectedExfatPartitionOffset,selectedExfatPartitionLength) { done,total,stage -> report(done,total,stage) }.deletePath(path)
                            val reclamationMessage = when {
                                result.clustersReclaimed > 0L -> "Clusters de données et entrées FAT/bitmap libérés dans la même transaction."
                                else -> "Aucun cluster de données n'était alloué."
                            }
                            "Entrée $path supprimée directement dans le volume. ${result.entrySetBytes} octets d'entry-set traités ; $reclamationMessage"
                        }
                    }
                }
                "REMPLACER UN FICHIER PFS" -> promptDirectPath("CHEMIN INTERNE FFPFS") { path -> pickDirectReplacement("ffpfs",path) }
                "SUPPRIMER UN FICHIER PFS" -> promptDirectPath("CHEMIN INTERNE FFPFS À SUPPRIMER") { path ->
                    showStyledChoices("PFS : SUPPRESSION DÉFINITIVE • INODE/BLOCS LIBÉRÉS • CRC NON MIS À JOUR\nLe package peut devenir inutilisable. Continuer ?",listOf("ANNULER","JE CONFIRME")) { selected ->
                        if(selected==1) runDirectEditorTask("SUPPRESSION PFS") { report ->
                            val result=PfsInPlaceEditor(this,source) { done,total,stage -> report(done,total,stage) }.deleteFileByPath(path)
                            "Fichier "+path+" supprimé du système de fichiers PFS. L'inode et son étendue de blocs sont rendus disponibles pour les prochaines allocations. Les CRC et manifestes externes ne sont pas recalculés."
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

    private fun promptDirectPath(title:String,initialValue:String="",onContinue:(String)->Unit) {
        val dialog=Dialog(this); val colors=themeColors()
        val panel=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(14),dp(14),dp(14),dp(14)); background=GradientDrawable().apply { setColor(colors.card); cornerRadius=dp(12).toFloat(); setStroke(dp(2),Color.parseColor(colors.border)) } }
        panel.addView(TextView(this).apply { text=title; textSize=15f; setTextColor(colors.second); typeface=Typeface.DEFAULT_BOLD })
        val input=EditText(this).apply {
            hint="sce_sys/param.sfo"
            setTextColor(Color.WHITE)
            setHintTextColor(colors.fourth)
            setSingleLine(true)
            setText(initialValue)
            setSelection(text.length)
        }
        panel.addView(input,LinearLayout.LayoutParams(-1,dp(48)))
        val actions=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        actions.addView(hubButton("ANNULER","secondary",false) { dialog.dismiss() },LinearLayout.LayoutParams(0,dp(42),1f))
        actions.addView(hubButton("CONTINUER","primary",false) {
            val path=input.text.toString().replace('\\','/').trim().trim('/')
            if(path.isBlank() || path.split('/').any { it.isBlank() || it=="." || it==".." || it.indexOf('\u0000')>=0 }) {
                Toast.makeText(this@PkgInspectorHost,"Chemin interne invalide",Toast.LENGTH_SHORT).show()
            } else {
                dialog.dismiss()
                onContinue(path)
            }
        },LinearLayout.LayoutParams(0,dp(42),1f))
        panel.addView(actions); dialog.setContentView(panel); dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels-dp(36)).coerceAtLeast(dp(260)),-2)
    }

    private fun pickDirectReplacement(mode:String,path:String) {
        val launchPicker = {
            directEditorMode=mode
            directEditorPath=path
            val intent=Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type="*/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            }
            startActivityForResult(intent,directEditorPick)
        }
        // La confirmation destructive est affichée après le choix du fichier,
        // juste avant l'écriture effective : une seule confirmation est nécessaire.
        launchPicker()
    }

    private inner class InspectorOperationProgress(
        private val title:String,
        @Volatile private var totalBytes:Long,
        private val dialog:Dialog,
        private val bar:ProgressBar,
        private val stageLabel:TextView,
        private val amountLabel:TextView,
        private val speedLabel:TextView,
        private val etaLabel:TextView,
        private val percentLabel:TextView
    ) {
        private val startedAt=SystemClock.elapsedRealtime()
        private var lastUpdate=0L
        private var progressAnimator:ValueAnimator?=null
        @Volatile private var finished=false

        fun update(doneBytes:Long,stage:String,reportedTotal:Long?=null) {
            reportedTotal?.takeIf { it>0L }?.let { totalBytes=it }
            val now=SystemClock.elapsedRealtime()
            val done=doneBytes.coerceAtLeast(0L).coerceAtMost(totalBytes)
            val elapsed=(now-startedAt).coerceAtLeast(1L)
            val speed=done.toDouble()*1000.0/elapsed.toDouble()
            val remaining=(totalBytes-done).coerceAtLeast(0L)
            val eta=if(speed>0.0) (remaining/speed).toLong() else -1L
            val percent=((done.toDouble()/totalBytes.toDouble())*100.0).toInt().coerceIn(0,100)
            val speedText=if(speed>0.0) String.format(Locale.ROOT,"%.2f Mo/s",speed/1048576.0) else "Calcul…"
            val etaText=formatEta(eta)
            if(now-lastUpdate>=300L || done==totalBytes) {
                lastUpdate=now
                runOnUiThread {
                    if(!finished && !isFinishing && !isDestroyed) {
                        bar.isIndeterminate=false
                        val targetProgress=((done.toDouble()/totalBytes.toDouble())*1000.0).toInt().coerceIn(0,1000)
                        progressAnimator?.cancel()
                        progressAnimator=ValueAnimator.ofInt(bar.progress,targetProgress).apply {
                            duration=220L
                            addUpdateListener { bar.progress=it.animatedValue as Int }
                            start()
                        }
                        stageLabel.text=stage
                        amountLabel.text=humanSize(done)+" / "+humanSize(totalBytes)
                        speedLabel.text=speedText
                        etaLabel.text=etaText
                        percentLabel.text="$percent%"
                    }
                }
                ConverterForegroundService.updateOperation(this@PkgInspectorHost,title,stage,percent,"$speedText • reste $etaText")
            }
        }

        fun finish(success:Boolean,summary:String) {
            finished=true
            runOnUiThread {
                progressAnimator?.cancel()
                if(!isFinishing && !isDestroyed) {
                    stageLabel.text=if(success) "Opération terminée" else "Opération interrompue"
                    speedLabel.text=if(success) "Terminé" else "Arrêt"
                    etaLabel.text="—"
                    percentLabel.text=if(success) "100%" else percentLabel.text
                    if(success) bar.progress=1000
                    dialog.dismiss()
                }
            }
            ConverterForegroundService.updateOperation(this@PkgInspectorHost,title,if(success) "Terminé" else "Interrompu",if(success) 100 else 0,summary)
            ConverterForegroundService.finishOperation(this@PkgInspectorHost)
        }
    }

    private fun formatEta(seconds:Long):String {
        if(seconds<0L) return "Calcul…"
        val hours=seconds/3600L
        val minutes=(seconds%3600L)/60L
        val secs=seconds%60L
        return if(hours>0L) String.format(Locale.ROOT,"%dh %02dmin",hours,minutes)
            else if(minutes>0L) String.format(Locale.ROOT,"%dmin %02ds",minutes,secs)
            else "${secs}s"
    }

    private fun beginInspectorProgress(title:String,totalBytes:Long):InspectorOperationProgress {
        val p=themeColors()
        val dialog=Dialog(this)
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(20),dp(20),dp(20),dp(18))
            background=GradientDrawable().apply {
                setColor(p.card)
                cornerRadius=dp(18).toFloat()
                setStroke(dp(1),Color.parseColor(p.border))
            }
        }
        val eyebrow=TextView(this).apply {
            text="PS PKG FREEDOM HUB  •  OPÉRATION"
            textSize=9.5f
            letterSpacing=0.12f
            setTextColor(p.third)
            typeface=Typeface.DEFAULT_BOLD
        }
        val heading=TextView(this).apply {
            text=title
            textSize=17f
            setTextColor(p.second)
            typeface=Typeface.DEFAULT_BOLD
            setPadding(0,dp(6),0,dp(3))
        }
        val stage=TextView(this).apply {
            text="Préparation de l'opération…"
            textSize=11.5f
            setTextColor(Color.LTGRAY)
            setPadding(0,dp(4),0,dp(14))
        }
        val percent=TextView(this).apply {
            text="0%"
            textSize=22f
            setTextColor(p.second)
            typeface=Typeface.DEFAULT_BOLD
            gravity=Gravity.END
        }
        val bar=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply {
            max=1000
            progress=0
            isIndeterminate=true
            progressTintList=android.content.res.ColorStateList.valueOf(p.third)
            progressBackgroundTintList=android.content.res.ColorStateList.valueOf(Color.parseColor(p.border))
        }
        val amount=TextView(this).apply {
            text="Préparation…"
            textSize=10.5f
            setTextColor(Color.LTGRAY)
            setPadding(0,dp(7),0,dp(14))
        }
        val metrics=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            gravity=Gravity.CENTER
        }
        fun metric(label:String,value:String):Pair<LinearLayout,TextView> {
            val valueView=TextView(this).apply {
                text=value
                textSize=13f
                setTextColor(p.second)
                typeface=Typeface.DEFAULT_BOLD
            }
            val caption=TextView(this).apply {
                text=label
                textSize=9f
                setTextColor(Color.LTGRAY)
                setPadding(0,dp(3),0,0)
            }
            val column=LinearLayout(this).apply {
                orientation=LinearLayout.VERTICAL
                setPadding(dp(10),dp(10),dp(10),dp(10))
                background=GradientDrawable().apply {
                    setColor(Color.parseColor(p.border).let { Color.argb(45,Color.red(it),Color.green(it),Color.blue(it)) })
                    cornerRadius=dp(10).toFloat()
                }
                addView(valueView)
                addView(caption)
            }
            return column to valueView
        }
        val speed=metric("VITESSE","Calcul…")
        val eta=metric("TEMPS RESTANT","Calcul…")
        metrics.addView(speed.first,LinearLayout.LayoutParams(0,dp(62),1f).apply { marginEnd=dp(5) })
        metrics.addView(eta.first,LinearLayout.LayoutParams(0,dp(62),1f).apply { marginStart=dp(5) })
        panel.addView(eyebrow)
        panel.addView(heading)
        val percentRow=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            gravity=Gravity.CENTER_VERTICAL
            addView(stage,LinearLayout.LayoutParams(0,-2,1f))
            addView(percent)
        }
        panel.addView(percentRow)
        panel.addView(bar,LinearLayout.LayoutParams(-1,dp(8)).apply { topMargin=dp(2) })
        panel.addView(amount)
        panel.addView(metrics)
        dialog.setContentView(panel)
        dialog.setCancelable(false)
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout((resources.displayMetrics.widthPixels-dp(42)).coerceAtLeast(dp(280)),-2)
        panel.alpha=0f
        panel.translationY=dp(10).toFloat()
        panel.animate().alpha(1f).translationY(0f).setDuration(220L).start()
        ConverterForegroundService.startOperation(this,title,"Préparation de l'opération…")
        return InspectorOperationProgress(title,totalBytes.coerceAtLeast(1L),dialog,bar,stage,amount,speed.second,eta.second,percent)
    }

    private fun runDirectEditorTask(title:String,onSuccess:(()->Unit)?=null,onFailure:((String)->Unit)?=null,operation:(report:(Long,Long,String)->Unit)->String) {
        val progress=beginInspectorProgress(title,1L)
        worker.execute {
            val result=try {
                "OK\n"+operation { done,total,stage -> progress.update(done,stage,total) }
            } catch(error:Exception) {
                "ÉCHEC\n"+(error.message ?: error.javaClass.simpleName)
            }
            val success=result.startsWith("OK\n")
            progress.finish(success,result.substringAfter('\n').take(180))
            runOnUiThread { if(!isFinishing && !isDestroyed) { if(success) { onSuccess?.invoke(); showStyledText(title,result,false) } else if(onFailure!=null) onFailure.invoke(result.substringAfter('\n')) else showStyledText(title,result,false) } }
        }
    }

    private fun showDumpEditor(treeUri:Uri) {
        val platform=try { SafDumpInPlaceEditor(this,treeUri).validateDump().name } catch(error:Exception) {
            showStyledText("DUMP REFUSÉ",error.message ?: "Structure invalide",false); return
        }
        showStyledChoices("DUMP "+platform,listOf("AJOUTER UN FICHIER","CRÉER UN DOSSIER","REMPLACER UN FICHIER","SUPPRIMER UNE ENTRÉE")) { index ->
            val mode=listOf("add","mkdir","replace","delete")[index]
            promptDirectPath(if(mode=="mkdir") "CHEMIN DU NOUVEAU DOSSIER" else "CHEMIN RELATIF AU DUMP") { path ->
                when(mode) {
                    "delete" -> showStyledChoices("SUPPRESSION DÉFINITIVE DANS LE DUMP\nLe dump peut devenir inutilisable ou corrompu. Continuer ?",listOf("ANNULER","JE CONFIRME LA SUPPRESSION")) { selected ->
                        if(selected==1) runDirectEditorTask("SUPPRESSION DIRECTE") { report ->
                            SafDumpInPlaceEditor(this,treeUri) { done,total,stage -> report(done,total,stage) }.deleteEntry(path)
                            report(1L,1L,"Suppression du dump terminée")
                            "Entrée supprimée dans le dump sélectionné : "+path
                        }
                    }
                    "mkdir" -> showStyledChoices("CRÉER LE DOSSIER « "+path+" » DANS LE DUMP ?",listOf("ANNULER","CONFIRMER LA CRÉATION")) { selected ->
                        if(selected==1) runDirectEditorTask("CRÉATION DE DOSSIER") { report ->
                            SafDumpInPlaceEditor(this,treeUri) { done,total,stage -> report(done,total,stage) }.createDirectory(path)
                            report(1L,1L,"Création du dossier terminée")
                            "Dossier créé dans le dump sélectionné : "+path
                        }
                    }
                    else -> {
                        val actionLabel=if(mode=="add") "AJOUT DIRECT DANS LE DUMP" else "CHOISIR LE FICHIER DE REMPLACEMENT"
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
    }

    private fun rebuildActionStrip() {
        actionStrip.removeAllViews()
        queuedPs3PkgEditsJson?.let { edits ->
            val source=queuedPs3PkgSource
            if(source!=null && selectedUri==source) actionStrip.addView(hubButton("RECONSTRUIRE PKG PS3 (${org.json.JSONArray(edits).length()})","primary",true) {
                beginPs3PkgRebuild(edits,source,queuedPs3PkgAddUris.toMap())
            },LinearLayout.LayoutParams(-2,dp(44)).apply { leftMargin=dp(2); rightMargin=dp(8) })
        }
        queuedFakePkgEditsJson?.let { edits ->
            val source=queuedFakePkgSource
            if(source!=null && selectedUri==source) actionStrip.addView(hubButton("RECONSTRUIRE FAKE PKG (${org.json.JSONArray(edits).length()})","primary",true) {
                beginFakePkgRebuild(edits,source,queuedFakePkgAddUris.toMap())
            },LinearLayout.LayoutParams(-2,dp(44)).apply { leftMargin=dp(2); rightMargin=dp(8) })
        }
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
            actionStrip.addView(hubButton(label,kind,true,action),LinearLayout.LayoutParams(-2,dp(44)).apply { leftMargin=dp(2); rightMargin=dp(8) })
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
            } else if(line.isNotBlank()) {
                if(index==0) out.setSpan(StyleSpan(Typeface.BOLD),start,start+line.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.setSpan(
                    ForegroundColorSpan(if(index==0) themeColors().third else valueColor),
                    start,start+line.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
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
                about=menuText("ℹ️ À propos (v2.2.0)","ℹ️ About (v2.2.0)","ℹ️ Acerca de (v2.2.0)","ℹ️ Sobre (v2.2.0)","ℹ️ Über (v2.2.0)"),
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
            onAbout={ Toast.makeText(this,"PS PKG Freedom Hub v2.2.0",Toast.LENGTH_SHORT).show() }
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
                    val noScreenshot="Aucune capture d'écran n'a été jointe à ce signalement."
                    val payload=JSONObject().apply {
                        put("token","RIDA_PKG_HUB_2026_PRIVATE_TOKEN")
                        put("description",description)
                        put("diagnostics",diagnostics)
                        put("fileName","aucune-capture.txt")
                        put("mimeType","text/plain")
                        put("screenshotBase64",android.util.Base64.encodeToString(noScreenshot.toByteArray(Charsets.UTF_8),android.util.Base64.NO_WRAP))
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
                } else {
                    val imageBytes=contentResolver.openInputStream(screenshot)?.use { it.readBytes() }
                        ?: throw IllegalStateException("Impossible de lire la capture sélectionnée")
                    if(imageBytes.isEmpty()) throw IllegalStateException("La capture sélectionnée est vide")
                    if(imageBytes.size>5*1024*1024) throw IllegalStateException("La capture dépasse la limite de 5 Mo")
                    val rawName=inspectorScreenshotName(screenshot)
                    val safeName=rawName.replace("\\","_").replace("\"", "").replace("\r","").replace("\n","")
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
                val success=responseCode in 200..299 && responseText.trim().equals("OK",true)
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
            if (selected != currentTheme) {
                val returnToConverter = inspectorReturnToConverter
                val selectedPackage = selectedUri
                universeVideoPositionMs = 0
                universeMusicPositionMs = 0
                runCatching { universeVideo?.stopPlayback() }
                universeVideo = null
                runCatching { universeMusicPlayer?.stop(); universeMusicPlayer?.release() }
                universeMusicPlayer = null
                stopInspectorBusAnimation()
                coverGlowAnimator?.cancel()
                coverGlowAnimator = null
                // Ne pas pré-écrire currentTheme ici : showPkgInspectorScreen()
                // doit comparer l'ancien thème au thème sauvegardé pour invalider
                // canReuse et reconstruire la vidéo, la musique et le fond de l'univers.
                inspectorScreenVisible = false
                showPkgInspectorScreen()
                inspectorReturnToConverter = returnToConverter
                if (selectedPackage != null) {
                    onActivityResult(7412, RESULT_OK, Intent().setData(selectedPackage))
                }
            }
        }
    }

    private fun choosePackage() {
        val i=Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type="*/*"
            // L'inspection lit le PKG, mais l'éditeur direct doit aussi pouvoir écrire dedans.
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(i,7412)
    }

    private fun chooseDumpFolder() {
        val intent=Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent,dumpFolderPick)
    }

    private fun inspectDumpFolder(treeUri:Uri) {
        try { contentResolver.takePersistableUriPermission(treeUri,Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_:Exception) {}
        val folderName=DocumentFile.fromTreeUri(this,treeUri)?.name ?: "Dump"
        selectedUri=treeUri
        selectedExtension="dump"
        selectedExfatPartitionOffset=0L
        selectedExfatPartitionLength=null
        selectedForBatch.clear()
        val generation=++inspectionGeneration
        inspection=null
        treeEntries=emptyList()
        childrenByParent=emptyMap()
        indexedTrophies=emptyList()
        indexedActivities=emptyList()
        indexedExecutables=emptyList()
        analysisStatus.text="◈  ANALYSE DU DUMP…"
        analysisStatus.visibility=View.VISIBLE
        analysisProgress.visibility=View.VISIBLE
        metadata.text=styledInfo("ANALYSE DU DUMP\nLecture de l'arborescence et des métadonnées.")
        tree.removeAllViews()
        coverGlowAnimator?.cancel()
        coverGlowAnimator=null
        coverFrame.visibility=View.GONE
        coverImage.setImageDrawable(null)
        worker.execute {
            val inspectionAttempt=runCatching { DumpForgeInspector.inspectFolder(this,treeUri) }
            val result=inspectionAttempt.getOrNull()
            val inspectionError=inspectionAttempt.exceptionOrNull()?.message
            val index=runCatching { result?.let { buildTreeIndex(it) } }.getOrNull()
            runOnUiThread {
                if(isFinishing || isDestroyed || generation!=inspectionGeneration) return@runOnUiThread
                analysisPulseAnimator?.cancel()
                analysisStatus.visibility=View.GONE
                analysisProgress.visibility=View.GONE
                if(result==null || index==null) {
                    inspection=null
                    treeEntries=emptyList()
                    childrenByParent=emptyMap()
                    treeStatus.text="DUMP NON RECONNU"
                    metadata.text=styledInfo(buildString {
                        append("Impossible d'analyser ce dossier comme un dump PS4/PS5. Vérifie que le dossier sélectionné contient bien les fichiers du dump.")
                        inspectionError?.takeIf { it.isNotBlank() }?.let { append("\n\nERREUR TECHNIQUE : ").append(it) }
                    })
                    return@runOnUiThread
                }
                inspection=result
                treeEntries=index.first
                childrenByParent=index.second
                indexedTrophies=result.files.filter { it.readable && isTrophyFile(it.path) }
                indexedActivities=result.files.filter { it.readable && isActivityFile(it.path) }
                indexedExecutables=result.files.filter { it.readable && isExecutableFile(it.path) }
                expanded.clear()
                expanded.addAll(treeEntries.filter { it.directory }.map { it.path })
                treeRootAddButton?.visibility=View.GONE
                val unreadableCount=result.files.count { !it.readable || it.size<0L }
                treeStatus.text="DUMP "+result.platform+" • "+result.files.size+" FICHIERS"+(if(unreadableCount>0) " • INDEX PARTIEL : $unreadableCount NON LISIBLE(S)" else "")+" • "+humanSize(result.totalBytes)
                metadata.text=styledInfo(buildString {
                    append("DOSSIER : ").append(folderName)
                    append("\nTYPE : ").append(result.kind)
                    append("\nPLATEFORME : ").append(result.platform)
                    append("\nJEU : ").append(result.title.ifBlank { "—" })
                    append("\nTITLE ID : ").append(result.titleId.ifBlank { "—" })
                    append("\nCONTENT ID : ").append(result.contentId.ifBlank { "—" })
                    append("\nVERSION : ").append(result.version.ifBlank { "—" })
                    append("\nFICHIERS : ").append(result.files.size)
                    append("\nTAILLE DES DONNÉES : ").append(humanSize(result.totalBytes))
                    result.details.forEach { append("\n• ").append(it) }
                    result.findings.forEach { append("\n⚠ ").append(it) }
                })
                showArtwork()
                renderTree()
            }
        }
    }
    @Deprecated("Compatibilité avec la structure actuelle du projet")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode==ps3PkgOutputTreePick) {
            val edits=pendingPs3PkgEdits
            val addUris=pendingPs3PkgAddUris
            val source=pendingPs3PkgSource
            pendingPs3PkgEdits=null
            pendingPs3PkgAddUris=emptyMap()
            pendingPs3PkgSource=null
            if(resultCode!=RESULT_OK || edits==null || source==null) return
            val treeUri=data?.data ?: return
            try {
                contentResolver.takePersistableUriPermission(treeUri,Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                rebuildPs3PkgToTree(treeUri,source,edits,addUris)
            } catch(error:Exception) {
                showStyledText("RECONSTRUCTION PKG PS3",error.message ?: "Dossier de sortie inaccessible.",false)
            }
            return
        }
        if(requestCode==fakePkgOutputTreePick) {
            val edits=pendingFakePkgEditsJson
            val outputName=pendingFakePkgOutputName
            val addUris=pendingFakePkgAddUris
            val source=pendingFakePkgSourceUri
            pendingFakePkgEditsJson=null
            pendingFakePkgOutputName=null
            pendingFakePkgAddUris=emptyMap()
            pendingFakePkgSourceUri=null
            if(resultCode!=RESULT_OK || edits==null || outputName==null || source==null) return
            val treeUri=data?.data ?: return
            try {
                contentResolver.takePersistableUriPermission(treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                rebuildFakePkgToTree(treeUri,source,edits,outputName,addUris)
            } catch(error:Exception) {
                showStyledText("RECONSTRUCTION FAKE PKG",error.message ?: "Dossier de sortie inaccessible.",false)
            }
            return
        }
        if(requestCode==pfsRebuildOutputTreePick) {
            if(resultCode!=RESULT_OK) return
            val treeUri=data?.data ?: return
            try {
                contentResolver.takePersistableUriPermission(treeUri,Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                rebuildPfsToTree(treeUri)
            } catch(error:Exception) {
                showStyledText("RECONSTRUCTION FFPFS",error.message ?: "Dossier de sortie inaccessible.",false)
            }
            return
        }
        if(requestCode==directEditorPick) {
            val mode=directEditorMode; val rawPath=directEditorPath
            directEditorMode=null; directEditorPath=null
            val replacement=data?.data
            if(resultCode!=RESULT_OK || mode==null || rawPath==null || replacement==null) return
            try { contentResolver.takePersistableUriPermission(replacement,Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_:Exception) {}
            val pickedName=try { contentResolver.query(replacement,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use { if(it.moveToFirst()) it.getString(0) else null } } catch (_:Exception) { null }
                ?: replacement.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')?.takeIf { it.isNotBlank() }
                ?: "nouveau_fichier.bin"
            val safePickedName=pickedName.replace('/','_').replace('\\','_').replace(':','_').trim()
            if(safePickedName.isBlank() || safePickedName=="." || safePickedName=="..") {
                showStyledText("AJOUT REFUSÉ","Le nom du fichier sélectionné n'est pas valide.",false)
                return
            }
            val path=if(rawPath.isBlank() || rawPath.endsWith("/")) listOf(rawPath.trim('/'),safePickedName).filter { it.isNotBlank() }.joinToString("/") else rawPath
            if(path.split('/').any { it.isBlank() || it=="." || it==".." }) {
                showStyledText("AJOUT REFUSÉ","Le chemin interne contient un segment invalide.",false)
                return
            }
            val source=selectedUri ?: return
            if(mode=="ps3_pkg_rebuild_add" || mode=="ps3_pkg_rebuild_replace") {
                val operation=if(mode=="ps3_pkg_rebuild_add") "add" else "replace"
                val edits=org.json.JSONArray().put(org.json.JSONObject().put("op",operation).put("to",path)).toString()
                val title=if(operation=="add") "AJOUTER DANS UN NOUVEAU PKG PS3" else "REMPLACER DANS UN NOUVEAU PKG PS3"
                queueOrStartPs3PkgEdit(edits,source,replacement)
            } else if(mode=="pkg_rebuild_add") {
                val addPath="flink://8f31a9d2c4e647b0a15d9c3e7f2a6b40/__add__/payload.bin"
                val edits=org.json.JSONArray().put(org.json.JSONObject()
                    .put("op","add").put("from",addPath).put("to",path)).toString()
                queueOrStartFakePkgEdit(edits,source,replacement)
            } else if(mode=="pkg_rebuild_replace") {
                val addPath="flink://8f31a9d2c4e647b0a15d9c3e7f2a6b40/__add__/payload.bin"
                val edits=org.json.JSONArray().put(org.json.JSONObject()
                    .put("op","replace").put("from",addPath).put("to",path)).toString()
                queueOrStartFakePkgEdit(edits,source,replacement)
            } else if(mode=="ffpkg_add") showStyledChoices("AJOUT UFS2 DÉFINITIF — IMAGE MODIFIÉE SUR PLACE\nLes métadonnées d'allocation UFS2 seront mises à jour. Continuer ?",listOf("ANNULER","CONFIRMER L'AJOUT")) { selected ->
                if(selected==1) runDirectEditorTask("AJOUT FFPKG") { report ->
                    val result=FfpkgInPlaceEditor(this,source) { done,total,stage -> report(done,total,stage) }.addFileByPath(path,replacement)
                    "Fichier "+path+" ajouté dans l'image UFS2. "+result.length+" octets ; "+result.segmentCount+" écritures. Les groupes cylindriques, bitmaps et compteurs d'allocation sont actualisés."
                }
            }
            else if(mode=="ffpkg") showStyledChoices("REMPLACEMENT FFPKG DÉFINITIF\nLe système de fichiers ou le package peut devenir inutilisable. Continuer ?",listOf("ANNULER","JE CONFIRME LE REMPLACEMENT")) { selected ->
                if(selected==1) runDirectEditorTask("REMPLACEMENT FFPKG") { report ->
                    val result=FfpkgInPlaceEditor(this,source) { done,total,stage -> report(done,total,stage) }.replaceFileByPath(path,replacement)
                    "Fichier "+path+" remplacé directement dans la source. "+result.length+" octets ; "+result.segmentCount+" écritures. Les éventuels hashes ou manifestes externes ne sont pas recalculés."
                }
            }
            else if(mode=="exfat_add") showStyledChoices("AJOUT exFAT : ALLOCATION CONTIGUË NoFatChain — VOLUME MODIFIÉ SUR PLACE",listOf("ANNULER","CONFIRMER L'AJOUT")) { selected ->
                if(selected==1) runDirectEditorTask("AJOUT exFAT") { report ->
                    val result=ExfatPathEditor(this,source,selectedExfatPartitionOffset,selectedExfatPartitionLength) { done,total,stage -> report(done,total,stage) }.addPath(path,replacement)
                    "Fichier "+path+" ajouté directement dans le volume exFAT. "+result.bytes+" octets ; "+result.clusters+" clusters alloués. Bitmap, checksum de répertoire et PercentInUse actualisés."
                }
            }
            else if(mode=="exfat") showStyledChoices("REMPLACEMENT exFAT DÉFINITIF\nLe volume ou les données peuvent être corrompus. Continuer ?",listOf("ANNULER","JE CONFIRME LE REMPLACEMENT")) { selected ->
                if(selected==1) runDirectEditorTask("REMPLACEMENT exFAT") { report ->
                    val result=ExfatPathEditor(this,source,selectedExfatPartitionOffset,selectedExfatPartitionLength) { done,total,stage -> report(done,total,stage) }.replacePath(path,replacement)
                    "Fichier "+path+" remplacé directement dans le volume exFAT. "+result.length+" octets ; "+result.segmentCount+" segments."
                }
            }
            else if(mode=="ffpfs_add") {
                if(pendingPfsRebuildAdds.isNotEmpty()) {
                    enqueuePfsRebuildAdd(path,replacement)
                } else showStyledChoices("AJOUT PFS DÉFINITIF — IMAGE MODIFIÉE SUR PLACE\nUn inode et une plage contiguë libérés seront réutilisés. Continuer ?",listOf("ANNULER","CONFIRMER L'AJOUT")) { selected ->
                    if(selected==1) runDirectEditorTask("AJOUT FFPFS",onFailure={ message ->
                        if(message.contains("no free contiguous run or directory entry space",true) ||
                            message.contains("no free entry space",true) ||
                            message.contains("keeps every file in one run",true) ||
                            message.contains("convert it to .exfat or .ffpkg to add files",true) ||
                            (message.contains("PFS",true) && message.contains("no free",true))) {
                            if(enqueuePfsRebuildAdd(path,replacement) && !pfsRebuildNoticeShown) {
                                pfsRebuildNoticeShown=true
                                showStyledChoices("RECONSTRUCTION FFPFS NÉCESSAIRE\nL'ajout direct manque d'espace contigu ou de place dans le répertoire. Le fichier est conservé en attente. Tu peux continuer les modifications puis reconstruire une nouvelle image, sans toucher à l'original.",listOf("CONTINUER LES MODIFICATIONS","RECONSTRUIRE MAINTENANT")) { action ->
                                    if(action==1) startPfsRebuild()
                                }
                            } else if(pendingPfsRebuildAdds.isNotEmpty() && pendingPfsRebuildSource==selectedUri) {
                                treeStatus.text="RECONSTRUCTION EN ATTENTE • "+pendingPfsRebuildAdds.size+" fichier(s) • utilise RECONSTRUIRE LE FFPFS quand tu as terminé"
                            }
                        } else showStyledText("AJOUT FFPFS REFUSÉ",message,false)
                    }) { report ->
                        val result=PfsInPlaceEditor(this,source) { done,total,stage -> report(done,total,stage) }.addFileByPath(path,replacement)
                        "Fichier "+path+" ajouté dans l'image PFS. "+result.length+" octets ; "+result.segmentCount+" écritures. L'inode et les blocs sont alloués depuis l'espace libéré."
                    }
                }
            }
            else if(mode=="ffpfs") showStyledChoices("REMPLACEMENT PFS DÉFINITIF • CRC / MANIFESTES NON MIS À JOUR\nLe package peut devenir inutilisable. Continuer ?",listOf("ANNULER","JE CONFIRME LE REMPLACEMENT")) { selected ->
                if(selected==1) runDirectEditorTask("REMPLACEMENT FFPFS") { report ->
                    val result=PfsInPlaceEditor(this,source) { done,total,stage -> report(done,total,stage) }.replaceFileByPath(path,replacement)
                    "Fichier "+path+" remplacé dans l'image PFS. "+result.length+" octets ; "+result.segmentCount+" écritures. Les blocs ont été réalloués si la nouvelle taille l'exigeait. Les CRC et manifestes externes ne sont pas recalculés."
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
            showStyledChoices(if(mode=="add") "AJOUT DIRECT DANS LE DUMP" else "REMPLACEMENT DÉFINITIF DANS LE DUMP\nLe dump peut devenir inutilisable ou corrompu. Continuer ?",listOf("ANNULER","JE CONFIRME L'ÉCRITURE")) { selected ->
                if(selected==1) runDirectEditorTask("ÉDITION DIRECTE DU DUMP") { report ->
                    val editor=SafDumpInPlaceEditor(this,treeUri) { done,total,stage -> report(done,total,stage) }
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
            val directories = pendingBatchDirectories.orEmpty()
            val source = pendingBatchSource
            val extension = pendingBatchExtension
            val generation = pendingBatchGeneration
            pendingBatchEntries = null
            pendingBatchDirectories = null
            pendingBatchSource = null
            pendingBatchExtension = null
            pendingBatchGeneration = null
            if (resultCode == RESULT_OK && entries != null && source != null && extension != null && generation != null) {
                val destinationTree = data?.data ?: return
                try { contentResolver.takePersistableUriPermission(destinationTree,Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } catch (_:Exception) {}
                exportBatchToTree(destinationTree,entries,directories,source,extension,generation)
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
        if(requestCode==dumpFolderPick) {
            if(resultCode==RESULT_OK) data?.data?.let { inspectDumpFolder(it) }
            return
        }
        if(requestCode!=7412 || resultCode!=RESULT_OK) return
        val uri=data?.data ?: return
        val accessFlags=(data?.flags ?: 0) and
            (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val persistableFlags=if(accessFlags!=0) accessFlags else Intent.FLAG_GRANT_READ_URI_PERMISSION
        try { contentResolver.takePersistableUriPermission(uri,persistableFlags) } catch (_:Exception) {}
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
            val inspectionAttempt=runCatching { DumpForgeInspector.inspectFile(this,uri,sourceExt) }
            val result=inspectionAttempt.getOrNull()
            // Le lecteur Dump Forge ne remonte pas toujours les dossiers PFS vides.
            // Relire directement la table d'inodes pour compléter l'arborescence FFPFS.
            val treeInfo=if(result!=null && sourceExt=="ffpfs") {
                val pfsDirectoryAttempt=runCatching { PfsInPlaceEditor(this,uri).listDirectories() }
                val pfsDirectories=pfsDirectoryAttempt.getOrDefault(emptyList())
                val pfsWarning=pfsDirectoryAttempt.exceptionOrNull()?.let {
                    "Indexation complémentaire des dossiers PFS échouée : ${it.message ?: "erreur inconnue"}. L'arborescence peut être incomplète."
                }
                result.copy(
                    emptyDirs=(result.emptyDirs+pfsDirectories).distinct(),
                    findings=result.findings+listOfNotNull(pfsWarning)
                )
            } else result
            val inspectionError=inspectionAttempt.exceptionOrNull()?.message
            val otherFormatInfo=if(result==null && (sourceExt=="ffpkg" || sourceExt=="ffpfs" || sourceExt=="exfat")) {
                val otherInspector=try { OtherFormatInspector(this,uri) } catch (_:Exception) { null }
                if(otherInspector==null) null else try { otherInspector.inspect(sourceExt) }
                    catch (_:Exception) { null }
                    finally { otherInspector.close() }
            } else null
            val indexAttempt=runCatching { treeInfo?.let { buildTreeIndex(it) } }
            val index=indexAttempt.getOrNull()
            val indexError=indexAttempt.exceptionOrNull()?.message
            val classification=if(result!=null && index!=null) runCatching { classifyPackage(uri,sourceExt) }.getOrDefault("") else ""
            runOnUiThread {
                if(isFinishing || isDestroyed || generation!=inspectionGeneration) return@runOnUiThread
                analysisPulseAnimator?.cancel(); analysisPulseAnimator=null
                analysisStatus.visibility=View.GONE
                analysisProgress.visibility=View.GONE
                if(result==null || index==null) {
                    inspection=null
                    treeEntries=emptyList()
                    childrenByParent=emptyMap()
                    tree.removeAllViews()
                    if(result!=null && index==null) {
                        treeStatus.text="ÉCHEC DE CONSTRUCTION DE L'ARBORESCENCE"
                        val detail=indexError?.takeIf { it.isNotBlank() } ?: "Le lecteur a retourné un index qui n'a pas pu être converti en arbre exploitable."
                        metadata.text=styledInfo("LECTEUR : " + sourceExt.uppercase(Locale.ROOT) + "\nINDEX NATIF REÇU MAIS ARBORESCENCE INVALIDE\n\nDÉTAIL TECHNIQUE : " + detail + "\n\nAucun arbre vide ne sera affiché comme résultat valide.")
                    } else if(otherFormatInfo!=null) {
                        treeStatus.text="IMAGE RECONNUE • EN-TÊTE VALIDÉ • ARBORESCENCE NON INDEXÉE"
                        val readerFailure=inspectionError?.takeIf { it.isNotBlank() }?.let { "\n\nÉCHEC DU LECTEUR COMPLET : "+it }.orEmpty()
                        metadata.text=styledInfo("FORMAT : "+sourceExt.uppercase(Locale.ROOT)+"\nEN-TÊTE NATIF VALIDÉ\n"+otherFormatInfo.toString(2)+"\n\nL'éditeur direct reste disponible. Cette vue ne prétend pas afficher tous les fichiers internes."+readerFailure)
                    } else {
                        treeStatus.text="INSPECTION IMPOSSIBLE"
                        val baseError=if(sourceExt=="exfat") "Volume exFAT invalide, illisible ou non pris en charge." else "Package chiffré, illisible ou non pris en charge."
                        metadata.text=styledInfo(baseError + (inspectionError?.takeIf { it.isNotBlank() }?.let { "\n\nDÉTAIL TECHNIQUE : $it" } ?: ""))
                    }
                    return@runOnUiThread
                }
                inspection=treeInfo
                treeRootAddButton?.visibility=if(canModifySelectedContainer()) View.VISIBLE else View.GONE
                indexedTrophies=result.files.filter { it.readable && isTrophyFile(it.path) }
                indexedActivities=result.files.filter { it.readable && isActivityFile(it.path) }
                indexedExecutables=result.files.filter { it.readable && isExecutableFile(it.path) }
                treeEntries=index.first
                childrenByParent=index.second
                val indexedFiles=treeEntries.count { !it.directory }
                val indexedDirs=treeEntries.count { it.directory }
                val sourceFiles=result.files.size
                val unreadableFiles=result.files.count { !it.readable || it.size<0L }
                val duplicateCount=(sourceFiles-indexedFiles).coerceAtLeast(0)
                val ps3CanRebuild = sourceExt=="pkg" && selectedUri?.let { isSelectedPs3DebugPackage(it) } == true
                treeStatus.text=if(result.platform=="PS3") {
                    val integrity=if(unreadableFiles>0) "INDEX PS3 PARTIEL • $unreadableFiles ENTRÉE(S) NON LISIBLE(S)" else "INDEX PS3 VALIDÉ"
                    if(sourceFiles>0 && ps3CanRebuild) "$integrity • $sourceFiles FICHIERS • RECONSTRUCTION DEBUG DISPONIBLE"
                    else if(sourceFiles>0) "$integrity • $sourceFiles FICHIERS • RETAIL SIGNÉ : LECTURE / EXTRACTION"
                    else "INDEX PS3 INDISPONIBLE • MÉTADONNÉES UNIQUEMENT • EXTRACTION INDISPONIBLE"
                } else if(isEncryptedPkgTree()) {
                    "INDEX INTERNE DU PKG  •  "+sourceFiles+" FICHIERS"+(if(unreadableFiles>0) "  •  $unreadableFiles NON LISIBLE(S)" else "")+"  •  APERÇU / EXTRACTION  •  MODIFICATION INTERNE NON DISPONIBLE"
                } else {
                    localizedInspectorText("INDEX DUMP FORGE")+"  •  $sourceFiles "+menuText("entrées source","source entries","entradas de origen","entradas de origem","Quelleinträge")+"  •  $indexedFiles "+menuText("fichiers affichés","displayed files","archivos mostrados","ficheiros apresentados","angezeigte Dateien")+"  •  $indexedDirs "+menuText("dossiers","folders","carpetas","pastas","Ordner")+
                        (if(unreadableFiles>0) "  •  $unreadableFiles entrée(s) non lisible(s)" else "")+
                        if(duplicateCount>0) "  •  $duplicateCount entrée(s) non affichée(s)" else ""
                }
                // Ouvrir toute la hiérarchie dès le chargement : aucun fichier n'est
                // caché derrière un dossier replié. Le rendu reste progressif par lots.
                expanded.clear()
                expanded.addAll(treeEntries.filter { it.directory }.map { it.path })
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
        fun normalize(path:String)=path.replace('\\','/').trim('/').replace(Regex("/+"),"/")
        fun logicalPath(raw:String):String = normalize(raw)
        // Conserver chaque entrée native, y compris les doublons et les fichiers de 0 octet.
        val fileEntries=mutableListOf<TreeEntry>()
        data.files.forEach { file ->
            val raw=normalize(file.path)
            val logical=logicalPath(raw)
            if(logical.isNotEmpty()) fileEntries += TreeEntry(logical,false,file.size,raw,file.offset,file.readable)
        }
        val dirsByPath=linkedMapOf<String,String>()
        fun addDirectoryAndParents(path:String) {
            if(path.isEmpty()) return
            val parts=path.split('/')
            for(i in 1..parts.size) {
                val directory=parts.take(i).joinToString("/")
                dirsByPath.putIfAbsent(directory,directory)
            }
        }
        fileEntries.forEach { entry ->
            val parent=entry.path.substringBeforeLast('/',"")
            if(parent.isNotEmpty()) addDirectoryAndParents(parent)
        }
        data.emptyDirs.forEach { raw ->
            val logical=logicalPath(raw)
            if(logical.isNotEmpty()) addDirectoryAndParents(logical)
        }
        // Un chemin ne peut pas représenter simultanément un fichier et un dossier.
        // Refuser ces index ambigus plutôt que d'afficher une arborescence trompeuse.
        val filePaths=fileEntries.map { it.path }.toSet()
        val directoryPaths=dirsByPath.keys
        val collisions=filePaths.intersect(directoryPaths)
        if(collisions.isNotEmpty()) {
            throw IllegalStateException(
                "Conflit fichier/dossier dans l'index du package : ${collisions.sorted().take(5).joinToString(", ")}"
            )
        }
        fileEntries.forEach { entry ->
            val parts=entry.path.split('/')
            for(index in 1 until parts.size) {
                val parent=parts.take(index).joinToString("/")
                if(parent in filePaths) {
                    throw IllegalStateException(
                        "Le fichier $parent empêche la construction du dossier parent de ${entry.path}"
                    )
                }
            }
        }
        val canonicalFiles=fileEntries.map { entry ->
            val parts=entry.path.split('/')
            val canonicalPath=parts.mapIndexed { index,part ->
                if(index==parts.lastIndex) part
                else {
                    val parent=parts.take(index+1).joinToString("/")
                    dirsByPath[parent] ?: parent
                }
            }.joinToString("/")
            TreeEntry(canonicalPath,false,entry.size,entry.rawPath,entry.sourceOffset,entry.readable)
        }
        val entries=dirsByPath.values.map { TreeEntry(it,true,0L,it) }+canonicalFiles
        val sorted=entries.sortedWith(compareBy<TreeEntry>({ !it.directory },{ it.path.substringAfterLast('/').lowercase(Locale.ROOT) },{it.path},{it.sourceOffset},{it.readable}))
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
        pendingTreeRows=rows
        renderedTreeRows=0

        // La racine est un dossier à part entière : son bouton Ajouter reste ici,
        // tandis que chaque dossier interne possède son propre bouton.
        if(filter.isEmpty()) {
            val rootRow=LinearLayout(this).apply {
                orientation=LinearLayout.HORIZONTAL
                gravity=Gravity.CENTER_VERTICAL
                setPadding(dp(8),dp(6),dp(8),dp(6))
                background=GradientDrawable().apply {
                    val accent=themeColors().second
                    setColor(Color.argb(45,Color.red(accent),Color.green(accent),Color.blue(accent)))
                    cornerRadius=dp(9).toFloat()
                    setStroke(dp(1),Color.argb(90,Color.red(accent),Color.green(accent),Color.blue(accent)))
                }
            }
            rootRow.addView(TextView(this).apply {
                text="📁  RACINE DU PACKAGE"
                textSize=12f
                setTextColor(themeColors().second)
                typeface=Typeface.DEFAULT_BOLD
            },LinearLayout.LayoutParams(0,dp(36),1f))
            if(canModifySelectedContainer()) {
                rootRow.addView(hubButton("＋ AJOUTER","primary",true) { showAddOptions("") },
                    LinearLayout.LayoutParams(dp(124),dp(44)))
            } else if(selectedExtension.equals("pkg",ignoreCase=true)) {
                rootRow.addView(hubButton("EXTRAIRE TOUT","primary",true) { selectAllReadableForExport() },
                    LinearLayout.LayoutParams(dp(132),dp(44)))
            }
            tree.addView(rootRow,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(6) })
        }
        if(rows.isEmpty()) {
            val empty=TextView(this).apply {
                text=if(filter.isEmpty()) "Aucun fichier indexé." else "Aucun résultat."
                textSize=12f
                setTextColor(themeColors().fourth)
                setPadding(dp(8),dp(14),dp(8),dp(14))
            }
            tree.addView(empty)
            return
        }
        appendTreeRows()
    }

    /** Ajoute les lignes par lots : aucun dossier/fichier indexé n'est abandonné,
     * mais l'interface ne crée que quelques centaines de vues à la fois. */
    private fun appendTreeRows() {
        if(!::tree.isInitialized || renderedTreeRows>=pendingTreeRows.size) return
        val end=(renderedTreeRows+treeRenderChunkSize).coerceAtMost(pendingTreeRows.size)
        for(rowIndex in renderedTreeRows until end) {
            val (entry,depth)=pendingTreeRows[rowIndex]
            val isDir=entry.directory
            val row=LinearLayout(this).apply {
                orientation=LinearLayout.HORIZONTAL
                gravity=Gravity.CENTER_VERTICAL
                setPadding(dp(8)+dp(depth*13),dp(8),dp(8),dp(8))
                clipChildren=false
                clipToPadding=false
                val p=themeColors()
                background=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(
                        if(isDir) Color.argb(105,Color.red(p.second),Color.green(p.second),Color.blue(p.second))
                        else Color.argb(48,Color.red(p.third),Color.green(p.third),Color.blue(p.third)),
                        Color.argb(22,255,255,255)
                    )).apply {
                    cornerRadius=dp(9).toFloat()
                    setStroke(dp(1),if(isDir) Color.argb(125,Color.red(p.second),Color.green(p.second),Color.blue(p.second)) else Color.argb(45,255,255,255))
                }
            }
            val selection=CheckBox(this).apply {
                isChecked=selectedForBatch.containsKey(treeEntryKey(entry))
                buttonTintList=android.content.res.ColorStateList.valueOf(themeColors().second)
                contentDescription="Sélectionner "+entry.path
                setOnCheckedChangeListener { _,checked ->
                    if(checked) selectedForBatch[treeEntryKey(entry)]=entry else selectedForBatch.remove(treeEntryKey(entry))
                    treeStatus.text=localizedInspectorText("Sélection pour extraction : ")+selectedForBatch.size
                }
            }
            val icon=TextView(this).apply {
                text=if(isDir) (if(entry.path in expanded) "▾ 📁" else "▸ 📁")
                    else if(entry.path.substringAfterLast('.').lowercase(Locale.ROOT) in setOf("png","jpg","jpeg","webp","bmp")) "🖼" else "📄"
                textSize=13f
                setPadding(0,0,dp(8),0)
            }
            val name=TextView(this).apply {
                text=entry.path.substringAfterLast('/')+(if(isDir) "" else if(entry.size<0L) "  ·  "+localizedInspectorText("Taille inconnue").uppercase(Locale.ROOT) else "  ·  "+humanSize(entry.size))
                textSize=12f
                setTextColor(if(isDir) themeColors().second else themeColors().third)
                typeface=if(isDir) Typeface.DEFAULT_BOLD else Typeface.MONOSPACE
                maxLines=2
                ellipsize=android.text.TextUtils.TruncateAt.END
            }
            row.addView(selection,LinearLayout.LayoutParams(dp(34),dp(40)))
            row.addView(icon)
            row.addView(name,LinearLayout.LayoutParams(0,-2,1f))
            val extension=selectedExtension.lowercase(Locale.ROOT).removePrefix(".")
            val supportsAdd=extension in setOf("pkg","exfat","ffpkg","ffpfs") && canModifySelectedContainer()
            if(isDir && supportsAdd) {
                row.addView(hubButton("＋ AJOUTER","primary",true) { showAddOptions(entry.path) },
                    LinearLayout.LayoutParams(dp(124),dp(44)).apply { leftMargin=dp(6) })
            }
            row.setOnClickListener {
                if(isDir && filter.isEmpty()) {
                    if(!expanded.add(entry.path)) expanded.remove(entry.path)
                    renderTree()
                } else if(!isDir) showFileActions(entry)
            }
            row.setOnTouchListener { v,event ->
                if(event.action==MotionEvent.ACTION_DOWN) v.animate().scaleX(.99f).scaleY(.99f).setDuration(55).start()
                else if(event.action==MotionEvent.ACTION_UP || event.action==MotionEvent.ACTION_CANCEL) v.animate().scaleX(1f).scaleY(1f).setDuration(75).start()
                false
            }
            tree.addView(row,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=dp(5) })
            // Pas d'animation par ligne : les gros PKG PS5 restent fluides.
            row.alpha=1f
            row.translationY=0f
        }
        renderedTreeRows=end
    }

    private fun isPs5LihUpdate():Boolean {
        val ext=selectedExtension.lowercase(Locale.ROOT).removePrefix(".")
        if(ext!="pkg") return false
        val source=selectedUri ?: return false
        val header=runCatching { DumpForgeInspector.readSourceRange(this,source,ext,0L,8) }.getOrNull()
            ?: return false
        return header.size>=4 && header.copyOfRange(0,4).toString(Charsets.US_ASCII)=="\u007fLIH"
    }

    /** Fail-closed package classification for the direct editor menu. */
    private fun isSelectedFakePackage(source:Uri,ext:String):Boolean {
        if(ext.lowercase(Locale.ROOT).removePrefix(".")!="pkg") return false
        val verified=runCatching {
            val header=DumpForgeInspector.readSourceRange(this,source,ext,0L,0x1000)
                ?: return@runCatching false
            if(header.size<8) return@runCatching false
            val magic=header.copyOfRange(0,4).toString(Charsets.US_ASCII)
            when(magic) {
                "\u007fCNT" -> {
                    // La classification CNT ne dépend que du champ package_type.
                    // Certains fournisseurs SAF renvoient des lectures courtes : ne pas exiger 0x1000 octets.
                    val type=ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN).getInt(0x04)
                    !EditorFormatSupport.isOfficialPs4Package(type)
                }
                "\u007fFIH" -> {
                    // Pour les PKG PS5 FIH, le marqueur officiel est le byte 0x05.
                    // Le package_type du CNT interne suit les règles PS4 et ne doit pas
                    // invalider un Fake PKG PS5 déjà identifié par son en-tête FIH.
                    if(header.size<0xA8 || EditorFormatSupport.isOfficialPs5Fih(header[5].toInt())) return@runCatching false
                    val cntOffset=ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getLong(0x58)
                    val cntSize=ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getLong(0xA0)
                    val fileSize=PkgInspector.size(this,source)
                    if(cntOffset<0x10000L || cntSize<0x1000L || fileSize<=0L ||
                        cntOffset>fileSize || cntSize>fileSize-cntOffset) return@runCatching false
                    val cnt=DumpForgeInspector.readSourceRange(this,source,ext,cntOffset,8)
                        ?: return@runCatching false
                    cnt.size>=8 && cnt.copyOfRange(0,4).toString(Charsets.US_ASCII)=="\u007fCNT"
                }
                else -> false
            }
        }.getOrDefault(false)
        return verified
    }

    private fun isSelectedPs3DebugPackage(source:Uri):Boolean {
        if(inspection?.platform!="PS3") return false
        return runCatching {
            val header=DumpForgeInspector.readSourceRange(this,source,"pkg",0L,8) ?: return@runCatching false
            if(header.size<8 || header.copyOfRange(0,4).toString(Charsets.ISO_8859_1)!="\u007fPKG") return@runCatching false
            ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN).getShort(4).toInt()==0
        }.getOrDefault(false)
    }

    private fun isEncryptedPkgTree():Boolean {
        val ext=selectedExtension.lowercase(Locale.ROOT).removePrefix(".")
        if(ext!="pkg" || inspection?.platform=="PS3") return false
        val source=selectedUri ?: return true
        // Seuls les PKG fake dont l'en-tête CNT/FIH a été vérifié passent en reconstruction.
        // Les retail, PKG inconnus et formats non classifiés restent strictement en lecture seule.
        return !isSelectedFakePackage(source,ext)
    }

    /** Seuls les PKG DEBUG PS3 et Fake PKG vérifiés exposent des commandes d'édition. */
    private fun canModifySelectedContainer():Boolean {
        val extension=selectedExtension.lowercase(Locale.ROOT).removePrefix(".")
        if(extension!="pkg") return extension in setOf("exfat","ffpkg","ffpfs")
        val source=selectedUri ?: return false
        return if(inspection?.platform=="PS3") isSelectedPs3DebugPackage(source)
            else isSelectedFakePackage(source,"pkg")
    }

    private fun showFileActions(entry:TreeEntry) {
        val label=entry.path.substringAfterLast('/')+" • "+humanSize(entry.size)
        if(!entry.readable) {
            showStyledText("ENTRÉE INDEXÉE",label+"\nCette entrée est conservée dans l'arborescence, mais son chemin ou ses offsets ne permettent pas la lecture ou l'extraction.",false)
            return
        }
        val extension=selectedExtension.lowercase(Locale.ROOT).removePrefix(".")
        val verifiedFakePkg=extension=="pkg" && selectedUri?.let { isSelectedFakePackage(it,"pkg") } == true
        val ps3Rebuildable=extension=="pkg" && selectedUri?.let { isSelectedPs3DebugPackage(it) } == true
        val writable=canModifySelectedContainer()
        val canReplace=writable && (verifiedFakePkg || ps3Rebuildable || extension in setOf("exfat","ffpkg","ffpfs"))
        val canDelete=writable && (verifiedFakePkg || ps3Rebuildable || extension in setOf("exfat","ffpkg","ffpfs"))
        val actions=mutableListOf("👁  APERÇU","📤  EXTRAIRE")
        if(canReplace) actions.add("♻  REMPLACER")
        if(canDelete) actions.add("🗑  SUPPRIMER")
        showStyledChoices(label,actions) { choice ->
            when(actions[choice]) {
                "👁  APERÇU" -> previewFile(entry.path,entry.size,selectedUri,selectedExtension,inspectionGeneration,entry)
                "📤  EXTRAIRE" -> requestSingleFileExport(entry)
                "♻  REMPLACER" -> replaceSelectedTreeFile(entry)
                "🗑  SUPPRIMER" -> deleteSelectedTreeFile(entry)
            }
        }
    }

    private fun replaceSelectedTreeFile(entry:TreeEntry) {
        val source=selectedUri ?: return
        val extension=selectedExtension.lowercase(Locale.ROOT).removePrefix(".")
        if(inspection?.platform=="PS3") {
            if(!isSelectedPs3DebugPackage(source)) {
                showStyledText("REMPLACEMENT PS3","Ce PKG PS3 retail est signé. Sa reconstruction sans signature valide risquerait de créer un package inutilisable.",false)
                return
            }
            pickDirectReplacement("ps3_pkg_rebuild_replace",entry.rawPath)
            return
        }
        if(isEncryptedPkgTree()) {
            showStyledText("REMPLACEMENT NON DISPONIBLE","Ce package est chiffré et ne peut pas être reconstruit avec ce moteur.",false)
            return
        }
        val mode=when(extension) {
            "pkg" -> if(isSelectedFakePackage(source,"pkg")) "pkg_rebuild_replace" else null
            "exfat" -> "exfat"
            "ffpkg" -> "ffpkg"
            "ffpfs" -> "ffpfs"
            else -> null
        }
        if(mode==null) {
            showStyledText("REMPLACEMENT NON DISPONIBLE","Le remplacement interne n'est pas pris en charge pour ce format.",false)
            return
        }
        if(mode=="exfat") {
            val partition=detectExfatPartition(source,selectedExtension)
            if(partition==null) {
                showStyledText("REMPLACEMENT exFAT","Aucun volume exFAT valide n'a été détecté.",false)
                return
            }
            selectedExfatPartitionOffset=partition.first
            selectedExfatPartitionLength=partition.second
        }
        pickDirectReplacement(mode,entry.rawPath)
    }

    private fun removeTreeEntryFromUi(entry:TreeEntry) {
        val removed=treeEntries.filter { it.path==entry.path || it.path.startsWith(entry.path.trimEnd('/')+"/") }
        if(removed.isEmpty()) return
        val removedPaths=removed.map { it.path }.toSet()
        treeEntries=treeEntries.filterNot { it.path in removedPaths }
        inspection=inspection?.let { current ->
            val remainingFiles=current.files.filterNot { file ->
                file.path in removedPaths || removedPaths.any { path -> file.path.startsWith(path.trimEnd('/')+"/") }
            }
            val removedBytes=current.files.filterNot { it in remainingFiles }.sumOf { it.size.coerceAtLeast(0L) }
            current.copy(
                files=remainingFiles,
                totalBytes=(current.totalBytes-removedBytes).coerceAtLeast(0L),
                emptyDirs=current.emptyDirs.filterNot { path ->
                    path in removedPaths || removedPaths.any { parent -> path.startsWith(parent.trimEnd('/')+"/") }
                }
            )
        }
        indexedTrophies=inspection?.files?.filter { it.readable && isTrophyFile(it.path) }.orEmpty()
        indexedActivities=inspection?.files?.filter { it.readable && isActivityFile(it.path) }.orEmpty()
        indexedExecutables=inspection?.files?.filter { it.readable && isExecutableFile(it.path) }.orEmpty()
        selectedForBatch.entries.removeAll { selected -> selected.value.path in removedPaths || removedPaths.any { parent -> selected.value.path.startsWith(parent.trimEnd('/')+"/") } }
        expanded.removeAll(removedPaths)
        childrenByParent=treeEntries.groupBy { it.path.substringBeforeLast('/',"") }
        val files=treeEntries.count { !it.directory }
        val dirs=treeEntries.count { it.directory }
        treeStatus.text="INDEX ACTUALISÉ  •  $files fichiers  •  $dirs dossiers"
        renderTree()
    }

    private fun deleteSelectedTreeFile(entry:TreeEntry) {
        if(inspection?.platform=="PS3") {
            val source=selectedUri ?: return
            if(!isSelectedPs3DebugPackage(source)) {
                showStyledText("SUPPRESSION PS3","Ce PKG PS3 retail est signé. Une reconstruction sans signature valide pourrait le rendre inutilisable.",false)
                return
            }
            queueOrStartPs3PkgEdit(org.json.JSONArray().put(org.json.JSONObject().put("op","delete").put("path",entry.rawPath)).toString(),source)
            return
        }
        if(isEncryptedPkgTree()) {
            showStyledText("SUPPRESSION INTERNE PS4 / PS5","Le système de fichiers interne du PKG est chiffré et signé. La suppression nécessite une reconstruction complète du conteneur.",false)
            return
        }
        val source=selectedUri ?: return
        val mode=when(selectedExtension.lowercase(Locale.ROOT).removePrefix(".")) {
            "pkg" -> if(isSelectedFakePackage(source,"pkg")) "pkg_rebuild" else null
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
        showStyledChoices("SUPPRESSION DÉFINITIVE : « "+entry.path+" »\nCette opération peut corrompre le package ou rendre le jeu inutilisable. Continuer ?",listOf("ANNULER","JE CONFIRME LA SUPPRESSION")) { choice ->
            if(choice==1) {
                if(mode=="pkg_rebuild") {
                    queueOrStartFakePkgEdit(
                        org.json.JSONArray().put(org.json.JSONObject().put("op","delete").put("path",entry.rawPath)).toString(),
                        source
                    )
                } else runDirectEditorTask("SUPPRESSION",onSuccess={ removeTreeEntryFromUi(entry) }) { report ->
                    when(mode) {
                    "ffpkg" -> {
                        val result=FfpkgInPlaceEditor(this,source) { done,total,stage -> report(done,total,stage) }.deleteFileByPath(entry.rawPath)
                        "Entrée "+entry.rawPath+" retirée du répertoire UFS2 ; son inode et ses blocs sont rendus à l’allocateur."
                    }
                    "exfat" -> {
                        val result=ExfatPathEditor(this,source,selectedExfatPartitionOffset,selectedExfatPartitionLength) { done,total,stage -> report(done,total,stage) }.deletePath(entry.rawPath)
                        "Fichier supprimé : "+entry.rawPath+" ; clusters libérés : "+result.clustersReclaimed+"."
                    }
                    "ffpfs" -> {
                        val result=PfsInPlaceEditor(this,source) { done,total,stage -> report(done,total,stage) }.deleteFileByPath(entry.rawPath)
                        "Entrée "+entry.rawPath+" retirée du répertoire PFS ; son inode et son étendue de blocs sont libérés pour les prochaines allocations."
                    }
                    else -> throw IOException("Format non pris en charge")
                    }
                }
            }
        }
    }

    private fun createPs3PkgDirectory(targetDirectory:String) {
        val folder=targetDirectory.replace(92.toChar(),'/').trim('/')
        val initial=if(folder.isBlank()) "" else "$folder/"
        promptDirectPath("CHEMIN DU NOUVEAU DOSSIER PS3",initial) { path ->
            val normalized=path.replace(92.toChar(),'/').trim('/')
            if(normalized.isBlank() || normalized==folder) {
                showStyledText("CRÉER UN DOSSIER PS3","Indique le nom du dossier.",false)
            } else {
                val source=selectedUri ?: return@promptDirectPath
                queueOrStartPs3PkgEdit(org.json.JSONArray().put(org.json.JSONObject().put("op","mkdir").put("to",normalized)).toString(),source)
            }
        }
    }

    private fun pkgEditDescription(editsJson:String):String {
        val edits=org.json.JSONArray(editsJson)
        val edit=edits.optJSONObject(edits.length()-1) ?: return "Modification du package"
        val operation=edit.optString("op")
        val path=edit.optString("to").ifBlank { edit.optString("path") }
        val label=when(operation) {
            "add" -> "AJOUT"
            "replace" -> "REMPLACEMENT"
            "delete" -> "SUPPRESSION"
            "mkdir" -> "CRÉATION DE DOSSIER"
            "rename" -> "RENOMMAGE"
            else -> "MODIFICATION"
        }
        return if(path.isBlank()) label else "$label : « $path »"
    }

    private fun mergeEditJson(existing:String?,incoming:String):String {
        val merged=org.json.JSONArray()
        val seen=HashSet<String>()
        fun appendUnique(edit:org.json.JSONObject) {
            val operation=edit.optString("op")
            val path=edit.optString("to").ifBlank { edit.optString("path") }
            val from=edit.optString("from")
            val key="$operation|$from|$path"
            if(seen.add(key)) merged.put(edit)
        }
        if(!existing.isNullOrBlank()) {
            val old=org.json.JSONArray(existing)
            for(i in 0 until old.length()) old.optJSONObject(i)?.let(::appendUnique)
        }
        val next=org.json.JSONArray(incoming)
        for(i in 0 until next.length()) next.optJSONObject(i)?.let(::appendUnique)
        return merged.toString()
    }

    private fun bindPayloadToEdits(editsJson:String,payloadKey:String,fakePkg:Boolean):String {
        val edits=org.json.JSONArray(editsJson)
        var payloadOperations=0
        for(index in 0 until edits.length()) {
            val edit=edits.optJSONObject(index) ?: continue
            if(edit.optString("op")=="add" || edit.optString("op")=="replace") {
                val from=if(fakePkg) "flink://8f31a9d2c4e647b0a15d9c3e7f2a6b40/__add__/$payloadKey" else payloadKey
                edit.put("from",from)
                payloadOperations++
            }
        }
        if(payloadOperations!=1) throw IOException("Une seule opération d'ajout/remplacement est attendue par fichier sélectionné.")
        return edits.toString()
    }

    private fun queueOrStartPs3PkgEdit(editsJson:String,source:Uri,addUri:Uri?=null) {
        if(queuedPs3PkgSource!=null && queuedPs3PkgSource!=source) {
            showStyledText("MODIFICATIONS PS3 EN ATTENTE","Termine ou annule les modifications en attente avant de changer de PKG.",false)
            return
        }
        val payloads=linkedMapOf<String,Uri>().apply { putAll(queuedPs3PkgAddUris) }
        var incoming=editsJson
        if(addUri!=null) {
            val key="payload_${payloads.size}"
            incoming=runCatching { bindPayloadToEdits(editsJson,key,false) }.getOrElse {
                showStyledText("FICHIER PS3 INVALIDE",it.message ?: "Opération invalide.",false); return
            }
            payloads[key]=addUri
        }
        val combined=runCatching { mergeEditJson(queuedPs3PkgEditsJson,incoming) }.getOrElse {
            showStyledText("MODIFICATION PS3 INVALIDE",it.message ?: "Opération invalide.",false); return
        }
        val description=pkgEditDescription(editsJson)
        showStyledChoices(description+"\nLe PKG original restera intact. Tu peux continuer à modifier l'arborescence avant de créer le nouveau package.",listOf("ANNULER","CONTINUER LES MODIFICATIONS","RECONSTRUIRE LE PKG")) { choice ->
            when(choice) {
                1 -> {
                    queuedPs3PkgEditsJson=combined
                    queuedPs3PkgAddUris=payloads
                    queuedPs3PkgSource=source
                    treeStatus.text="MODIFICATIONS PS3 EN ATTENTE • ${org.json.JSONArray(combined).length()} opération(s)"
                    rebuildActionStrip()
                }
                2 -> {
                    queuedPs3PkgEditsJson=combined
                    queuedPs3PkgAddUris=payloads
                    queuedPs3PkgSource=source
                    rebuildActionStrip()
                    beginPs3PkgRebuild(combined,source,payloads)
                }
            }
        }
    }

    private fun queueOrStartFakePkgEdit(editsJson:String,source:Uri,addUri:Uri?=null) {
        if(queuedFakePkgSource!=null && queuedFakePkgSource!=source) {
            showStyledText("MODIFICATIONS FAKE PKG EN ATTENTE","Termine ou annule les modifications en attente avant de changer de PKG.",false)
            return
        }
        val payloads=linkedMapOf<String,Uri>().apply { putAll(queuedFakePkgAddUris) }
        var incoming=editsJson
        if(addUri!=null) {
            val key="payload_${payloads.size}.bin"
            incoming=runCatching { bindPayloadToEdits(editsJson,key,true) }.getOrElse {
                showStyledText("FICHIER FAKE PKG INVALIDE",it.message ?: "Opération invalide.",false); return
            }
            payloads[key]=addUri
        }
        val combined=runCatching { mergeEditJson(queuedFakePkgEditsJson,incoming) }.getOrElse {
            showStyledText("MODIFICATION FAKE PKG INVALIDE",it.message ?: "Opération invalide.",false); return
        }
        val description=pkgEditDescription(editsJson)
        showStyledChoices(description+"\nLe package original restera intact. Tu peux continuer à modifier l'arborescence avant de créer le nouveau package.",listOf("ANNULER","CONTINUER LES MODIFICATIONS","RECONSTRUIRE LE PKG")) { choice ->
            when(choice) {
                1 -> {
                    queuedFakePkgEditsJson=combined
                    queuedFakePkgAddUris=payloads
                    queuedFakePkgSource=source
                    treeStatus.text="MODIFICATIONS FAKE PKG EN ATTENTE • ${org.json.JSONArray(combined).length()} opération(s)"
                    rebuildActionStrip()
                }
                2 -> {
                    queuedFakePkgEditsJson=combined
                    queuedFakePkgAddUris=payloads
                    queuedFakePkgSource=source
                    rebuildActionStrip()
                    beginFakePkgRebuild(combined,source,payloads)
                }
            }
        }
    }

    private fun beginPs3PkgRebuild(editsJson:String,source:Uri,addUris:Map<String,Uri> = emptyMap()) {
        if(!isSelectedPs3DebugPackage(source)) throw IOException("Seuls les PKG PS3 DEBUG/homebrew peuvent être reconstruits sans signature retail.")
        if(selectedUri!=source) throw IOException("Le PKG PS3 sélectionné a changé ; recharge le package avant de reconstruire.")
        pendingPs3PkgEdits=editsJson
        pendingPs3PkgAddUris=addUris
        pendingPs3PkgSource=source
        val intent=Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent,ps3PkgOutputTreePick)
    }

    private fun rebuildPs3PkgToTree(treeUri:Uri,source:Uri,editsJson:String,addUris:Map<String,Uri>) {
        if(selectedUri!=source) throw IOException("Le PKG PS3 sélectionné a changé ; reconstruction annulée.")
        if(!isSelectedPs3DebugPackage(source)) throw IOException("Le PKG source n'est plus un package DEBUG PS3.")
        val root=DocumentFile.fromTreeUri(this,treeUri) ?: throw IOException("Dossier de sortie inaccessible.")
        val sourceName=DocumentFile.fromSingleUri(this,source)?.name ?: "package.pkg"
        val stem=sourceName.substringBeforeLast('.',sourceName).replace(Regex("[^A-Za-z0-9._-]"),"_").take(80).ifBlank { "package" }
        var name=stem+"_edited.pkg"
        var suffix=2
        while(root.findFile(name)!=null) { name=stem+"_edited_"+suffix+".pkg"; suffix++ }
        val output=root.createFile("application/octet-stream",name) ?: throw IOException("Impossible de créer le nouveau PKG PS3.")
        runDirectEditorTask("RECONSTRUCTION PKG PS3",onSuccess={
            queuedPs3PkgEditsJson=null
            queuedPs3PkgAddUris.clear()
            queuedPs3PkgSource=null
            rebuildActionStrip()
        }) { report ->
            try {
                Ps3PkgRebuilder(this).rebuild(source,output.uri,editsJson,addUris) { stage,done,total -> report(done,total,stage) }
            } catch(error:Exception) {
                runCatching { output.delete() }
                throw error
            }
        }
    }

    private fun beginFakePkgRebuild(editsJson:String,source:Uri,addUris:Map<String,Uri> = emptyMap()) {
        if(selectedUri!=source) throw IOException("Le Fake PKG sélectionné a changé ; recharge le package avant de reconstruire.")
        val sourceName=DocumentFile.fromSingleUri(this,source)?.name
            ?: source.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
            ?: "package.pkg"
        val stem=sourceName.substringBeforeLast('.',sourceName)
            .replace(Regex("[^A-Za-z0-9._-]"),"_").take(80).ifBlank { "package" }
        pendingFakePkgEditsJson=editsJson
        pendingFakePkgOutputName=stem+"_edited.pkg"
        pendingFakePkgAddUris=addUris
        pendingFakePkgSourceUri=source
        val intent=Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent,fakePkgOutputTreePick)
    }

    private fun normalizeFakePkgEdits(editsJson:String):String {
        val input=org.json.JSONArray(editsJson)
        val normalized=org.json.JSONArray()
        for(index in 0 until input.length()) {
            val edit=input.optJSONObject(index) ?: throw IOException("Modification Fake PKG invalide.")
            if(edit.optString("op")=="replace") {
                val path=edit.optString("to").replace('\\','/').trim('/')
                val from=edit.optString("from")
                if(path.isBlank() || from.isBlank()) throw IOException("Remplacement Fake PKG incomplet.")
                normalized.put(org.json.JSONObject().put("op","delete").put("path",path))
                normalized.put(org.json.JSONObject().put("op","add").put("from",from).put("to",path))
            } else {
                normalized.put(edit)
            }
        }
        return normalized.toString()
    }

    private fun rebuildFakePkgToTree(treeUri:Uri,source:Uri,editsJson:String,outputName:String,payloadUris:Map<String,Uri>) {
        if(selectedUri!=source) throw IOException("Le Fake PKG sélectionné a changé ; reconstruction annulée.")
        if(!isSelectedFakePackage(source,"pkg")) throw IOException("Le package n'est pas un Fake PKG vérifié ; retail et formats inconnus refusés.")
        val outputRoot=DocumentFile.fromTreeUri(this,treeUri) ?: throw IOException("Dossier de sortie inaccessible.")
        val stem=outputName.removeSuffix(".pkg")
        var finalOutputName=outputName
        var suffix=2
        while(outputRoot.findFile(finalOutputName)!=null) {
            finalOutputName=stem+"_"+suffix+".pkg"
            suffix++
        }
        runDirectEditorTask("RECONSTRUCTION FAKE PKG",onSuccess={
            queuedFakePkgEditsJson=null
            queuedFakePkgAddUris.clear()
            queuedFakePkgSource=null
            rebuildActionStrip()
        }) { report ->
            val sourcePath="flink://8f31a9d2c4e647b0a15d9c3e7f2a6b40/__source__/source.pkg"
            val outputPath="flink://8f31a9d2c4e647b0a15d9c3e7f2a6b40/"+finalOutputName
            val addUris=linkedMapOf<String,Uri>().apply { putAll(payloadUris) }
            var generatedParam:DocumentFile?=null
            var compatibleEdits=normalizeFakePkgEdits(editsJson)
            val requested=org.json.JSONArray(compatibleEdits)
            val paramPath="sce_sys/param.json"
            val paramAlreadyProvided=(0 until requested.length()).any { index ->
                val op=requested.optJSONObject(index) ?: return@any false
                op.optString("op")=="add" && op.optString("to").equals(paramPath,true)
            }
            val paramWillBeDeleted=(0 until requested.length()).any { index ->
                val op=requested.optJSONObject(index) ?: return@any false
                op.optString("op")=="delete" && op.optString("path").equals(paramPath,true)
            }
            if(!paramAlreadyProvided) {
                val currentInfo=inspection ?: throw IOException("Métadonnées du PKG indisponibles pour générer sce_sys/param.json.")
                val contentId=currentInfo.contentId.trim()
                if(contentId.length!=36) throw IOException("Impossible de générer sce_sys/param.json : Content ID original absent ou invalide.")
                val hasParam=currentInfo.files.any { it.path.equals(paramPath,true) }
                val hasSfo=currentInfo.files.any { it.path.equals("sce_sys/param.sfo",true) }
                val existingParam=if(hasParam) DumpForgeInspector.readRange(this,source,"pkg",paramPath,0L,1024*1024) else null
                val hasValidContentId=runCatching {
                    existingParam?.let { org.json.JSONObject(String(it,Charsets.UTF_8)).optString("contentId").length==36 } ?: false
                }.getOrDefault(false)
                // Dump Forge already synthesizes PS4 param.json from param.sfo. Do not add a duplicate
                // in that case; PS5 FIH packages need the metadata file supplied explicitly.
                val ps4CanSynthesize= currentInfo.platform=="PS4" && !hasParam && hasSfo && !paramWillBeDeleted
                if((!hasValidContentId || paramWillBeDeleted) && !ps4CanSynthesize) {
                    val param=org.json.JSONObject().put("contentId",contentId)
                    if(currentInfo.titleId.isNotBlank()) param.put("titleId",currentInfo.titleId)
                    if(currentInfo.title.isNotBlank()) param.put("title",currentInfo.title)
                    if(currentInfo.version.isNotBlank()) param.put("version",currentInfo.version)
                    val tempName=".pspkg-param-${System.nanoTime()}.json"
                    generatedParam=outputRoot.createFile("application/json",tempName)
                        ?: throw IOException("Impossible de préparer les métadonnées temporaires du Fake PKG.")
                    try {
                        contentResolver.openOutputStream(generatedParam!!.uri)?.bufferedWriter(Charsets.UTF_8)?.use { writer ->
                            writer.write(param.toString())
                            writer.flush()
                        } ?: throw IOException("Impossible d'écrire les métadonnées temporaires du Fake PKG.")
                    } catch(error:Exception) {
                        runCatching { generatedParam?.delete() }
                        throw error
                    }
                    addUris["param.json"]=generatedParam!!.uri
                    if(hasParam && !paramWillBeDeleted) {
                        requested.put(org.json.JSONObject().put("op","delete").put("path",paramPath))
                    }
                    requested.put(org.json.JSONObject()
                        .put("op","add")
                        .put("from","flink://8f31a9d2c4e647b0a15d9c3e7f2a6b40/__add__/param.json")
                        .put("to",paramPath))
                    compatibleEdits=requested.toString()
                }
            }
            val adapter=try { SafOutputAdapter(this,treeUri,source,false,addUris) }
                catch(error:Exception) { runCatching { generatedParam?.delete() }; throw error }
            try {
                val result=NativeEngine.rebuildFakePkg(sourcePath,outputPath,compatibleEdits,
                    object:NativeProgressCallback {
                        override fun onProgress(stage:String,done:Long,total:Long) {
                            report(done,total,stage)
                        }
                    },adapter)
                if(!result.startsWith("OK:")) throw IOException(result.removePrefix("ERROR: ").ifBlank { result })
                val createdPackage=outputRoot.findFile(finalOutputName)
                    ?: throw IOException("Le moteur annonce une reconstruction réussie mais le nouveau PKG est introuvable.")
                if(!createdPackage.isFile || PkgInspector.size(this,createdPackage.uri)<=0L) {
                    throw IOException("Le nouveau PKG est vide ou illisible ; la reconstruction ne sera pas déclarée réussie.")
                }
                adapter.closeSources()
                "Nouveau package créé : "+finalOutputName+"\nOriginal conservé sans modification.\n"+result.removePrefix("OK:").trim()
            } catch(failure:Exception) {
                runCatching { adapter.closeSources() }
                val cleanup=runCatching { adapter.cleanupOutput(finalOutputName) }
                if(cleanup.isFailure) {
                    throw IOException(
                        (failure.message ?: "Reconstruction Fake PKG échouée")+
                            " • La sortie partielle n'a pas pu être supprimée : "+
                            (cleanup.exceptionOrNull()?.message ?: "erreur SAF"),
                        failure
                    )
                }
                throw failure
            } finally {
                runCatching { adapter.closeSources() }
                runCatching { generatedParam?.delete() }
            }
        }
    }

    private fun enqueuePfsRebuildAdd(path:String, uri:Uri):Boolean {
        val currentSource=selectedUri ?: return false
        if(pendingPfsRebuildSource!=null && pendingPfsRebuildSource!=currentSource) {
            showStyledText("RECONSTRUCTION FFPFS","Les ajouts en attente appartiennent à une autre image. Termine ou annule cette reconstruction avant de changer de package.",false)
            return false
        }
        if(pendingPfsRebuildAdds.any { it.first == path }) {
            showStyledText("RECONSTRUCTION FFPFS","Un ajout portant exactement ce chemin est déjà en attente : $path",false)
            return false
        }
        if(pendingPfsRebuildSource==null) pendingPfsRebuildSource=currentSource
        pendingPfsRebuildAdds.add(path to uri)
        pfsRebuildButton?.apply {
            visibility=View.VISIBLE
            (this as? Button)?.text="RECONSTRUIRE LE FFPFS (${pendingPfsRebuildAdds.size})"
        }
        treeStatus.text="RECONSTRUCTION EN ATTENTE • ${pendingPfsRebuildAdds.size} fichier(s) • continue les modifications puis reconstruis"
        return true
    }

    private fun startPfsRebuild() {
        if(pendingPfsRebuildAdds.isEmpty()) {
            showStyledText("RECONSTRUCTION FFPFS","Aucun ajout n'est en attente.",false)
            return
        }
        val intent=Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(intent,pfsRebuildOutputTreePick)
    }

    private fun rebuildPfsToTree(treeUri:Uri) {
        val source=selectedUri ?: throw IOException("Image FFPFS source introuvable")
        if(pendingPfsRebuildSource!=source) throw IOException("Le package sélectionné ne correspond plus aux ajouts en attente.")
        if(selectedExtension.lowercase(Locale.ROOT).removePrefix(".")!="ffpfs") throw IOException("La source sélectionnée n'est plus un FFPFS")
        val root=DocumentFile.fromTreeUri(this,treeUri) ?: throw IOException("Dossier de sortie inaccessible")
        val sourceName=try {
            contentResolver.query(source,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use { if(it.moveToFirst()) it.getString(0) else null }
        } catch(_:Exception) { null } ?: "package.ffpfs"
        val stem=sourceName.substringBeforeLast('.',sourceName)
            .replace(Regex("[^A-Za-z0-9._-]"),"_").take(80).ifBlank { "package" }
        var outputName=stem+"_rebuilt.ffpfs"
        var suffix=2
        while(root.findFile(outputName)!=null) { outputName=stem+"_rebuilt_"+suffix+".ffpfs"; suffix++ }
        val additions=pendingPfsRebuildAdds.toList()
        val addUris=additions.mapIndexed { index, pair -> "payload_$index.bin" to pair.second }.toMap()
        val edits=org.json.JSONArray()
        additions.forEachIndexed { index, pair ->
            edits.put(org.json.JSONObject().put("op","add")
                .put("from","flink://8f31a9d2c4e647b0a15d9c3e7f2a6b40/__add__/payload_$index.bin")
                .put("to",pair.first))
        }
        runDirectEditorTask("RECONSTRUCTION FFPFS",onSuccess={
            pendingPfsRebuildAdds.clear()
            pendingPfsRebuildSource=null
            pfsRebuildNoticeShown=false
            pfsRebuildButton?.visibility=View.GONE
        }) { report ->
            val sourcePath="flink://8f31a9d2c4e647b0a15d9c3e7f2a6b40/__source__/source.ffpfs"
            val outputPath="flink://8f31a9d2c4e647b0a15d9c3e7f2a6b40/$outputName"
            val adapter=SafOutputAdapter(this,treeUri,source,false,addUris)
            try {
                val result=NativeEngine.rebuildPfs(sourcePath,outputPath,edits.toString(),
                    object:NativeProgressCallback {
                        override fun onProgress(stage:String,done:Long,total:Long) { report(done,total,stage) }
                    },adapter)
                if(!result.startsWith("OK:")) throw IOException(result.removePrefix("ERROR: ").ifBlank { result })
                val createdImage=root.findFile(outputName)
                    ?: throw IOException("Le moteur annonce une reconstruction réussie mais la nouvelle image FFPFS est introuvable.")
                if(!createdImage.isFile || PkgInspector.size(this,createdImage.uri)<=0L) {
                    throw IOException("La nouvelle image FFPFS est vide ou illisible ; la reconstruction ne sera pas déclarée réussie.")
                }
                adapter.closeSources()
                "Nouvelle image créée : $outputName\nOriginal conservé intact.\n"+result.removePrefix("OK:").trim()
            } catch(failure:Exception) {
                runCatching { adapter.closeSources() }
                val cleanup=runCatching { adapter.cleanupOutput(outputName) }
                if(cleanup.isFailure) {
                    throw IOException(
                        (failure.message ?: "Reconstruction FFPFS échouée")+
                            " • La sortie partielle n'a pas pu être supprimée : "+
                            (cleanup.exceptionOrNull()?.message ?: "erreur SAF"),
                        failure
                    )
                }
                throw failure
            } finally {
                runCatching { adapter.closeSources() }
            }
        }
    }

    private fun showAddOptions(targetDirectory:String = "") {
        val source=selectedUri
        val selectedExt=selectedExtension.lowercase(Locale.ROOT).removePrefix(".")
        if(inspection?.platform=="PS3") {
            if(source==null || !isSelectedPs3DebugPackage(source)) {
                showStyledText("AJOUT PS3","L'ajout est disponible uniquement pour les PKG PS3 DEBUG/homebrew reconstruisibles. Les PKG retail signés restent protégés.",false)
                return
            }
            showStyledChoices("AJOUTER DANS "+(targetDirectory.ifBlank { "LA RACINE" })+" — NOUVEAU PKG PS3",
                listOf("AJOUTER UN FICHIER","CRÉER UN DOSSIER")) { choice ->
                if(choice==0) showAddFile(targetDirectory) else createPs3PkgDirectory(targetDirectory)
            }
            return
        }
        val isFakePkg=selectedExt=="pkg" && source!=null && isSelectedFakePackage(source,"pkg")
        if(selectedExt=="pkg" && !isFakePkg) {
            showStyledText(
                "PKG EN LECTURE SEULE",
                "Ce PKG PS4/PS5 n'est pas identifié comme Fake PKG modifiable. L'ajout reste visible dans l'interface, mais la réécriture est bloquée pour protéger le package original.",
                false
            )
            return
        }
        if(isFakePkg) {
            showStyledChoices("MODIFIER LE FAKE PKG — UN NOUVEAU FICHIER SERA CRÉÉ",
                listOf("AJOUTER UN FICHIER","CRÉER UN DOSSIER")) { choice ->
                if(choice==0) showAddFile(targetDirectory)
                else createFakePkgDirectory(targetDirectory)
            }
            return
        }
        if(selectedExtension.lowercase(Locale.ROOT).removePrefix(".")=="ffpkg") {
            showStyledChoices("AJOUT UFS2 DANS "+(targetDirectory.ifBlank { "LA RACINE" }),
                listOf("AJOUTER UN FICHIER","CRÉER UN DOSSIER")) { choice ->
                if(choice==0) showAddFile(targetDirectory)
                else createUfs2Directory(targetDirectory)
            }
            return
        }
        if(selectedExtension.lowercase(Locale.ROOT).removePrefix(".")=="ffpfs") {
            showStyledChoices("AJOUT PFS DANS "+(targetDirectory.ifBlank { "LA RACINE" }),
                listOf("AJOUTER UN FICHIER","CRÉER UN DOSSIER")) { choice ->
                if(choice==0) showAddFile(targetDirectory)
                else createPfsDirectory(targetDirectory)
            }
            return
        }
        if(selectedExtension.lowercase(Locale.ROOT).removePrefix(".")=="exfat") {
            showStyledChoices("AJOUTER DANS "+(targetDirectory.ifBlank { "LA RACINE" }),
                listOf("AJOUTER UN FICHIER","CRÉER UN DOSSIER")) { choice ->
                if(choice==0) showAddFile(targetDirectory)
                else createExfatDirectory(targetDirectory)
            }
            return
        }
        showAddFile(targetDirectory)
    }

    private fun createFakePkgDirectory(targetDirectory:String) {
        val folder=targetDirectory.replace('\\','/').trim('/')
        val initial=if(folder.isBlank()) "" else "$folder/"
        val prompt=if(folder.isBlank()) "CHEMIN DU NOUVEAU DOSSIER" else "CHEMIN DU DOSSIER À CRÉER DANS $folder"
        promptDirectPath(prompt,initial) { path ->
            val normalized=path.replace('\\','/').trim('/')
            if(normalized.isBlank() || normalized==folder) {
                showStyledText("CRÉER UN DOSSIER","Indique le nom du dossier.",false)
            } else {
                val source=selectedUri ?: return@promptDirectPath
                queueOrStartFakePkgEdit(org.json.JSONArray().put(org.json.JSONObject().put("op","mkdir").put("path",normalized)).toString(),source)
            }
        }
    }

    private fun createUfs2Directory(targetDirectory:String) {
        val source=selectedUri ?: return
        val folder=targetDirectory.replace('\\','/').trim('/')
        val initial=if(folder.isBlank()) "" else "$folder/"
        val prompt=if(folder.isBlank()) "CHEMIN DU NOUVEAU DOSSIER UFS2" else "CHEMIN DU DOSSIER À CRÉER DANS $folder"
        promptDirectPath(prompt,initial) { path ->
            val normalized=path.replace('\\','/').trim('/')
            if(normalized.isBlank() || normalized==folder) {
                showStyledText("CRÉER UN DOSSIER UFS2","Indique le nom du dossier.",false)
            } else {
                showStyledChoices("CRÉER LE DOSSIER UFS2 « "+normalized+" » SUR L'IMAGE SÉLECTIONNÉE ?\nL'image sera modifiée directement.",listOf("ANNULER","CONFIRMER LA CRÉATION")) { selected ->
                    if(selected==1) runDirectEditorTask("CRÉATION DOSSIER UFS2") { report ->
                        FfpkgInPlaceEditor(this,source) { done,total,stage -> report(done,total,stage) }.createDirectory(normalized)
                        "Dossier "+normalized+" créé dans le volume UFS2 ; un inode et les blocs nécessaires ont été alloués."
                    }
                }
            }
        }
    }

    private fun createPfsDirectory(targetDirectory:String) {
        val source=selectedUri ?: return
        val folder=targetDirectory.replace('\\','/').trim('/')
        val initial=if(folder.isBlank()) "" else "$folder/"
        val prompt=if(folder.isBlank()) "CHEMIN DU NOUVEAU DOSSIER PFS" else "CHEMIN DU DOSSIER À CRÉER DANS $folder"
        promptDirectPath(prompt,initial) { path ->
            val normalized=path.replace('\\','/').trim('/')
            if(normalized.isBlank() || normalized==folder) {
                showStyledText("CRÉER UN DOSSIER PFS","Indique le nom du dossier.",false)
            } else {
                showStyledChoices("CRÉER LE DOSSIER PFS « "+normalized+" » SUR L'IMAGE SÉLECTIONNÉE ?\nL'allocateur réutilisera un inode et une étendue libérés.",listOf("ANNULER","CONFIRMER LA CRÉATION")) { selected ->
                    if(selected==1) runDirectEditorTask("CRÉATION DOSSIER PFS",onSuccess={
                        onActivityResult(7412,RESULT_OK,Intent().setData(source))
                    }) { report ->
                        PfsInPlaceEditor(this,source) { done,total,stage -> report(done,total,stage) }.createDirectory(normalized)
                        "Dossier "+normalized+" créé et vérifié dans le volume PFS."
                    }
                }
            }
        }
    }

    private fun createExfatDirectory(targetDirectory:String) {
        val source=selectedUri ?: return
        val partition=detectExfatPartition(source,selectedExtension)
        if(partition==null) {
            showStyledText("CRÉER UN DOSSIER exFAT","Aucun volume exFAT valide n'a été détecté.",false)
            return
        }
        selectedExfatPartitionOffset=partition.first
        selectedExfatPartitionLength=partition.second
        val folder=targetDirectory.replace('\\','/').trim('/')
        val initial=if(folder.isBlank()) "" else "$folder/"
        val prompt=if(folder.isBlank()) "CHEMIN DU NOUVEAU DOSSIER exFAT" else "CHEMIN DU DOSSIER À CRÉER DANS $folder"
        promptDirectPath(prompt,initial) { path ->
            val normalized=path.replace('\\','/').trim('/')
            if(normalized.isBlank() || normalized==folder) {
                showStyledText("CRÉER UN DOSSIER exFAT","Indique le nom du dossier.",false)
            } else {
                showStyledChoices("CRÉER LE DOSSIER exFAT « "+normalized+" » SUR LE VOLUME SÉLECTIONNÉ ?",listOf("ANNULER","CONFIRMER LA CRÉATION")) { selected ->
                    if(selected==1) runDirectEditorTask("CRÉATION DOSSIER exFAT") { report ->
                        val result=ExfatPathEditor(this,source,selectedExfatPartitionOffset,selectedExfatPartitionLength) { done,total,stage -> report(done,total,stage) }.createDirectory(normalized)
                        "Dossier "+normalized+" créé dans le volume exFAT. Un cluster initial a été alloué."
                    }
                }
            }
        }
    }

    private fun showAddFile(targetDirectory:String = "") {
        if(inspection?.platform=="PS3") {
            val source=selectedUri ?: return
            if(!isSelectedPs3DebugPackage(source)) {
                showStyledText("AJOUT PS3","Ce PKG PS3 retail signé ne peut pas être reconstruit sans signature valide.",false)
                return
            }
            val folder=targetDirectory.replace(92.toChar(),'/').trim('/')
            pickDirectReplacement("ps3_pkg_rebuild_add",if(folder.isBlank()) "" else "$folder/")
            return
        }
        if(isEncryptedPkgTree()) {
            showStyledText("AJOUT INTERNE PS4 / PS5","L'ajout dans le PFS chiffré du PKG nécessite une reconstruction complète du conteneur. Le bouton d'édition directe reste réservé aux entrées CNT externes.",false)
            return
        }
        val source=selectedUri ?: run {
            showStyledText("AJOUTER UN FICHIER","Sélectionne d'abord un PKG ou un volume pris en charge.",false)
            return
        }
        val mode=when(selectedExtension.lowercase(Locale.ROOT).removePrefix(".")) {
            "pkg" -> if(isSelectedFakePackage(source,"pkg")) "pkg_rebuild_add" else null
            "exfat" -> "exfat_add"
            "ffpkg" -> "ffpkg_add"
            "ffpfs" -> "ffpfs_add"
            else -> null
        }
        if(mode==null) {
            showStyledText("AJOUTER UN FICHIER","L'ajout est indisponible pour ce format. Les PKG retail et les formats non reconnus restent en lecture seule.",false)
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
        // Le dossier cliqué est déjà la destination : aucun chemin n'est redemandé.
        val folder=targetDirectory.replace('\\','/').trim('/')
        pickDirectReplacement(mode,if(folder.isBlank()) "" else "$folder/")
    }

    private fun showFileInformation(entry:TreeEntry) {
        val extension=entry.path.substringAfterLast('.', "").lowercase(Locale.ROOT).ifBlank { "sans extension" }
        val rawPath=entry.rawPath
        val details=buildString {
            append("Nom : ").append(entry.path.substringAfterLast('/'))
            append("\nChemin dans le package : ").append(entry.path)
            if(rawPath!=entry.path) append("\nChemin source : ").append(rawPath)
            append("\nExtension : ").append(extension)
            append("\nTaille exacte : ").append(if(entry.size<0L) localizedInspectorText("inconnue") else "${entry.size} octets")
            append("\nTaille lisible : ").append(if(entry.size<0L) localizedInspectorText("inconnue") else humanSize(entry.size))
            append("\nTaille hexadécimale : ").append(if(entry.size<0L) localizedInspectorText("inconnue") else "0x"+entry.size.toString(16).uppercase(Locale.ROOT))
            append("\nType : fichier\nSource : lecture directe dans le package")
        }
        showStyledText("Informations du fichier",details,true)
    }

    private fun readInspectorRange(source:Uri,extension:String,internalPath:String,offset:Long,length:Int):ByteArray? {
        if(inspection?.platform=="PS3") {
            val info=inspection ?: return null
            val exact=info.files.filter { it.path==internalPath }
            val file=when {
                exact.size==1 -> exact[0]
                exact.isNotEmpty() -> return null
                else -> info.files.filter { it.path.equals(internalPath,true) }.singleOrNull() ?: return null
            }
            return DumpForgeInspector.readPs3ItemRange(this,source,extension,file.offset,file.size,offset,length)
        }
        return DumpForgeInspector.readRange(this,source,extension,internalPath,offset,length)
    }

    private fun readTreeFileRange(source:Uri,extension:String,entry:TreeEntry,offset:Long,length:Int):ByteArray? {
        if(!entry.readable) return null
        return when {
            extension=="dump" -> DumpForgeInspector.readFolderRange(this,source,entry.rawPath,offset,length)
            inspection?.platform=="PS3" -> DumpForgeInspector.readPs3ItemRange(this,source,extension,entry.sourceOffset,entry.size,offset,length)
            else -> DumpForgeInspector.readRange(this,source,extension,entry.rawPath,offset,length)
        }
    }

    private fun requestSingleFileExport(entry:TreeEntry) {
        if(!entry.readable) {
            showStyledText("FICHIER NON LISIBLE","Cette entrée est bien présente dans le package, mais son chemin ou ses offsets sont invalides. Elle reste affichée et n'est pas exportable.",false)
            return
        }
        if(entry.size<0L) {
            Toast.makeText(this,localizedInspectorText("La taille du fichier est invalide."),Toast.LENGTH_SHORT).show()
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

    private fun safeProgressTotal(bytes:Long):Long {
        if(bytes<=0L) return 1L
        return if(bytes>Long.MAX_VALUE/2L) Long.MAX_VALUE else bytes*2L
    }

    private fun safeProgressAdd(first:Long,second:Long):Long =
        if(second>0L && first>Long.MAX_VALUE-second) Long.MAX_VALUE else first+second

    private fun safeBatchProgressTotal(entries:List<TreeEntry>):Long {
        var total=0L
        for(entry in entries) {
            val doubled=safeProgressTotal(entry.size.coerceAtLeast(0L))
            if(total>Long.MAX_VALUE-doubled) return Long.MAX_VALUE
            total+=doubled
        }
        return total.coerceAtLeast(1L)
    }

    private fun exportSingleFile(destination:Uri,entry:TreeEntry,source:Uri,extension:String,generation:Int) {
        metadata.text=localizedInspectorText("Extraction du fichier : ")+entry.path.substringAfterLast('/')+"\n"+humanSize(entry.size)+"\n"+localizedInspectorText("Le reste du package n'est pas extrait.")
        val progress=beginInspectorProgress("Extraction — "+entry.path.substringAfterLast('/'),safeProgressTotal(entry.size))
        worker.execute {
            var written=0L
            var verified=0L
            var failure:String?=null
            try {
                if(entry.size<0L) throw IOException("Taille de fichier négative")
                val sourceDigest=java.security.MessageDigest.getInstance("SHA-256")
                contentResolver.openOutputStream(destination,"wt")?.use { output ->
                    val chunkSize=1024*1024
                    while(written<entry.size) {
                        val count=minOf(chunkSize.toLong(),entry.size-written).toInt()
                        val bytes=readTreeFileRange(source,extension,entry,written,count)
                            ?: throw IllegalStateException("Lecture impossible à l'offset "+written)
                        if(bytes.isEmpty() || bytes.size>count || bytes.size.toLong()>entry.size-written) throw IllegalStateException("Bloc de données invalide")
                        output.write(bytes); sourceDigest.update(bytes)
                        written=Math.addExact(written,bytes.size.toLong())
                        progress.update(written,"Extraction en cours")
                    }
                    output.flush()
                } ?: throw IllegalStateException("Impossible d'écrire dans le fichier de destination")
                if(written!=entry.size) throw IOException("Taille écrite incorrecte")
                val destinationDigest=java.security.MessageDigest.getInstance("SHA-256")
                contentResolver.openInputStream(destination)?.use { input ->
                    val buffer=ByteArray(1024*1024)
                    var zeroReads=0
                    while(true) {
                        val count=input.read(buffer)
                        if(count<0) break
                        if(count==0) {
                            zeroReads++
                            if(zeroReads>=8) throw IOException("Le fournisseur SAF ne fournit aucune donnée pendant la vérification de l'extraction")
                            Thread.sleep(10L)
                            continue
                        }
                        zeroReads=0
                        verified=Math.addExact(verified,count.toLong())
                        if(verified>entry.size) throw IOException("La destination contient plus de données que prévu")
                        destinationDigest.update(buffer,0,count)
                        progress.update(safeProgressAdd(written,verified),"Vérification SHA-256")
                    }
                } ?: throw IOException("Relecture du fichier extrait impossible")
                if(verified!=entry.size || !sourceDigest.digest().contentEquals(destinationDigest.digest())) throw IOException("Vérification SHA-256 après extraction échouée")
            } catch(e:Exception) {
                failure=e.message ?: "Erreur inconnue"
                // The destination was created by ACTION_CREATE_DOCUMENT for this export.
                // Never leave a truncated or hash-invalid file presented as a usable extraction.
                val removed=runCatching {
                    android.provider.DocumentsContract.deleteDocument(contentResolver,destination)
                }.getOrDefault(false) || runCatching {
                    DocumentFile.fromSingleUri(this,destination)?.delete() == true
                }.getOrDefault(false)
                if(!removed) failure = (failure ?: "Échec de l'extraction") + " (le fichier partiel n'a pas pu être supprimé)"
            }
            progress.finish(failure==null && written==entry.size,humanSize(written)+" écrits • "+(failure ?: "SHA-256 vérifié"))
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


    private fun selectAllReadableForExport() {
        selectedForBatch.clear()
        treeEntries.filter { it.directory || it.readable }.forEach { entry ->
            selectedForBatch[treeEntryKey(entry)]=entry
        }
        treeStatus.text=localizedInspectorText("Sélection pour extraction : ")+selectedForBatch.size
        requestBatchExport()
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
        val directories=linkedSetOf<String>()
        fun addDirectoryPath(path:String) {
            val normalized=path.replace('\\','/').trim('/')
            if(normalized.isBlank()) return
            val parts=normalized.split('/')
            for(index in 1..parts.size) directories.add(parts.take(index).joinToString("/"))
        }
        selectedForBatch.values.forEach { selected ->
            if(selected.directory) {
                treeEntries.filter { it.directory &&
                    (it.path==selected.path || it.path.startsWith(selected.path.trimEnd('/')+"/")) }
                    .forEach { addDirectoryPath(it.path) }
            } else {
                addDirectoryPath(selected.path.substringBeforeLast('/',""))
            }
        }
        val directoryPaths=directories.sortedWith(compareBy<String> { it.count { ch -> ch=='/' } }.thenBy { it })
        val unreadable=entries.firstOrNull { !it.readable }
        if(unreadable!=null) {
            showStyledText("SÉLECTION INCOMPLÈTE","L'entrée « "+unreadable.path+" » est affichée mais ses offsets ne permettent pas l'extraction. Décoche-la pour continuer.",false)
            return
        }
        if (entries.isEmpty() && directoryPaths.isEmpty()) {
            Toast.makeText(this, localizedInspectorText("La sélection ne contient aucun fichier ni dossier."), Toast.LENGTH_SHORT).show()
            return
        }
        pendingBatchEntries = entries
        pendingBatchDirectories=directoryPaths
        pendingBatchSource = source
        pendingBatchExtension = selectedExtension
        pendingBatchGeneration = inspectionGeneration
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        try { startActivityForResult(intent,batchExportRequestCode) }
        catch (_:Exception) {
            pendingBatchEntries = null
            pendingBatchDirectories = null
            pendingBatchSource = null
            pendingBatchExtension = null
            pendingBatchGeneration = null
            Toast.makeText(this,localizedInspectorText("Impossible d'ouvrir le dossier de destination."),Toast.LENGTH_LONG).show()
        }
    }

    private fun exportBatchToTree(treeUri:Uri,entries:List<TreeEntry>,directories:List<String>,source:Uri,extension:String,generation:Int) {
        val root=DocumentFile.fromTreeUri(this,treeUri)
            ?: run { showStyledText("EXTRACTION GROUPÉE","Dossier de destination inaccessible.",false); return }
        val totalBytes=safeBatchProgressTotal(entries)
        metadata.text=localizedInspectorText("Extraction groupée en cours : ")+entries.size+" fichiers."
        val progress=beginInspectorProgress("Extraction groupée",totalBytes)
        worker.execute {
            var completed=0
            var totalWritten=0L
            var progressBytes=0L
            var failure:String?=null
            try {
                for(directoryPath in directories) {
                    var parent=root
                    val parts=directoryPath.replace('\\','/').split('/')
                    if(parts.isEmpty() || parts.any { it.isBlank() || it=="." || it==".." }) {
                        throw IOException("Chemin de dossier invalide : "+directoryPath)
                    }
                    for(directoryName in parts) {
                        val matches=parent.listFiles().filter { it.name==directoryName }
                        if(matches.size>1) throw IOException("Dossier de destination ambigu : "+directoryName)
                        val directory=matches.singleOrNull() ?: parent.createDirectory(directoryName)
                            ?: throw IOException("Création du dossier impossible : "+directoryName)
                        if(!directory.isDirectory) throw IOException("Un fichier bloque le dossier : "+directoryName)
                        parent=directory
                    }
                }
                for(entry in entries) {
                    var parent=root
                    val parts=entry.path.replace('\\','/').split('/')
                    if(parts.isEmpty() || parts.any { it.isBlank() || it=="." || it==".." }) throw IOException("Chemin interne invalide : "+entry.path)
                    for(directoryName in parts.dropLast(1)) {
                        val matches=parent.listFiles().filter { it.name==directoryName }
                        if(matches.size>1) throw IOException("Dossier de destination ambigu : "+directoryName)
                        val directory=matches.singleOrNull() ?: parent.createDirectory(directoryName)
                            ?: throw IOException("Création du dossier impossible : "+directoryName)
                        if(!directory.isDirectory) throw IOException("Un fichier bloque le dossier : "+directoryName)
                        parent=directory
                    }
                    val fileName=parts.last()
                    if(parent.listFiles().any { it.name==fileName }) throw IOException("Le fichier existe déjà dans la destination : "+entry.path)
                    if(entry.size<0L) throw IOException("Taille de fichier négative : "+entry.path)
                    val destination=parent.createFile("application/octet-stream",fileName)
                        ?: throw IOException("Création du fichier impossible : "+entry.path)
                    if(parent.listFiles().count { it.name==fileName } > 1) {
                        runCatching { destination.delete() }
                        throw IOException("Le fournisseur SAF a créé plusieurs fichiers portant le nom : "+entry.path)
                    }
                    var written=0L
                    val sourceDigest=java.security.MessageDigest.getInstance("SHA-256")
                    try {
                        contentResolver.openOutputStream(destination.uri,"wt")?.use { output ->
                            while(written<entry.size) {
                                val count=minOf(1024L*1024L,entry.size-written).toInt()
                                val bytes=readTreeFileRange(source,extension,entry,written,count)
                                    ?: throw IOException("Lecture impossible : "+entry.path+" à l'offset "+written)
                                if(bytes.isEmpty() || bytes.size>count || bytes.size.toLong()>entry.size-written) throw IOException("Bloc de données invalide : "+entry.path)
                                output.write(bytes); sourceDigest.update(bytes)
                                written=Math.addExact(written,bytes.size.toLong())
                                progress.update(safeProgressAdd(progressBytes,written),"Extraction : "+entry.path.substringAfterLast('/'))
                            }
                            output.flush()
                        } ?: throw IOException("Ouverture de destination impossible : "+entry.path)
                        if(written!=entry.size) throw IOException("Vérification de taille échouée : "+entry.path)
                        val destinationDigest=java.security.MessageDigest.getInstance("SHA-256")
                        var verified=0L
                        contentResolver.openInputStream(destination.uri)?.use { input ->
                            val buffer=ByteArray(1024*1024)
                            var zeroReads=0
                            while(true) {
                                val count=input.read(buffer)
                                if(count<0) break
                                if(count==0) {
                                    zeroReads++
                                    if(zeroReads>=8) throw IOException("Le fournisseur SAF ne fournit aucune donnée pendant la vérification de l'extraction")
                                    Thread.sleep(10L)
                                    continue
                                }
                                zeroReads=0
                                verified=Math.addExact(verified,count.toLong())
                                if(verified>entry.size) throw IOException("La destination contient plus de données que prévu : "+entry.path)
                                destinationDigest.update(buffer,0,count)
                                progress.update(safeProgressAdd(safeProgressAdd(progressBytes,written),verified),"Vérification : "+entry.path.substringAfterLast('/'))
                            }
                        } ?: throw IOException("Relecture de destination impossible : "+entry.path)
                        if(verified!=entry.size || !sourceDigest.digest().contentEquals(destinationDigest.digest())) throw IOException("Vérification SHA-256 après extraction échouée : "+entry.path)
                    } catch(fileFailure:Exception) {
                        if(!destination.delete()) throw IOException("Extraction interrompue ; fichier partiel impossible à supprimer : "+entry.path,fileFailure)
                        throw fileFailure
                    }
                    completed++
                    totalWritten=Math.addExact(totalWritten,written)
                    progressBytes=safeProgressAdd(progressBytes,safeProgressTotal(entry.size))
                    progress.update(progressBytes,"Fichier terminé : "+entry.path.substringAfterLast('/'))
                }
            } catch(error:Exception) { failure=error.message ?: error.javaClass.simpleName }
            progress.finish(failure==null,completed.toString()+"/"+entries.size+" fichiers • "+humanSize(totalWritten))
            runOnUiThread {
                if(isFinishing || isDestroyed || generation!=inspectionGeneration) return@runOnUiThread
                if(failure==null) {
                    metadata.text=localizedInspectorText("Extraction groupée terminée : ")+completed+"/"+entries.size+" fichiers\n"+humanSize(totalWritten)
                    Toast.makeText(this,localizedInspectorText("Extraction groupée terminée : ")+completed+" fichiers",Toast.LENGTH_LONG).show()
                } else {
                    metadata.text=localizedInspectorText("Extraction groupée interrompue : ")+failure+"\n"+completed+"/"+entries.size+" fichiers ; "+humanSize(totalWritten)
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
        fun read(path:String,offset:Long,length:Int)=readInspectorRange(uri,sourceExtension,path,offset,length)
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
                val bytes=readInspectorRange(uri,sourceExtension,file.path,entry.second,entry.third.toInt()) ?: return@forEach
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
        fun read(offset:Long,length:Int)=readInspectorRange(uri,sourceExtension,file.path,offset,length)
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
        fun read(offset:Long,length:Int)=readInspectorRange(uri,sourceExtension,file.path,offset,length)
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
        val bytes=readInspectorRange(uri,sourceExtension,file.path,0L,length) ?: return "Lecture de eboot.bin impossible."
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
        fun read(offset:Long,length:Int)=readInspectorRange(uri,sourceExtension,file.path,offset,length)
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

    private fun copyPackageInformation() {
        val value=inspection?.display().orEmpty().ifBlank { metadata.text?.toString().orEmpty() }
        if(value.isBlank()) {
            Toast.makeText(this,localizedInspectorText("Aucune information à copier."),Toast.LENGTH_SHORT).show()
            return
        }
        val copied=runCatching {
            val clipboard=getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Informations du package",value))
        }.isSuccess
        Toast.makeText(this,localizedInspectorText(if(copied) "Informations du package copiées." else "Copie impossible."),Toast.LENGTH_SHORT).show()
    }

    // Même taille, coins arrondis et lueur animée que le Convertisseur.
    private fun startPackageCoverGlow() {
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

    private fun applyPackageCover(bitmap:Bitmap) {
        coverImage.setImageBitmap(bitmap)
        val isPs3Landscape=inspection?.platform=="PS3" && bitmap.width>bitmap.height
        val frameHeight=if(isPs3Landscape) dp(62) else dp(102)
        val frameParams=coverFrame.layoutParams as? LinearLayout.LayoutParams
            ?: LinearLayout.LayoutParams(dp(102),frameHeight)
        frameParams.width=dp(102)
        frameParams.height=frameHeight
        frameParams.leftMargin=dp(8)
        frameParams.gravity=Gravity.CENTER_VERTICAL
        coverFrame.layoutParams=frameParams
        coverImage.layoutParams=FrameLayout.LayoutParams(dp(96),if(isPs3Landscape) dp(56) else dp(96),Gravity.CENTER)
        coverImage.scaleType=ImageView.ScaleType.FIT_CENTER
        coverFrame.visibility=View.VISIBLE
        startPackageCoverGlow()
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

        // Do not assume that every title uses only icon0.png: some dumps/packages
        // carry JPG, WebP or BMP artwork, and some put the image below a nested sce_sys.
        val imageExtensions=setOf("png","jpg","jpeg","webp","bmp","gif","dds")
        val artworkNames=setOf("icon0","pic0","pic1","pic2","cover","coverart","boxart","icon")
        val artworks=inspection?.files.orEmpty()
            .filter { file ->
                if(!file.readable || file.size<=0L || file.size>4L*1024L*1024L) return@filter false
                val name=file.path.substringAfterLast('/').substringBeforeLast('.', "").lowercase(Locale.ROOT)
                val extension=file.path.substringAfterLast('.', "").lowercase(Locale.ROOT)
                val inSystemFolder=file.path.split('/').any { it.equals("sce_sys",true) }
                extension in imageExtensions && (name in artworkNames || inSystemFolder)
            }
            .sortedWith(compareBy<DumpForgeFile>(
                { if(it.path.split('/').any { part -> part.equals("sce_sys",true) }) 0 else 1 },
                { when(it.path.substringAfterLast('/').substringBeforeLast('.', "").lowercase(Locale.ROOT)) {
                    "icon0" -> 0
                    "pic0" -> 1
                    "pic1" -> 2
                    "pic2" -> 3
                    "cover" -> 4
                    else -> 5
                } },
                { it.path.length }
            ))
        if(artworks.isEmpty()) {
            Toast.makeText(this,localizedInspectorText("Aucune jaquette reconnue dans ce package."),Toast.LENGTH_SHORT).show()
            return
        }
        val uri=selectedUri ?: return
        val ext=selectedExtension
        val platform=inspection?.platform
        val generation=inspectionGeneration
        worker.execute {
            var decoded:Bitmap?=null
            for(artwork in artworks) {
                val expected=artwork.size.toInt()
                val bytes=runCatching {
                    val data=if(ext=="dump") DumpForgeInspector.readFolderRange(this,uri,artwork.path,0L,expected)
                        else if(platform=="PS3") DumpForgeInspector.readPs3Item(this,uri,ext,artwork.path)
                        else DumpForgeInspector.readRange(this,uri,ext,artwork.path,0L,expected)
                    data?.takeIf { it.size==expected }
                }.getOrNull() ?: continue
                decoded=runCatching { if(artwork.path.substringAfterLast('.', "").equals("dds",true)) DdsArtworkDecoder.decode(bytes)?.toBitmap() else BitmapFactory.decodeByteArray(bytes,0,bytes.size) }.getOrNull()
                if(decoded!=null) break
            }
            runOnUiThread {
                if(generation!=inspectionGeneration) return@runOnUiThread
                if(decoded==null) Toast.makeText(this,localizedInspectorText("Jaquette illisible."),Toast.LENGTH_SHORT).show()
                else applyPackageCover(decoded!!)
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

    private fun previewFile(path:String,fileSize:Long,sourceUri:Uri?=selectedUri,sourceExtension:String=selectedExtension,generation:Int=inspectionGeneration,treeEntry:TreeEntry?=null) {
        if(treeEntry?.readable==false) {
            showTextPreview(path,"Entrée indexée mais non lisible : chemin ou offsets invalides.")
            return
        }
        if(fileSize==0L) {
            showTextPreview(path,"Fichier vide (0 octet).")
            return
        }
        val uri=sourceUri ?: return
        val ext=path.substringAfterLast('.',"").lowercase(Locale.ROOT)
        val image=ext in setOf("png","jpg","jpeg","webp","bmp")
        val isJson=ext=="json"
        val textFile=ext in setOf("txt","xml","ini","cfg","log","md","yml","yaml")
        val isSfo=path.substringAfterLast('/').equals("param.sfo",true)
        if(textFile) { showTextFileViewer(path,fileSize,uri,sourceExtension,generation,treeEntry); return }
        val limit=if(image) 4*1024*1024 else if(isJson) 1024*1024 else if(isSfo) 64*1024 else 512
        val count=minOf(fileSize,limit.toLong()).toInt()
        val loading=styledLoading(path.substringAfterLast('/'),"Lecture du fichier interne…")
        worker.execute {
            val bytes=try {
                if(treeEntry!=null) readTreeFileRange(uri,sourceExtension,treeEntry,0L,count)
                else readInspectorRange(uri,sourceExtension,path,0L,count)
            } catch (_:Exception) { null }
            runOnUiThread {
                loading.dismiss()
                if(isFinishing || isDestroyed || generation!=inspectionGeneration) return@runOnUiThread
                if(bytes==null || (count>0 && bytes.size!=count)) { Toast.makeText(this,localizedInspectorText("Aperçu impossible."),Toast.LENGTH_SHORT).show(); return@runOnUiThread }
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
                    else -> showHexViewer(path,fileSize,uri,sourceExtension,generation,treeEntry)
                }
            }
        }
    }

    private fun showTextFileViewer(path:String,fileSize:Long,uri:Uri,sourceExtension:String,generation:Int,treeEntry:TreeEntry?=null) {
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
                    val bytes=try {
                        if(treeEntry!=null) readTreeFileRange(uri,sourceExtension,treeEntry,requested,amount)
                        else readInspectorRange(uri,sourceExtension,path,requested,amount)
                    } catch (_:Exception) { null }
                    val rendered=if(bytes==null || (amount>0 && bytes.size!=amount)) null else bytes.toString(Charsets.UTF_8).replace("\u0000","")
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

    private fun showHexViewer(path:String,fileSize:Long,uri:Uri,sourceExtension:String,generation:Int,treeEntry:TreeEntry?=null) {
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
        actions.addView(hubButton("COPIER PAGE","secondary",false) {
            val cb=getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cb.setPrimaryClip(android.content.ClipData.newPlainText(path,content.text.toString()))
            Toast.makeText(this@PkgInspectorHost,localizedInspectorText("Page hex copiée."),Toast.LENGTH_SHORT).show()
        },LinearLayout.LayoutParams(0,dp(40),1f))
        actions.addView(hubButton("📋 COPIER TOUT","primary",false) {
            status.text="COPIE DE TOUT LE FICHIER…"
            worker.execute {
                val output=File(cacheDir,"inspector-hex-${SystemClock.uptimeMillis()}.txt")
                val copied=runCatching {
                    cacheDir.listFiles()?.filter { it.name.startsWith("inspector-hex-") && it.name.endsWith(".txt") }?.forEach { old -> if(old!=output) old.delete() }
                    BufferedWriter(OutputStreamWriter(FileOutputStream(output,false),Charsets.UTF_8),64*1024).use { writer ->
                        writer.append("OFFSET     HEX BYTES                                           ASCII\n")
                        writer.append("────────────────────────────────────────────────────────────────────────\n")
                        var offset=0L
                        while(offset<fileSize) {
                            val amount=minOf(pageSize.toLong(),fileSize-offset).toInt()
                            val data=if(treeEntry!=null) readTreeFileRange(uri,sourceExtension,treeEntry,offset,amount)
                                else readInspectorRange(uri,sourceExtension,path,offset,amount)
                            if(data==null || data.size!=amount) throw IOException("Lecture incomplète à l'offset $offset : ${data?.size ?: 0}/$amount octets")
                            data.indices.step(16).forEach { row ->
                                val end=minOf(row+16,data.size)
                                writer.append(String.format(Locale.ROOT,"%08X   ",offset+row))
                                for(i in row until row+16) {
                                    if(i<end) writer.append(String.format(Locale.ROOT,"%02X ",data[i].toInt() and 255)) else writer.append("   ")
                                }
                                writer.append(" ")
                                for(i in row until end) {
                                    val value=data[i].toInt() and 255
                                    writer.append(if(value in 32..126) value.toChar() else '.')
                                }
                                writer.append('\n')
                            }
                            offset=Math.addExact(offset,data.size.toLong())
                        }
                    }
                    output
                }.getOrNull()
                runOnUiThread {
                    if(isFinishing || isDestroyed || generation!=inspectionGeneration || !dialog.isShowing) {
                        copied?.delete()
                        return@runOnUiThread
                    }
                    if(copied==null || !copied.isFile) {
                        status.text="COPIE IMPOSSIBLE"
                        Toast.makeText(this@PkgInspectorHost,"Lecture complète impossible.",Toast.LENGTH_LONG).show()
                    } else if(copied.length()<=512L*1024L) {
                        val complete=runCatching { copied.readText(Charsets.UTF_8) }.getOrNull()
                        if(complete==null) {
                            status.text="COPIE IMPOSSIBLE"
                            Toast.makeText(this@PkgInspectorHost,"Impossible de préparer le texte complet.",Toast.LENGTH_LONG).show()
                        } else {
                            val cb=getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            cb.setPrimaryClip(android.content.ClipData.newPlainText(path,complete))
                            status.text="FICHIER COMPLET • "+humanSize(fileSize)
                            Toast.makeText(this@PkgInspectorHost,"Fichier hex complet copié.",Toast.LENGTH_SHORT).show()
                            copied.delete()
                        }
                    } else {
                        runCatching {
                            val contentUri=FileProvider.getUriForFile(this@PkgInspectorHost,packageName+".fileprovider",copied)
                            val share=Intent(Intent.ACTION_SEND).apply {
                                type="text/plain"
                                putExtra(Intent.EXTRA_STREAM,contentUri)
                                putExtra(Intent.EXTRA_SUBJECT,"Dump hexadécimal complet - "+path.substringAfterLast('/'))
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            startActivity(Intent.createChooser(share,"Exporter le dump hexadécimal complet"))
                            status.text="DUMP HEX COMPLET PRÊT • "+humanSize(fileSize)
                        }.onFailure {
                            copied.delete()
                            status.text="EXPORT IMPOSSIBLE"
                            Toast.makeText(this@PkgInspectorHost,"Impossible de partager le dump complet : ${it.message}",Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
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
                    val bytes=try {
                        if(treeEntry!=null) readTreeFileRange(uri,sourceExtension,treeEntry,requested,amount)
                        else readInspectorRange(uri,sourceExtension,path,requested,amount)
                    } catch (_:Exception) { null }
                    val rendered=if(bytes==null || (amount>0 && bytes.size!=amount)) null else bytes.let { data ->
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
    override fun onDestroy() {
        inspectorScreenVisible=false
        inspectorResumed=false
        stopInspectorBusAnimation()
        coverGlowAnimator?.cancel()
        runCatching { universeVideo?.stopPlayback() }
        universeVideo=null
        runCatching { universeMusicPlayer?.stop() }
        runCatching { universeMusicPlayer?.release() }
        universeMusicPlayer=null
        inspectionGeneration++
        // A foreground operation may still be using this activity's worker.
        // shutdown() lets the current transfer finish instead of interrupting it.
        worker.shutdown()
        super.onDestroy()
    }
}