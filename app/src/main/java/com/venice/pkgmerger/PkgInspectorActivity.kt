package com.venice.pkgmerger

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.util.Base64
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import java.util.concurrent.Executors

/** Explorateur en lecture seule : l'index du package est parcouru sans extraction complète. */
class PkgInspectorActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var metadata: TextView
    private lateinit var tree: LinearLayout
    private var inspection: DumpForgeInfo? = null
    private var selectedUri: Uri? = null
    private var selectedExtension: String = "pkg"
    private val expanded = mutableSetOf<String>()
    private var filter = ""
    private var indexedActivities:List<DumpForgeFile> = emptyList()
    private var indexedExecutables:List<DumpForgeFile> = emptyList()
    private var indexedTrophies:List<DumpForgeFile> = emptyList()
    private data class TreeEntry(val path:String,val directory:Boolean,val size:Long)
    private var treeEntries:List<TreeEntry> = emptyList()
    private var childrenByParent:Map<String,List<TreeEntry>> = emptyMap()
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14),dp(14),dp(14),dp(14)); setBackgroundColor(Color.rgb(15,23,42)) }
        root.addView(TextView(this).apply { text="🔍  PKG INSPECTOR"; textSize=20f; setTextColor(Color.WHITE); typeface=Typeface.DEFAULT_BOLD })
        root.addView(Button(this).apply { text="📂 Sélectionner un package"; setOnClickListener { choosePackage() } }, LinearLayout.LayoutParams(-1,dp(46)))
        metadata = TextView(this).apply { text="Sélectionne un package pour afficher ses informations."; textSize=12f; setTextColor(Color.LTGRAY); setPadding(dp(10),dp(10),dp(10),dp(10)); setBackgroundColor(Color.rgb(30,41,59)) }
        root.addView(metadata, LinearLayout.LayoutParams(-1,-2))
        root.addView(Button(this).apply { text="🖼 Artwork / Jaquette"; setOnClickListener { showArtwork() } },LinearLayout.LayoutParams(-1,dp(42)))
        val categories=LinearLayout(this).apply { orientation=LinearLayout.HORIZONTAL }
        categories.addView(Button(this).apply { text="🏆 Trophées"; setOnClickListener { showTrophies() } },LinearLayout.LayoutParams(0,dp(42),1f))
        categories.addView(Button(this).apply { text="🎮 Activités"; setOnClickListener { showCategoryFiles("Activités",indexedActivities) } },LinearLayout.LayoutParams(0,dp(42),1f))
        categories.addView(Button(this).apply { text="⚙ Exécutables"; setOnClickListener { showCategoryFiles("Exécutables",indexedExecutables) } },LinearLayout.LayoutParams(0,dp(42),1f))
        root.addView(categories,LinearLayout.LayoutParams(-1,dp(46)))
        val search = EditText(this).apply { hint="Rechercher un fichier ou dossier…"; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY); addTextChangedListener(object: android.text.TextWatcher { override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}; override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){ filter=s?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty(); renderTree() }; override fun afterTextChanged(s:android.text.Editable?){} }) }
        root.addView(search, LinearLayout.LayoutParams(-1,dp(48)))
        val scroll = ScrollView(this).apply { isFillViewport=false; overScrollMode=View.OVER_SCROLL_IF_CONTENT_SCROLLS }
        tree = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL }
        scroll.addView(tree); root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        root.addView(Button(this).apply { text="← Retour au menu"; setOnClickListener { finish() } },LinearLayout.LayoutParams(-1,dp(44)))
        setContentView(root)
    }

    private fun choosePackage() {
        val i=Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type="*/*"; addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) }
        startActivityForResult(i,7412)
    }
    @Deprecated("Compatibilité avec la structure actuelle du projet")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(requestCode!=7412 || resultCode!=RESULT_OK) return
        val uri=data?.data ?: return
        try { contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_:Exception) {}
        val name=try { contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use { if(it.moveToFirst()) it.getString(0) ?: "package.pkg" else "package.pkg" } ?: "package.pkg" } catch (_:Exception) { "package.pkg" }
        val ext=name.substringAfterLast('.',"").lowercase(Locale.ROOT)
        selectedUri=uri
        selectedExtension=ext
        if(ext !in setOf("pkg","exfat","ffpkg","ffpfs")) {
            Toast.makeText(this,"Format non pris en charge. Formats acceptés : PKG, EXFAT, FFPKG et FFPFS.",Toast.LENGTH_LONG).show()
            return
        }
        metadata.text="Analyse du package…\nLecture des index internes, sans extraction."
        tree.removeAllViews()
        worker.execute {
            val result=DumpForgeInspector.inspectFile(this,uri,ext)
            val index=result?.let { buildTreeIndex(it) }
            runOnUiThread {
                if(isFinishing || isDestroyed) return@runOnUiThread
                if(result==null) { metadata.text="Inspection impossible : package chiffré, illisible ou non pris en charge."; return@runOnUiThread }
                inspection=result
                indexedTrophies=result.files.filter { isTrophyFile(it.path) }
                indexedActivities=result.files.filter { isActivityFile(it.path) }
                indexedExecutables=result.files.filter { isExecutableFile(it.path) }
                treeEntries=index?.first.orEmpty()
                childrenByParent=index?.second.orEmpty()
                expanded.clear()
                metadata.text=buildString {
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
                    result.details.forEach { append("\n• ").append(it) }
                    result.findings.forEach { append("\n⚠ ").append(it) }
                }
                renderTree()
            }
        }
    }

    private fun buildTreeIndex(data:DumpForgeInfo):Pair<List<TreeEntry>,Map<String,List<TreeEntry>>> {
        val dirs=HashSet<String>()
        data.files.forEach { file ->
            val parts=file.path.split('/')
            for(i in 1 until parts.size) dirs.add(parts.take(i).joinToString("/"))
        }
        dirs.addAll(data.emptyDirs)
        val entries=ArrayList<TreeEntry>(dirs.size+data.files.size)
        dirs.forEach { entries.add(TreeEntry(it,true,0L)) }
        data.files.forEach { entries.add(TreeEntry(it.path,false,it.size)) }
        val sorted=entries.sortedWith(compareBy<TreeEntry>({ !it.directory },{ it.path.substringAfterLast('/').lowercase(Locale.ROOT) }))
        val grouped=sorted.groupBy { it.path.substringBeforeLast('/',"") }
        return Pair(sorted,grouped)
    }

    private fun renderTree() {
        if(inspection==null) return
        tree.removeAllViews()
        val rows=ArrayList<Pair<TreeEntry,Int>>()
        if(filter.isNotEmpty()) {
            treeEntries.filter { it.path.lowercase(Locale.ROOT).contains(filter) }.forEach { entry ->
                rows.add(entry to entry.path.count { it=='/' }.coerceAtMost(7))
            }
        } else {
            fun appendChildren(parent:String,depth:Int) {
                childrenByParent[parent].orEmpty().forEach { entry ->
                    rows.add(entry to depth.coerceAtMost(7))
                    if(entry.directory && entry.path in expanded) appendChildren(entry.path,depth+1)
                }
            }
            appendChildren("",0)
        }
        if(rows.isEmpty()) { addTreeRow(if(filter.isEmpty()) "Aucun fichier indexé." else "Aucun résultat."); return }
        rows.forEach { (entry,depth) ->
            val prefix="   ".repeat(depth)
            val label=if(entry.directory) {
                (if(entry.path in expanded) "▾ " else "▸ ")+prefix+"📁 "+entry.path.substringAfterLast('/')
            } else {
                prefix+(if(entry.path.substringAfterLast('.').lowercase(Locale.ROOT) in setOf("png","jpg","jpeg","webp","bmp")) "🖼 " else "📄 ")+entry.path.substringAfterLast('/')+"   "+humanSize(entry.size)
            }
            addTreeRow(label) {
                if(entry.directory && filter.isEmpty()) {
                    if(!expanded.add(entry.path)) expanded.remove(entry.path)
                    renderTree()
                } else if(!entry.directory) previewFile(entry.path,entry.size)
            }
        }
    }

    private fun isTrophyFile(path:String):Boolean {
        val p=path.lowercase(Locale.ROOT)
        return p.contains("trophy") || p.endsWith(".trp") || p.endsWith(".ucp")
    }

    private fun isActivityFile(path:String):Boolean {
        val p=path.lowercase(Locale.ROOT)
        return p.contains("/activity/") || p.contains("/activities/") || p.startsWith("activity/") || p.startsWith("activities/")
    }

    private fun isExecutableFile(path:String):Boolean {
        val p=path.lowercase(Locale.ROOT)
        val name=p.substringAfterLast('/')
        return name=="eboot.bin" || name.endsWith(".self") || name.endsWith(".sprx") || name.endsWith(".prx") || name.endsWith(".elf")
    }

    private data class TrophyEntry(val id:String,val name:String,val detail:String)

    private fun readUcpTrophies(file:DumpForgeFile):Pair<String,List<TrophyEntry>>? {
        val uri=selectedUri ?: return null
        fun read(offset:Long,length:Int)=DumpForgeInspector.readRange(this,uri,selectedExtension,file.path,offset,length)
        fun u32(bytes:ByteArray,at:Int):Long {
            if(at<0 || at+4>bytes.size) return -1L
            return ((bytes[at].toLong() and 255) shl 24) or ((bytes[at+1].toLong() and 255) shl 16) or ((bytes[at+2].toLong() and 255) shl 8) or (bytes[at+3].toLong() and 255)
        }
        val header=read(0,0x80) ?: return null
        if(header.size<0x80 || !header.copyOfRange(0,4).contentEquals(byteArrayOf(0xB2.toByte(),0x28,0xC6.toByte(),0x0A))) return null
        val files=LinkedHashMap<String,Pair<Long,Long>>()
        val tableLength=minOf((file.size-0x40L).coerceAtLeast(0L),0x40000L).toInt()
        val table=if(tableLength>=64) read(0x40L,tableLength) else null
        if(table!=null) {
            var cursor=0
            while(cursor+64<=table.size && files.size<4096) {
                val row=table.copyOfRange(cursor,cursor+64)
                val name=row.copyOfRange(32,64).toString(Charsets.US_ASCII).substringBefore('\u0000').trim()
                if(name.isBlank()) break
                val offset=u32(row,4)
                val size=u32(row,12)
                if(offset>=0 && size>0 && offset+size<=file.size) files[name]=offset to size
                cursor+=64
            }
        }
        val metaNames=files.keys.filter { it.startsWith("tropmeta_") && it.endsWith(".json") }.sorted()
        val metaName=metaNames.firstOrNull { it=="tropmeta_en-US.json" } ?: metaNames.firstOrNull { it=="tropmeta_en-GB.json" } ?: metaNames.firstOrNull() ?: return null
        val (offset,size)=files[metaName] ?: return null
        if(size<=0 || size>2L*1024L*1024L) return null
        val jsonBytes=read(offset,size.toInt()) ?: return null
        val json=try { JSONObject(jsonBytes.toString(Charsets.UTF_8)) } catch (_:Exception) { return null }
        val npid=json.optString("trophyNpCommId").takeUnless { it=="null" }.orEmpty()
        val metadata=json.optJSONObject("metadata") ?: JSONObject()
        val entries=ArrayList<TrophyEntry>()
        val trophies=metadata.optJSONArray("trophyMetadata") ?: return npid to emptyList()
        for(i in 0 until trophies.length()) {
            val item=trophies.optJSONObject(i) ?: continue
            entries.add(TrophyEntry(item.opt("id")?.toString() ?: "?",item.optString("name"),item.optString("detail")))
        }
        return npid to entries
    }

    private fun showTrophies() {
        val ucp=indexedTrophies.filter { it.path.endsWith(".ucp",true) }
        if(ucp.isEmpty()) { showCategoryFiles("Trophées",indexedTrophies); return }
        val loading=AlertDialog.Builder(this).setTitle("Trophées PS5").setMessage("Lecture des métadonnées…").create()
        loading.show()
        worker.execute {
            val parsed=ucp.firstNotNullOfOrNull { file -> readUcpTrophies(file) }
            runOnUiThread {
                loading.dismiss()
                if(isFinishing || isDestroyed) return@runOnUiThread
                if(parsed==null) {
                    Toast.makeText(this,"Les données de trophées UCP n\'ont pas pu être décodées.",Toast.LENGTH_LONG).show()
                    showCategoryFiles("Trophées",indexedTrophies)
                    return@runOnUiThread
                }
                val (npid,entries)=parsed
                if(entries.isEmpty()) { Toast.makeText(this,"Aucune entrée de trophée lisible dans les métadonnées UCP.",Toast.LENGTH_LONG).show(); return@runOnUiThread }
                val labels=entries.map { "🏆 ${it.id}  •  ${it.name.ifBlank { "Sans nom" }}" }.toTypedArray()
                AlertDialog.Builder(this).setTitle("Trophées • ${npid.ifBlank { entries.size.toString()+" trouvés" }}")
                    .setItems(labels) { _,which ->
                        val trophy=entries[which]
                        AlertDialog.Builder(this).setTitle(trophy.name.ifBlank { "Trophée ${trophy.id}" })
                            .setMessage(buildString { append("ID : ").append(trophy.id); if(trophy.detail.isNotBlank()) append("\n\n").append(trophy.detail) })
                            .setPositiveButton("Fermer",null).show()
                    }.setPositiveButton("Fermer",null).show()
            }
        }
    }
    private fun showCategoryFiles(title:String, files:List<DumpForgeFile>) {
        if(files.isEmpty()) {
            Toast.makeText(this,"Aucun fichier $title détecté dans l’index du package.",Toast.LENGTH_LONG).show()
            return
        }
        val ordered=files.sortedBy { it.path.lowercase(Locale.ROOT) }
        val labels=ordered.map { it.path.substringAfterLast('/')+"  •  "+humanSize(it.size) }.toTypedArray()
        AlertDialog.Builder(this).setTitle("$title • ${ordered.size} fichier(s)")
            .setItems(labels) { _, which -> previewFile(ordered[which].path,ordered[which].size) }
            .setPositiveButton("Fermer",null).show()
    }

    private fun showArtwork() {
        val data=inspection?.coverDataUrl.orEmpty()
        val encoded=data.substringAfter(',',"")
        if(encoded.isBlank()) { Toast.makeText(this,"Aucune jaquette disponible dans ce package.",Toast.LENGTH_SHORT).show(); return }
        try {
            val bytes=Base64.decode(encoded,Base64.DEFAULT)
            val bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.size)
            if(bitmap==null) { Toast.makeText(this,"Image de jaquette illisible.",Toast.LENGTH_SHORT).show(); return }
            val view=ImageView(this).apply { setImageBitmap(bitmap); adjustViewBounds=true; scaleType=ImageView.ScaleType.FIT_CENTER; setPadding(dp(8),dp(8),dp(8),dp(8)) }
            AlertDialog.Builder(this).setTitle("Artwork / Jaquette").setView(view).setPositiveButton("Fermer",null).show()
        } catch (_:Exception) { Toast.makeText(this,"Impossible de lire la jaquette.",Toast.LENGTH_SHORT).show() }
    }

    private fun previewFile(path:String, fileSize:Long) {
        val uri=selectedUri ?: return
        val ext=path.substringAfterLast('.',"").lowercase(Locale.ROOT)
        val image=ext in setOf("png","jpg","jpeg","webp","bmp")
        val textFile=ext in setOf("txt","json","xml","ini","cfg","log","md","yml","yaml")
        val isSfo=path.substringAfterLast('/').equals("param.sfo",true)
        val limit=if(image) 4*1024*1024 else if(textFile || isSfo) 64*1024 else 512
        val count=minOf(fileSize,limit.toLong()).toInt()
        val loading=AlertDialog.Builder(this).setTitle(path.substringAfterLast('/')).setMessage("Lecture du fichier interne…").create()
        loading.show()
        worker.execute {
            val bytes=DumpForgeInspector.readRange(this,uri,selectedExtension,path,0L,count)
            runOnUiThread {
                loading.dismiss()
                if(isFinishing || isDestroyed) return@runOnUiThread
                if(bytes==null) { Toast.makeText(this,"Aperçu impossible.",Toast.LENGTH_SHORT).show(); return@runOnUiThread }
                if(image) {
                    val bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.size)
                    if(bitmap==null) showTextPreview(path,"Image non décodable avec la fenêtre de lecture disponible.")
                    else {
                        val imageView=ImageView(this).apply { setImageBitmap(bitmap); adjustViewBounds=true; scaleType=ImageView.ScaleType.FIT_CENTER; setPadding(dp(8),dp(8),dp(8),dp(8)) }
                        AlertDialog.Builder(this).setTitle(path.substringAfterLast('/')).setView(imageView).setPositiveButton("Fermer",null).show()
                    }
                } else if(isSfo) {
                    showTextPreview(path,parseSfo(bytes) ?: "PARAM.SFO invalide ou non reconnu.")
                } else if(textFile) {
                    val content=bytes.toString(Charsets.UTF_8).replace("\u0000","")
                    showTextPreview(path,content + if(fileSize>bytes.size) "\n… aperçu limité à ${bytes.size} octets" else "")
                } else {
                    val hex=bytes.chunked(16).mapIndexed { row, chunk ->
                        (row*16).toString(16).padStart(8,'0')+"  "+chunk.joinToString(" ") { b -> "%02X".format(b.toInt() and 255) }
                    }.joinToString("\n")
                    showTextPreview(path,"Fichier binaire • ${humanSize(fileSize)}\nAperçu hexadécimal\n\n$hex")
                }
            }
        }
    }

    private fun parseSfo(bytes:ByteArray):String? {
        fun u16(at:Int):Int {
            if(at<0 || at+2>bytes.size) return -1
            return (bytes[at].toInt() and 255) or ((bytes[at+1].toInt() and 255) shl 8)
        }
        fun u32(at:Int):Long {
            if(at<0 || at+4>bytes.size) return -1L
            return (bytes[at].toLong() and 255) or ((bytes[at+1].toLong() and 255) shl 8) or ((bytes[at+2].toLong() and 255) shl 16) or ((bytes[at+3].toLong() and 255) shl 24)
        }
        if(bytes.size<20 || bytes[0]!=0.toByte() || bytes[1]!='P'.code.toByte() || bytes[2]!='S'.code.toByte() || bytes[3]!='F'.code.toByte()) return null
        val keyStart=u32(8).toInt(); val dataStart=u32(12).toInt(); val count=u32(16).toInt()
        if(keyStart !in 20..bytes.size || dataStart !in keyStart..bytes.size || count !in 1..512 || 20L+count.toLong()*16L>bytes.size) return null
        val out=StringBuilder("PARAM.SFO\n\n")
        repeat(count) { i ->
            val at=20+i*16; val keyOffset=u16(at); val format=u16(at+2); val length=u32(at+4).toInt(); val valueOffset=u32(at+12).toInt()
            val keyAt=keyStart+keyOffset; val valueAt=dataStart+valueOffset
            if(keyOffset<0 || keyAt !in 0 until bytes.size || length<0 || valueOffset<0 || valueAt<0 || valueAt.toLong()+length>bytes.size) return@repeat
            var keyEnd=keyAt; while(keyEnd<bytes.size && bytes[keyEnd].toInt()!=0) keyEnd++
            val key=bytes.copyOfRange(keyAt,keyEnd).toString(Charsets.UTF_8)
            val valueBytes=bytes.copyOfRange(valueAt,valueAt+length)
            val value=when(format) {
                0x0204 -> valueBytes.toString(Charsets.UTF_8).trimEnd('\u0000')
                0x0404 -> if(valueBytes.size>=4) ((valueBytes[0].toLong() and 255) or ((valueBytes[1].toLong() and 255) shl 8) or ((valueBytes[2].toLong() and 255) shl 16) or ((valueBytes[3].toLong() and 255) shl 24)).toString() else valueBytes.joinToString(" ") { "%02X".format(it.toInt() and 255) }
                else -> valueBytes.joinToString(" ") { "%02X".format(it.toInt() and 255) }
            }
            if(key.isNotBlank()) out.append(key).append(" = ").append(value).append('\n')
        }
        return out.toString().takeIf { it.lines().size>2 }
    }
    private fun showTextPreview(path:String, content:String) {
        val view=TextView(this).apply { text=content; textSize=11f; typeface=Typeface.MONOSPACE; setTextColor(Color.WHITE); setPadding(dp(14),dp(12),dp(14),dp(12)) }
        val scroll=ScrollView(this).apply { addView(view) }
        AlertDialog.Builder(this).setTitle(path.substringAfterLast('/')).setView(scroll).setPositiveButton("Fermer",null).show()
    }

    private fun addTreeRow(label:String, action:(()->Unit)?=null) { tree.addView(TextView(this).apply { text=label; textSize=12f; setTextColor(Color.WHITE); setPadding(dp(8),dp(9),dp(8),dp(9)); if(action!=null) { isClickable=true; isFocusable=true; setOnClickListener { action() } } }) }
    private fun humanSize(bytes:Long):String { if(bytes<1024) return "$bytes B"; val units=arrayOf("KB","MB","GB","TB"); var n=bytes.toDouble(); var i=-1; do { n/=1024.0; i++ } while(n>=1024.0 && i<units.lastIndex); return String.format(Locale.ROOT,"%.2f %s",n,units[i]) }
    override fun onDestroy() { worker.shutdownNow(); super.onDestroy() }
}