package com.ridagames.pkgfreedom
import javafx.animation.TranslateTransition
import javafx.application.Application
import javafx.application.Platform
import javafx.geometry.*
import javafx.scene.Scene
import javafx.scene.control.*
import javafx.scene.image.*
import javafx.scene.layout.*
import javafx.scene.media.*
import javafx.stage.*
import javafx.util.Duration
import java.awt.Desktop
import java.io.*
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.regex.Pattern
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.nio.file.*
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min

private data class Skin(val name:String,val bg:String,val card:String,val edge:String,val primary:String,val secondary:String,val dim:String,val pick:Pair<String,String>,val folder:Pair<String,String>,val reverse:Pair<String,String>,val output:Pair<String,String>,val go:Pair<String,String>,val cancel:Pair<String,String>)
private data class PkgInfo(val platform:String,val valid:Boolean,val cid:String,val region:String)

class DesktopApp:Application(){
 private lateinit var stage:Stage;private lateinit var root:StackPane;private lateinit var video:MediaView;private lateinit var bus:ImageView
 private lateinit var fileList:VBox;private lateinit var info:Label;private lateinit var outputLabel:Label;private lateinit var status:Label;private lateinit var hashLabel:Label;private lateinit var hashField:TextField
 private lateinit var verify:CheckBox;private lateinit var deleteSources:CheckBox;private lateinit var progress:ProgressBar;private lateinit var go:Button;private lateinit var cancel:Button;private lateinit var menu:Button
 private val files=mutableListOf<Path>();private var output:Path?=null;private var mode="MERGE";private var theme="CLASSIC";private var lang="fr";private var reversed=false;private var lastHash:String?=null
 private var music:MediaPlayer?=null;private var click:MediaPlayer?=null;private var busSound:MediaPlayer?=null;private var busAnim:TranslateTransition?=null
 private val cancelled=AtomicBoolean(false);@Volatile private var processing=false
 private val skins=mapOf(
 "CLASSIC" to Skin("Sombre Classique","#0F172A","rgba(30,41,59,0.94)","#334155","#FFFFFF","#38BDF8","#94A3B8","#0284C7" to "#38BDF8","#0369A1" to "#38BDF8","#334155" to "#64748B","#0D9488" to "#14B8A6","#16A34A" to "#22C55E","#DC2626" to "#EF4444"),
 "FORTNITE" to Skin("Fortnite Battle Royale","#0C0826","rgba(20,35,75,0.88)","#00D9FF","#FFE600","#00D9FF","#9DB2F5","#1E2D6E" to "#00D9FF","#1E2D6E" to "#00D9FF","#4B1E6E" to "#B800FF","#0F5E6B" to "#00FFF0","#198038" to "#00FF66","#801935" to "#FF0055"),
 "GOW" to Skin("God of War Ragnarök","#120A0A","rgba(48,20,20,0.88)","#FF4500","#FFD700","#FF4500","#B8860B","#3D1414" to "#FF4500","#3D1414" to "#FF4500","#4A3B12" to "#FFD700","#291321" to "#FF1493","#1C3D14" to "#32CD32","#5E0F0F" to "#FF0000"))
 private fun skin()=skins[theme]?:skins.getValue("CLASSIC")
 private fun tr(k:String):String{
  val fr=mapOf("app" to "⚡ PS PKG FREEDOM HUB","universe" to "UNIVERS","menu" to "⚙️ MENU","source" to "1. FICHIERS SOURCE (PKG / PARTIES)","sourceSplit" to "1. FICHIER SOURCE UNIQUE (.PKG)","pick" to "CHOISIR LES FICHIERS","folder" to "CHOISIR UN DOSSIER COMPLET","reverse" to "INVERSER L'ORDRE DES PARTIES","output" to "2. SORTIE & TRAITEMENT","setOutput" to "DÉFINIR EMPLACEMENT DE SORTIE","merge" to "▶️ LANCER LA FUSION","split" to "▶️ LANCER LE DÉCOUPAGE","cancel" to "❌ ANNULER","security" to "3. SÉCURITÉ & VÉRIFICATION","verify" to "Contrôle d'intégrité après écriture","delete" to "Supprimer les sources après succès","hashHint" to "Coller un hash SHA-256 de contrôle","copy" to "📋 Copier le SHA-256","ready" to "Prêt.","empty" to "AUCUN FICHIER SÉLECTIONNÉ","none" to "Sortie : —","modeSplit" to "📂 Basculer en Mode Splitter","modeMerge" to "🔗 Basculer en Mode Fusion","universeMenu" to "🎨 Changer d'Univers","lang" to "🌐 Changer la Langue / Language","update" to "🔄 Vérifier les mises à jour","bug" to "🐞 Signaler un bug","about" to "ℹ️ À propos (v2.1.0)")
  val en=mapOf("app" to "⚡ PS PKG FREEDOM HUB","universe" to "UNIVERSE","menu" to "⚙️ MENU","source" to "1. SOURCE FILES (PKG / PARTS)","sourceSplit" to "1. SINGLE SOURCE FILE (.PKG)","pick" to "CHOOSE FILES","folder" to "CHOOSE A FOLDER","reverse" to "REVERSE PARTS ORDER","output" to "2. OUTPUT & PROCESSING","setOutput" to "SET OUTPUT LOCATION","merge" to "▶️ START MERGE","split" to "▶️ START SPLITTING","cancel" to "❌ CANCEL","security" to "3. SECURITY & CHECKSUM","verify" to "Integrity check after write","delete" to "Delete sources after success","hashHint" to "Paste control SHA-256 hash","copy" to "📋 Copy SHA-256","ready" to "Ready.","empty" to "NO FILES SELECTED","none" to "Output: —","modeSplit" to "📂 Switch to Splitter Mode","modeMerge" to "🔗 Switch to Merge Mode","universeMenu" to "🎨 Change Universe","lang" to "🌐 Change Language","update" to "🔄 Check for updates","bug" to "🐞 Report a bug","about" to "ℹ️ About (v2.1.0)")
  return (if(lang=="en")en else fr)[k]?:fr[k]?:k
 }
 override fun start(s:Stage){stage=s;s.title="PS PKG Freedom Hub — v2.1.0";s.icons.add(image("app_icon.png"));s.isResizable=false;s.isMaximized=false;s.isFullScreen=false;s.minWidth=430.0;s.maxWidth=430.0;s.minHeight=820.0;s.maxHeight=820.0;s.setOnCloseRequest{cancelled.set(true);stopAll();Platform.exit()};Platform.setImplicitExit(true);root=StackPane();root.prefWidth=430.0;root.prefHeight=820.0;build();s.scene=Scene(root,430.0,820.0);s.show();s.centerOnScreen()}
 private fun asset(n:String)=javaClass.getResource("/assets/"+n)?.toExternalForm()
 private fun image(n:String)=asset(n)?.let{Image(it,true)}?:Image(ByteArrayInputStream(byteArrayOf()))
 private fun build(){
  stopMedia();root.children.clear();val c=skin();root.style="-fx-background-color:"+c.bg+";"
  video=MediaView();video.isPreserveRatio=true;video.fitWidthProperty().bind(root.widthProperty());video.fitHeightProperty().bind(root.heightProperty())
  val shade=Region().apply{style="-fx-background-color:rgba(0,0,0,0.48);"}
  val scroll=ScrollPane().apply{isFitToWidth=true;hbarPolicy=ScrollPane.ScrollBarPolicy.NEVER;style="-fx-background:transparent;-fx-background-color:transparent;-fx-border-color:transparent;"}
  val col=VBox(12.0).apply{padding=Insets(14.0)}
  val header=HBox(8.0).apply{alignment=Pos.CENTER_LEFT};val titles=VBox(2.0)
  val title=Label(if(mode=="SPLIT")"⚡ PKG SPLITTER" else tr("app")).apply{style="-fx-font-size:19px;-fx-font-weight:bold;-fx-text-fill:"+c.primary+";"}
  val subtitle=Label(tr("universe")+" : "+c.name.uppercase()).apply{style="-fx-font-family:monospace;-fx-font-size:9px;-fx-text-fill:"+c.secondary+";"}
  titles.children.addAll(title,subtitle);HBox.setHgrow(titles,Priority.ALWAYS);menu=Button(tr("menu"));styleButton(menu,c.reverse);menu.setOnAction{showMenu()};header.children.addAll(titles,menu);col.children.add(header)
  val source=card();fileList=VBox(5.0);info=Label("").apply{isWrapText=true}
  source.children.addAll(section(if(mode=="SPLIT")tr("sourceSplit") else tr("source")),action(tr("pick"),c.pick,1){chooseFiles()},action(tr("folder"),c.folder,2){chooseFolder()},action(tr("reverse"),c.reverse,1){reversed=!reversed;refresh()},fileList,info);col.children.add(source)
  val out=card();outputLabel=Label(tr("none")).apply{isWrapText=true;style="-fx-text-fill:"+c.dim+";"}
  val actions=HBox(8.0).apply{alignment=Pos.CENTER};go=action(if(mode=="SPLIT")tr("split")else tr("merge"),c.go,0){execute()};HBox.setHgrow(go,Priority.ALWAYS);cancel=action(tr("cancel"),c.cancel,0){if(processing){cancelled.set(true);status.text="Annulation..."}};cancel.isDisable=true;actions.children.addAll(go,cancel)
  progress=ProgressBar(0.0).apply{maxWidth=Double.MAX_VALUE};status=Label(tr("ready")).apply{isWrapText=true;style="-fx-font-family:monospace;-fx-font-weight:bold;-fx-text-fill:"+c.primary+";"}
  out.children.addAll(section(tr("output")),action(tr("setOutput"),c.output,2){chooseOutput()},outputLabel,actions,progress,status);col.children.add(out)
  val security=card();verify=CheckBox(tr("verify")).apply{isSelected=true;style="-fx-text-fill:"+c.dim+";"};deleteSources=CheckBox(tr("delete")).apply{style="-fx-text-fill:"+c.dim+";"};hashField=TextField().apply{promptText=tr("hashHint");style="-fx-control-inner-background:#111827;-fx-text-fill:white;"};hashLabel=Label("").apply{isWrapText=true;style="-fx-text-fill:"+c.secondary+";"}
  security.children.addAll(section(tr("security")),verify,deleteSources,hashField,hashLabel,action(tr("copy"),c.reverse,0){copyHash()});col.children.add(security);scroll.content=col
  bus=ImageView().apply{fitWidth=150.0;fitHeight=95.0;isPreserveRatio=true;isVisible=false;isMouseTransparent=true}
  root.children.add(StackPane(video,shade,scroll,bus));StackPane.setAlignment(bus,Pos.TOP_LEFT);setupMedia();refresh()
 }
 private fun card()=VBox(8.0).apply{padding=Insets(12.0);style="-fx-background-color:"+skin().card+";-fx-border-color:"+skin().edge+";-fx-border-width:1.5px;-fx-background-radius:8px;-fx-border-radius:8px;"}
 private fun section(s:String)=Label(s).apply{isWrapText=true;style="-fx-font-family:monospace;-fx-font-size:11px;-fx-font-weight:bold;-fx-text-fill:"+skin().secondary+";"}
 private fun styleButton(b:Button,p:Pair<String,String>){b.style="-fx-background-color:"+p.first+";-fx-border-color:"+p.second+";-fx-border-width:1.5px;-fx-border-radius:5px;-fx-background-radius:5px;-fx-text-fill:white;-fx-font-size:10px;-fx-font-weight:bold;-fx-padding:10px 8px;";b.maxWidth=Double.MAX_VALUE}
 private fun action(text:String,p:Pair<String,String>,treeSide:Int,fn:()->Unit):Button{
  val b=Button(text);styleButton(b,p);b.setOnAction{if(processing){message("Traitement en cours.");return@setOnAction};playClick();fn()}
  if(theme!="FORTNITE"||treeSide==0)return b
  b.isMouseTransparent=true;val row=HBox(6.0).apply{alignment=Pos.CENTER};if(treeSide==1||treeSide==3)row.children.add(tree("fn_tree1.png"));row.children.add(b);HBox.setHgrow(b,Priority.ALWAYS);if(treeSide==2||treeSide==3)row.children.add(tree("fn_tree2.png"))
  return Button().apply{graphic=row;style="-fx-background-color:transparent;-fx-padding:0;";maxWidth=Double.MAX_VALUE;setOnAction{b.fire()}}
 }
 private fun tree(n:String)=ImageView(image(n)).apply{fitWidth=40.0;fitHeight=58.0;isPreserveRatio=true;isMouseTransparent=true}
 private fun setupMedia(){
  val v=when(theme){"FORTNITE"->"fn_bg.mp4";"GOW"->"gow_bg.mp4";else->null};val m=when(theme){"FORTNITE"->"fn_music.mp3";"GOW"->"gow_music.mp3";else->null}
  if(v!=null)try{video.mediaPlayer=MediaPlayer(Media(asset(v)!!)).also{it.cycleCount=MediaPlayer.INDEFINITE;it.volume=0.0;it.play()}}catch(_:Exception){}
  if(m!=null)try{music=MediaPlayer(Media(asset(m)!!)).also{it.cycleCount=MediaPlayer.INDEFINITE;it.volume=.45;it.play()}}catch(_:Exception){}
  if(theme=="FORTNITE")animateBus()
 }
 private fun stopMedia(){listOf(music,click,busSound,if(::video.isInitialized)video.mediaPlayer else null).forEach{try{it?.stop();it?.dispose()}catch(_:Exception){}};music=null;click=null;busSound=null;if(::video.isInitialized)video.mediaPlayer=null;busAnim?.stop()}
 private fun playClick(){if(theme=="GOW")try{click=MediaPlayer(Media(asset("gow_click.mp3")!!)).also{it.play()}}catch(_:Exception){}}
 private fun animateBus(){bus.image=image("fn_bus.png");fun pass(){if(theme!="FORTNITE")return;bus.isVisible=true;busAnim=TranslateTransition(Duration.seconds(10.0),bus).apply{fromX=-180.0;toX=460.0;setOnFinished{bus.isVisible=false;try{busSound=MediaPlayer(Media(asset("bus_sound.mp3")!!)).also{it.play()}}catch(_:Exception){};javafx.animation.PauseTransition(Duration.seconds(24.0)).apply{setOnFinished{pass()};play()}};play()}};pass()}
 private fun chooseFiles(){val ch=FileChooser().apply{title="Choisir les fichiers PKG";extensionFilters.add(FileChooser.ExtensionFilter("PKG et parties","*.pkg","*.PKG","*.pkg.*"))};val fs=ch.showOpenMultipleDialog(stage)?:return;files.clear();files.addAll(fs.map{it.toPath()}.filter{isPkg(it.fileName.toString())});output=null;reversed=false;refresh()}
 private fun chooseFolder(){val f=DirectoryChooser().showDialog(stage)?:return;files.clear();Files.list(f.toPath()).use{s->s.filter{Files.isRegularFile(it)&&isPkg(it.fileName.toString())}.forEach{files.add(it)}};output=null;reversed=false;refresh()}
 private fun chooseOutput(){if(files.isEmpty()){message("Choisis d'abord les sources !");return};if(mode=="SPLIT"){val d=DirectoryChooser().showDialog(stage)?:return;output=d.toPath()}else{val ch=FileChooser().apply{initialFileName=suggestName()+".pkg";extensionFilters.add(FileChooser.ExtensionFilter("Package PS (*.pkg)","*.pkg"))};output=ch.showSaveDialog(stage)?.toPath()?:return};outputLabel.text="Sortie : "+output}
 private fun isPkg(n:String):Boolean{val x=n.lowercase(Locale.ROOT);return x.endsWith(".pkg")||Regex("""\.pkg\.\d+$""").containsMatchIn(x)||Regex("""[_-]\d+\.pkg$""").containsMatchIn(x)}
 private fun ordered(): List<Path> { val a = files.sortedWith { p, q -> natural(p.fileName.toString(), q.fileName.toString()) }; return if (reversed) a.reversed() else a }
 private fun refresh() {
  if (!::fileList.isInitialized) return
  fileList.children.clear()
  val c = skin()
  val order = ordered()
  if (order.isEmpty()) {
   fileList.children.add(Label(tr("empty")).apply { style = "-fx-text-fill:" + c.dim + ";" })
   info.text = ""
   return
  }
  val total = order.sumOf { Files.size(it) }
  fileList.children.add(Label(order.size.toString() + " partie(s) • " + sizeText(total) + " • Order " + (if (reversed) "inversé" else "croissant")).apply {
   style = "-fx-font-family:monospace;-fx-font-size:10px;-fx-font-weight:bold;-fx-text-fill:" + c.primary + ";"
  })
  order.forEachIndexed { index, path ->
   val pkgInfo = analyze(path)
   val row = HBox(7.0).apply {
    alignment = Pos.CENTER_LEFT
    padding = Insets(6.0)
    style = "-fx-background-color:" + c.bg + ";-fx-border-color:" + c.edge + ";-fx-background-radius:5px;"
   }
   val cover = ImageView(image("pkg_placeholder.png")).apply {
    fitWidth = 42.0
    fitHeight = 42.0
    isPreserveRatio = false
   }
   val label = Label("[" + (index + 1) + "] " + path.fileName + "\n↳ " + sizeText(Files.size(path)) + " • " + (if (pkgInfo.valid) pkgInfo.platform else "PKG non reconnu")).apply {
    isWrapText = true
    style = "-fx-font-family:monospace;-fx-font-size:9px;-fx-text-fill:white;"
   }
   HBox.setHgrow(label, Priority.ALWAYS)
   val remove = Button("🚫").apply {
    style = "-fx-background-color:transparent;-fx-text-fill:white;"
    setOnAction { files.remove(path); refresh() }
   }
   row.children.addAll(cover, label, remove)
   fileList.children.add(row)
   Thread {
    val extracted = extractCover(path)
    if (extracted != null) Platform.runLater { cover.image = extracted }
   }.apply { isDaemon = true }.start()
  }
  val first = analyze(order.first())
  info.text = if (first.valid) {
   "► PKG " + first.platform + " DETECTED\n• CID: " + first.cid + "\n• REGION: " + first.region
  } else {
   "⚠️ INVALID PKG HEADER"
  }
  info.style = "-fx-font-family:monospace;-fx-font-size:10px;-fx-text-fill:" + (if (first.valid) c.secondary else "#FF5555")
 }
 private fun analyze(p:Path):PkgInfo=try{val b=Files.newInputStream(p).use{it.readNBytes(4*1024*1024)};if(b.size<128)PkgInfo("Invalide",false,"","Inconnue")else{
  val magic=b[0]==0x7f.toByte()&&((b[1]=='P'.code.toByte()&&b[2]=='K'.code.toByte()&&b[3]=='G'.code.toByte())||(b[1]=='C'.code.toByte()&&b[2]=='N'.code.toByte()&&b[3]=='T'.code.toByte())||(b[1]=='F'.code.toByte()&&b[2]=='I'.code.toByte()&&b[3]=='H'.code.toByte()))
  val txt=String(b,StandardCharsets.ISO_8859_1);val cid=Regex("""(?:CUSA|PPSA|BLES|BLUS|BLJM|BLAS|BCES|BCUS|NPEA|NPEB|NPEJ|NPJA|NPUB|NPUA)\d{5}""",RegexOption.IGNORE_CASE).find(txt)?.value?.uppercase(Locale.ROOT).orEmpty()
  val platform=when{!magic->"Inconnu";cid.startsWith("PPSA")->"PS5";cid.startsWith("CUSA")->"PS4";cid.matches(Regex("""(?:BLES|BLUS|BLJM|BLAS|BCES|BCUS|NPEA|NPEB|NPEJ|NPJA|NPUB|NPUA)\d{5}"""))->"PS3";else->"Inconnu"}
  val prefix=Regex("""([A-Z]{2}\d{4})-(?:CUSA|PPSA|BLES|BLUS|BLJM|BLAS|BCES|BCUS|NPEA|NPEB|NPEJ|NPJA|NPUB|NPUA)\d{5}""",RegexOption.IGNORE_CASE).find(txt)?.groupValues?.getOrNull(1)?.take(2)?.uppercase(Locale.ROOT)
  PkgInfo(platform,platform!="Inconnu",cid,when(prefix){"EP","BP"->"Europe";"UP","HP"->"États-Unis";"JP","AP"->"Japon / Asie";else->"Inconnue"})
 }}catch(_:Exception){PkgInfo("Invalide",false,"","Inconnue")}
 private fun extractCover(p:Path):Image?{
  val sig=byteArrayOf(0x89.toByte(),0x50,0x4e,0x47,0x0d,0x0a,0x1a,0x0a);val end=byteArrayOf(0,0,0,0,0x49,0x45,0x4e,0x44.toByte(),0xae.toByte(),0x42,0x60,0x82.toByte())
  return try{Files.newInputStream(p).use{input->val win=ByteArray(sig.size);val tail=ByteArray(end.size);var count=0;var tc=0;var cap:ByteArrayOutputStream?=null
   while(true){val v=input.read();if(v<0)break;val b=v.toByte();val c=cap
    if(c==null){if(count<win.size)win[count++]=b else{System.arraycopy(win,1,win,0,win.size-1);win[win.size-1]=b};if(count==win.size&&win.contentEquals(sig)){cap=ByteArrayOutputStream().apply{write(sig)};tc=0}}
    else{c.write(v);if(tc<tail.size)tail[tc++]=b else{System.arraycopy(tail,1,tail,0,tail.size-1);tail[tail.size-1]=b}
     if(tc==tail.size&&tail.contentEquals(end)){val im=Image(ByteArrayInputStream(c.toByteArray()),512.0,512.0,true,true);if(!im.isError&&im.width>=48&&im.height>=48)return@use im;cap=null;count=0;tc=0}else if(c.size()>8*1024*1024){cap=null;count=0;tc=0}}
   };null
  }}catch(_:Exception){null}
 }
 private fun execute(){
  if(processing)return;if(files.isEmpty()){message("Sélectionne d'abord des fichiers.");return};val dest=output?:run{message("Définis d'abord l'emplacement de sortie !");return};val src=ordered()
  if(mode=="SPLIT"&&src.size!=1){message("Le découpage nécessite un seul fichier PKG.");return};if(!analyze(src.first()).valid){message("En-tête PKG PS3/PS4/PS5 non reconnu.");return}
  if(mode=="MERGE")try{validateParts(src)}catch(e:Exception){message(e.message?: "Séquence invalide");return}
  val expected=hashField.text.trim();if(verify.isSelected&&expected.isNotEmpty()&&!expected.matches(Regex("[0-9a-fA-F]{64}"))){message("Le SHA-256 attendu doit contenir 64 caractères hexadécimaux.");return}
  processing = true; cancelled.set(false); go.isDisable = true; cancel.isDisable = false; progress.progress = 0.0; status.text = if (mode == "SPLIT") "Découpage en cours…" else "Fusion en cours…"
  val doVerify=verify.isSelected;val deleteAfter=deleteSources.isSelected
  Thread { try { val hash = if (mode == "SPLIT") splitFile(src.single(), dest, doVerify) else mergeFiles(src, dest, expected, doVerify); Platform.runLater { lastHash = hash; if (hash != null) hashLabel.text = "SHA-256 : " + hash; progress.progress = 1.0; status.text = if (mode == "SPLIT") "Découpage réussi — parties de 3,9 Go maximum." else "Fusion terminée avec succès."; finish(); if (deleteAfter && mode == "MERGE") src.forEach { try { Files.deleteIfExists(it) } catch (_: Exception) {} } } } catch (e: Exception) { Platform.runLater { status.text = if (cancelled.get()) "Traitement annulé." else "Échec : " + (e.message ?: e.javaClass.simpleName); finish() } } }.apply { isDaemon = true }.start()
 }
 private fun finish(){processing=false;go.isDisable=false;cancel.isDisable=true}
 private fun splitFile(source:Path,folder:Path,doVerify:Boolean):String?{
  val max=3_900_000_000L;val total=Files.size(source);if(total<=0)error("Fichier source vide ou illisible");val made=mutableListOf<Path>()
  try{FileChannel.open(source,StandardOpenOption.READ).use{input->val base=source.fileName.toString().substringBeforeLast('.',source.fileName.toString()).ifBlank{"package"};var off=0L;var index=0
   while(off<total){if(cancelled.get())throw InterruptedException("Annulé");val start=off;val len=min(max,total-off);val part=folder.resolve(base+"_"+String.format(Locale.US,"%02d",index)+".pkg");Files.newOutputStream(part,StandardOpenOption.CREATE_NEW).close();made.add(part)
    FileChannel.open(part,StandardOpenOption.WRITE).use{out->copyRange(input,out,start,len){done->val pct=100.0*(off+done)/total;Platform.runLater{progress.progress=pct/100;status.text=sizeText(off+done)+" / "+sizeText(total)+" ("+pct.toInt()+"%)"} };out.force(true)}
    if(Files.size(part)!=len)error("Taille incorrecte pour "+part.fileName);if(doVerify){val a=shaRange(input,start,len);val b=sha(part)?:error("Relecture impossible");if(!a.equals(b,true))error("SHA-256 différent pour "+part.fileName)}
    off+=len;index++
   }
  }; return if (doVerify) sha(source) else null } catch (e: Exception) { made.forEach { try { Files.deleteIfExists(it) } catch (_: Exception) {} }; throw e }
 }
 private fun mergeFiles(parts:List<Path>,dest:Path,expected:String,doVerify:Boolean):String?{
  if(parts.any{it.toAbsolutePath().normalize()==dest.toAbsolutePath().normalize()})error("Le fichier de sortie ne peut pas être une source.");val total=parts.sumOf{Files.size(it)};if(total<=0)error("Sources vides");val combined=if(doVerify)shaCombined(parts)else null
  try{FileChannel.open(dest,StandardOpenOption.CREATE,StandardOpenOption.TRUNCATE_EXISTING,StandardOpenOption.WRITE).use{out->var done=0L;parts.forEach{p->if(cancelled.get())throw InterruptedException("Annulé");FileChannel.open(p,StandardOpenOption.READ).use{input->var pos=0L;val size=input.size();val b=ByteBuffer.allocateDirect(16*1024*1024);while(pos<size){if(cancelled.get())throw InterruptedException("Annulé");b.clear();b.limit(min(b.capacity().toLong(),size-pos).toInt());val n=input.read(b,pos);if(n<=0)error("Lecture interrompue : "+p.fileName);b.flip();while(b.hasRemaining())out.write(b);pos+=n;done+=n;val pct=100.0*done/total;Platform.runLater{progress.progress=pct/100;status.text=sizeText(done)+" / "+sizeText(total)+" ("+pct.toInt()+"%)"}}}};out.force(true);if(out.size()!=total)error("Taille finale incohérente")}
   if(doVerify){val actual=sha(dest)?:error("Relecture du résultat impossible");if(!actual.equals(combined,true))error("SHA-256 différent : le résultat ne correspond pas aux sources.");if(expected.isNotEmpty()&&!actual.equals(expected,true))error("Le SHA-256 ne correspond pas à l'empreinte attendue.");return actual};return null
  }catch(e:Exception){try{Files.deleteIfExists(dest)}catch(_:Exception){};throw e}
 }
 private fun copyRange(input:FileChannel,out:FileChannel,start:Long,length:Long,update:(Long)->Unit){val b=ByteBuffer.allocateDirect(16*1024*1024);var pos=start;var done=0L;while(done<length){if(cancelled.get())throw InterruptedException("Annulé");b.clear();b.limit(min(b.capacity().toLong(),length-done).toInt());val n=input.read(b,pos);if(n<=0)error("Lecture source interrompue");b.flip();while(b.hasRemaining())out.write(b);pos+=n;done+=n;update(done)}}
 private fun validateParts(ps:List<Path>){val names=ps.map{it.fileName.toString()};val patterns=listOf(Regex("""^(.*)_([0-9]+)\.pkg$""",RegexOption.IGNORE_CASE),Regex("""^(.*)\.pkg\.([0-9]+)$""",RegexOption.IGNORE_CASE));for(re in patterns){val ms=names.map{re.matchEntire(it)};if(ms.all{it!=null}){if(ms.map{it!!.groupValues[1].lowercase(Locale.ROOT)}.distinct().size!=1)error("Les parties ne proviennent pas du même fichier.");val ids=ms.map{it!!.groupValues[2].toInt()};if(ids.firstOrNull()!=0)error("La première partie doit être la partie 00.");ids.forEachIndexed{i,v->if(i!=v)error("Partie manquante ou mal ordonnée.")};return}};if(names.any{n->patterns.any{it.matches(n)}})error("Noms de parties incompatibles ou parties manquantes.")}
 private fun sha(p:Path):String?=try{val d=MessageDigest.getInstance("SHA-256");Files.newInputStream(p).use{input->val b=ByteArray(1024*1024);while(true){if(cancelled.get())throw InterruptedException("Annulé");val n=input.read(b);if(n<0)break;if(n>0)d.update(b,0,n)}};d.digest().joinToString(""){"%02x".format(it)}}catch(e:InterruptedException){throw e}catch(_:Exception){null}
 private fun shaCombined(ps:List<Path>):String{val d=MessageDigest.getInstance("SHA-256");val b=ByteArray(1024*1024);ps.forEach{p->Files.newInputStream(p).use{input->while(true){if(cancelled.get())throw InterruptedException("Annulé");val n=input.read(b);if(n<0)break;if(n>0)d.update(b,0,n)}}};return d.digest().joinToString(""){"%02x".format(it)}}
 private fun shaRange(ch:FileChannel,start:Long,len:Long):String{val d=MessageDigest.getInstance("SHA-256");val b=ByteBuffer.allocate(1024*1024);var pos=start;var left=len;while(left>0){b.clear();b.limit(min(b.capacity().toLong(),left).toInt());val n=ch.read(b,pos);if(n<=0)error("Lecture source incomplète pendant le SHA-256");d.update(b.array(),0,n);pos+=n;left-=n};return d.digest().joinToString(""){"%02x".format(it)}}
 private fun suggestName(): String { if (files.isEmpty()) return "merged"; val f = ordered().first().fileName.toString(); val m = Regex("""^(.*?)[._\- ]?(?:part)?[._\- ]?(\d+)$""", RegexOption.IGNORE_CASE).find(f); return (m?.groupValues?.get(1)?.trimEnd('.', '_', '-') ?: f).removeSuffix(".pkg") }
 private fun natural(a:String,b:String):Int{val re=Regex("""(\d+|\D+)""");val x=re.findAll(a).map{it.value}.toList();val y=re.findAll(b).map{it.value}.toList();for(i in 0 until min(x.size,y.size)){val p=x[i];val q=y[i];val c=if(p.first().isDigit()&&q.first().isDigit()){val u=p.trimStart('0').ifEmpty{"0"};val v=q.trimStart('0').ifEmpty{"0"};if(u.length!=v.length)u.length-v.length else u.compareTo(v)}else p.compareTo(q,true);if(c!=0)return c};return x.size-y.size}
 private fun sizeText(n: Long): String { if (n <= 0) return "0 o"; val u = arrayOf("o", "Ko", "Mo", "Go", "To"); var v = n.toDouble(); var i = 0; while (v >= 1024 && i < u.lastIndex) { v /= 1024; i++ }; return if (i == 0) "$n o" else String.format(Locale.US, "%.2f %s", v, u[i]) }
 private fun copyHash(){val h=lastHash?:run{message("Aucun SHA-256 disponible.");return};val c=javafx.scene.input.ClipboardContent();c.putString(h);javafx.scene.input.Clipboard.getSystemClipboard().setContent(c);message("SHA-256 copié.")}
 private fun dialogPanel(title: String): VBox {
  val c = skin()
  return VBox(10.0).apply {
   padding = Insets(18.0)
   prefWidth = 350.0
   style = "-fx-background-color:${c.bg};-fx-border-color:${c.edge};-fx-border-width:2px;-fx-background-radius:10px;-fx-border-radius:10px;"
   children.add(Label(title).apply {
    style = "-fx-text-fill:${c.primary};-fx-font-size:15px;-fx-font-weight:bold;-fx-padding:0 0 8px 0;"
   })
  }
 }
 private fun dialogButton(label: String, primary: Boolean = false, action: () -> Unit): Button {
  val c = skin()
  return Button(label).apply {
   maxWidth = Double.MAX_VALUE
   prefHeight = 42.0
   style = if (primary)
    "-fx-background-color:${c.go.first};-fx-border-color:${c.go.second};-fx-border-width:1.5px;-fx-background-radius:7px;-fx-border-radius:7px;-fx-text-fill:white;-fx-font-size:12px;-fx-font-weight:bold;"
   else
    "-fx-background-color:transparent;-fx-border-color:${c.edge};-fx-border-width:1px;-fx-background-radius:7px;-fx-border-radius:7px;-fx-text-fill:white;-fx-font-size:12px;-fx-font-weight:bold;-fx-alignment:center-left;"
   setOnAction { action() }
  }
 }
 private fun showMenu() {
  if (processing) { message("Traitement en cours !"); return }
  val dialog = Dialog<Unit>()
  dialog.title = "PS PKG Freedom Hub"
  dialog.initOwner(stage)
  dialog.initModality(Modality.NONE)
  dialog.dialogPane.buttonTypes.add(ButtonType.CANCEL)
  val panel = dialogPanel(if (lang == "en") "⚙️ MENU OPTIONS" else "⚙️ OPTIONS DU MENU")
  fun add(label: String, action: () -> Unit) {
   panel.children.add(dialogButton(label) { dialog.hide(); action() })
  }
  val switchLabel = if (mode == "SPLIT") tr("modeMerge") else tr("modeSplit")
  add(switchLabel) {
   mode = if (mode == "MERGE") "SPLIT" else "MERGE"
   output = null
   build()
  }
  add(tr("universeMenu")) { chooseTheme() }
  add(tr("lang")) { chooseLanguage() }
  add(tr("update")) { checkForUpdates() }
  add(tr("bug")) { reportBug() }
  add(tr("about")) { message("PS PKG Freedom Hub Desktop v2.1.0") }
  dialog.dialogPane.content = panel
  dialog.dialogPane.style = "-fx-background-color:transparent;"
  dialog.setOnShown { Platform.runLater { dialog.dialogPane.lookupButton(ButtonType.CANCEL)?.let { it.isVisible = false; it.isManaged = false } } }
  dialog.show()
 }
 private fun reportBug() {
  val dialog = Dialog<Unit>()
  dialog.title = tr("bug")
  dialog.initOwner(stage)
  dialog.initModality(Modality.NONE)
  dialog.dialogPane.buttonTypes.add(ButtonType.CANCEL)
  val panel = dialogPanel(if (lang == "en") "🐞 REPORT A BUG" else "🐞 SIGNALER UN BUG")
  val c = skin()
  panel.children.add(Label(if (lang == "en") "PROBLEM DESCRIPTION" else "DESCRIPTION DU PROBLÈME").apply {
   style = "-fx-text-fill:${c.secondary};-fx-font-family:monospace;-fx-font-size:10px;-fx-font-weight:bold;"
  })
  val description = TextArea().apply {
   promptText = if (lang == "en") "Describe the problem…" else "Décris le problème rencontré…"
   prefRowCount = 5
   isWrapText = true
   style = "-fx-control-inner-background:${c.bg};-fx-text-fill:white;-fx-prompt-text-fill:${c.dim};-fx-background-color:${c.bg};-fx-border-color:${c.edge};-fx-border-radius:6px;"
  }
  panel.children.add(description)
  var screenshot: Path? = null
  val screenshotLabel = Label(if (lang == "en") "No screenshot selected" else "Aucune capture sélectionnée").apply {
   style = "-fx-text-fill:${c.dim};-fx-font-size:10px;"
   isWrapText = true
  }
  panel.children.add(dialogButton(if (lang == "en") "📎 Attach a screenshot" else "📎 Joindre une capture d’écran") {
   val file = FileChooser().apply {
    title = if (lang == "en") "Choose a screenshot" else "Choisir une capture d’écran"
    extensionFilters.add(FileChooser.ExtensionFilter("Images", "*.png", "*.jpg", "*.jpeg", "*.webp"))
   }.showOpenDialog(stage)
   if (file != null) {
    screenshot = file.toPath()
    screenshotLabel.text = file.name
   }
  })
  panel.children.add(screenshotLabel)
  val sendStatus = Label("").apply {
   isWrapText = true
   style = "-fx-text-fill:undefined;-fx-font-size:10px;-fx-font-weight:bold;"
  }
  panel.children.add(sendStatus)
  lateinit var send: Button
  send = dialogButton(if (lang == "en") "SEND REPORT" else "ENVOYER LE SIGNALEMENT", true) {
   val report = description.text.trim()
   if (report.isBlank()) {
    description.promptText = if (lang == "en") "Please describe the problem first." else "Décris d’abord le problème."
    description.requestFocus()
    return@dialogButton
   }
   val attachment = screenshot
   if (attachment != null && Files.size(attachment) > 5L * 1024L * 1024L) {
    message(if (lang == "en") "The screenshot must be 5 MB or smaller." else "La capture doit faire 5 Mo maximum.")
    return@dialogButton
   }
   send.isDisable = true
   send.text = if (lang == "en") "SENDING…" else "ENVOI EN COURS…"
   sendBugReportDirect(report, attachment, dialog, send, sendStatus) {
    description.clear()
    screenshot = null
    screenshotLabel.text = if (lang == "en") "No screenshot selected" else "Aucune capture sélectionnée"
   }
  }
  panel.children.add(send)
  panel.children.add(dialogButton(if (lang == "en") "CANCEL" else "ANNULER") { dialog.hide() })
  dialog.dialogPane.content = panel
  dialog.dialogPane.style = "-fx-background-color:transparent;"
  dialog.setOnShown { Platform.runLater { dialog.dialogPane.lookupButton(ButtonType.CANCEL)?.let { it.isVisible = false; it.isManaged = false } } }
  dialog.show()
 }
 private fun sendBugReportDirect(description: String, screenshot: Path?, dialog: Dialog<Unit>, sendButton: Button, sendStatus: Label, resetForm: () -> Unit) {
  Thread {
   try {
    val diagnostics = buildString {
     appendLine("Application : PS PKG Freedom Hub Desktop")
     appendLine("Version : 2.1.0")
     appendLine("Système : " + System.getProperty("os.name") + " " + System.getProperty("os.version"))
     appendLine("Architecture : " + System.getProperty("os.arch"))
     appendLine("Mode : " + mode)
     appendLine("Univers : " + theme)
     appendLine("Langue : " + lang)
     appendLine("Java : " + System.getProperty("java.version"))
    }
    fun json(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\""
    val endpoint: String
    val payload: String
    if (screenshot == null) {
     endpoint = "https://api.emailjs.com/api/v1.0/email/send"
     payload = "{" +
      "\"service_id\":\"service_fgrpqil\"," +
      "\"template_id\":\"template_bchg944\"," +
      "\"user_id\":\"07lousmtZhhwtJZAG\"," +
      "\"template_params\":{" +
       "\"subject\":\"Bug report - PS PKG Freedom Hub 2.1.0\"," +
       "\"message\":" + json(description) + "," +
       "\"diagnostics\":" + json(diagnostics) +
      "}}"
    } else {
     val imageBytes = Files.readAllBytes(screenshot)
     if (imageBytes.isEmpty()) error("La capture sélectionnée est vide.")
     if (imageBytes.size > 5 * 1024 * 1024) error("La capture dépasse la limite de 5 Mo.")
     val mime = when (screenshot.fileName.toString().substringAfterLast('.', "").lowercase(Locale.ROOT)) {
      "png" -> "image/png"
      "webp" -> "image/webp"
      else -> "image/jpeg"
     }
     payload = "{" +
      "\"token\":" + json("RIDA_PKG_HUB_2026_PRIVATE_TOKEN") + "," +
      "\"description\":" + json(description) + "," +
      "\"diagnostics\":" + json(diagnostics) + "," +
      "\"fileName\":" + json(screenshot.fileName.toString().replace("\\", "_").replace("\"", "").replace("\r", "").replace("\n", "")) + "," +
      "\"mimeType\":" + json(mime) + "," +
      "\"screenshotBase64\":" + json(java.util.Base64.getEncoder().encodeToString(imageBytes)) +
      "}"
     endpoint = "https://script.google.com/macros/s/AKfycbwmqwamqIUSd5eIpIHy8JBKOPk9pWzHgY1HnVl7qzyjU-6UvtpmKkLdlQu2zWYpMgo/exec"
    }
    val connection = (java.net.URL(endpoint).openConnection() as java.net.HttpURLConnection).apply {
     requestMethod = "POST"
     connectTimeout = 20000
     readTimeout = 60000
     doOutput = true
     instanceFollowRedirects = true
     setRequestProperty("Accept", if (screenshot == null) "application/json" else "text/plain")
     setRequestProperty("Content-Type", "application/json; charset=utf-8")
    }
    val responseCode: Int
    val responseText: String
    try {
     connection.outputStream.use { it.write(payload.toByteArray(StandardCharsets.UTF_8)) }
     responseCode = connection.responseCode
     responseText = try {
      val stream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
      stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() } ?: ""
     } catch (_: Exception) { "" }
    } finally {
     connection.disconnect()
    }
    val ok = responseCode == 200 && responseText.trim().equals("OK", true)
    Platform.runLater {
     sendButton.isDisable = false
     sendButton.text = if (lang == "en") "SEND REPORT" else "ENVOYER LE SIGNALEMENT"
     if (ok) {
      sendStatus.text = if (lang == "en") "✓ Report sent successfully. You can send another one or close this window." else "✓ Signalement envoyé avec succès. Tu peux en envoyer un autre ou fermer cette fenêtre."
      resetForm()
     } else {
      sendStatus.text = (if (lang == "en") "Sending failed: " else "Échec de l’envoi : ") + (responseText.take(180).ifBlank { "HTTP " + responseCode })
     }
    }
   } catch (e: Exception) {
    Platform.runLater {
     sendButton.isDisable = false
     sendButton.text = if (lang == "en") "SEND REPORT" else "ENVOYER LE SIGNALEMENT"
     val details = generateSequence<Throwable>(e) { it.cause }
      .take(5)
      .map { cause -> cause.javaClass.simpleName + (cause.message?.let { ": $it" } ?: "") }
      .distinct()
      .joinToString(" → ")
     sendStatus.text = (if (lang == "en") "Sending failed: " else "Échec de l’envoi : ") + details.take(260)
    }
   }
  }.apply { isDaemon = true; name = "desktop-bug-report" }.start()
 }
 private fun checkForUpdates() {
  if (processing) { message("Traitement en cours !"); return }
  status.text = if (lang == "en") "Checking for updates…" else "Recherche des mises à jour…"
  Thread {
   try {
    val client = HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build()
    val api = URI("https://api.github.com/repos/Ridagames/PS-PKG-FREEDOM-HUB/releases")
    val request = HttpRequest.newBuilder(api).timeout(java.time.Duration.ofSeconds(25)).header("Accept", "application/vnd.github+json").header("X-GitHub-Api-Version", "2022-11-28").GET().build()
    val response = client.send(request, HttpResponse.BodyHandlers.ofString())
    if (response.statusCode() !in 200..299) error("GitHub a répondu HTTP " + response.statusCode())
    val json = response.body()
    val tagMatcher = Pattern.compile(""""tag_name"\s*:\s*"desktop-v([^"]+)"""").matcher(json)
    if (!tagMatcher.find()) error(if (lang == "en") "No desktop release has been published yet." else "Aucune version Desktop n'a encore été publiée.")
    val remoteVersion = tagMatcher.group(1)
    val currentVersion = System.getProperty("app.version", "2.1.0")
    if (compareVersions(remoteVersion, currentVersion) <= 0) {
     Platform.runLater {
      status.text = if (lang == "en") "Application is up to date." else "Application à jour."
      message(if (lang == "en") "You already have the latest desktop version ($currentVersion)." else "Tu possèdes déjà la dernière version Desktop ($currentVersion).")
     }
     return@Thread
    }
    val assetsStart = json.indexOf("\"assets\"", tagMatcher.end())
    if (assetsStart < 0) error("Liste des téléchargements introuvable.")
    val assetsEnd = json.indexOf("]", assetsStart)
    if (assetsEnd < 0) error("Liste des téléchargements invalide.")
    val assetsJson = json.substring(assetsStart, assetsEnd + 1)
    val assetMatcher = Pattern.compile(""""name"\s*:\s*"([^"]+)".*?"browser_download_url"\s*:\s*"([^"]+)"""", Pattern.DOTALL).matcher(assetsJson)
    val assets = mutableMapOf<String, String>()
    while (assetMatcher.find()) assets[assetMatcher.group(1)] = assetMatcher.group(2)
    val os = System.getProperty("os.name").lowercase(Locale.ROOT)
    val wanted = when {
     os.contains("win") -> "windows-portable.zip"
     os.contains("mac") -> "macos-portable.zip"
     os.contains("linux") -> "linux-portable.tar.gz"
     else -> error("Système non pris en charge : " + os)
    }
    val selected = assets.entries.firstOrNull { it.key.lowercase(Locale.ROOT).endsWith(wanted) }
     ?: error("Le téléchargement pour " + System.getProperty("os.name") + " est absent de la version " + remoteVersion + ".")
    val downloads = Paths.get(System.getProperty("user.home"), "Downloads")
    Files.createDirectories(downloads)
    val destination = downloads.resolve(selected.key)
    val downloadRequest = HttpRequest.newBuilder(URI(selected.value)).timeout(java.time.Duration.ofMinutes(10)).header("User-Agent", "PS-PKG-Freedom-Hub").GET().build()
    val downloadResponse = client.send(downloadRequest, HttpResponse.BodyHandlers.ofFile(destination))
    if (downloadResponse.statusCode() !in 200..299) { Files.deleteIfExists(destination); error("Téléchargement impossible : HTTP " + downloadResponse.statusCode()) }
    Platform.runLater {
     status.text = if (lang == "en") "Update downloaded." else "Mise à jour téléchargée."
     message((if (lang == "en") "Version " else "Version ") + remoteVersion + (if (lang == "en") " downloaded to:" else " téléchargée dans :") + "\\n" + destination.toAbsolutePath() + (if (os.contains("win")) "\\n\\nExtract the ZIP, then launch PS PKG Freedom Hub.exe." else ""))
     try { Desktop.getDesktop().open(downloads.toFile()) } catch (_: Exception) {}
    }
   } catch (e: Exception) {
    Platform.runLater {
     status.text = if (lang == "en") "Update check failed." else "Échec de la vérification."
     message(e.message ?: "Erreur pendant la recherche de mise à jour.")
    }
   }
  }.apply { isDaemon = true; name = "desktop-update-check" }.start()
 }
 private fun compareVersions(a: String, b: String): Int {
  val left = a.split(".", "-", "+").map { it.toLongOrNull() ?: 0L }
  val right = b.split(".", "-", "+").map { it.toLongOrNull() ?: 0L }
  for (i in 0 until maxOf(left.size, right.size)) {
   val x = left.getOrElse(i) { 0L }
   val y = right.getOrElse(i) { 0L }
   if (x != y) return x.compareTo(y)
  }
  return 0
 }
 private fun chooseTheme(){val labels=arrayOf("🔵 Sombre Classique","⚡ Fortnite Battle Royale","🪓 God of War Ragnarök");val keys=arrayOf("CLASSIC","FORTNITE","GOW");ChoiceDialog(labels[keys.indexOf(theme).coerceAtLeast(0)],*labels).apply{title="Univers gaming";headerText="🌟 CHOISIS TON UNIVERS GAMING"}.showAndWait().ifPresent{theme=keys[labels.indexOf(it)];build()}}
 private fun chooseLanguage(){val labels=arrayOf("Français","English","Español","Português","Deutsch");val keys=arrayOf("fr","en","es","pt","de");ChoiceDialog(labels[keys.indexOf(lang).coerceAtLeast(0)],*labels).apply{title="Langue / Language"}.showAndWait().ifPresent{lang=keys[labels.indexOf(it)];build()}}
 private fun open(url:String){try{Desktop.getDesktop().browse(URI(url))}catch(e:Exception){message("Ouverture impossible : "+e.message)}}
 private fun message(s:String){Alert(Alert.AlertType.INFORMATION,s,ButtonType.OK).apply{title="PS PKG Freedom Hub";headerText=null}.showAndWait()}
 private fun stopAll(){stopMedia()}
 override fun stop(){stopAll()}
}
fun main(){Application.launch(DesktopApp::class.java)}
