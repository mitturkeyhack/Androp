package com.erkamyazilim.androp

import android.content.*
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File

/** Bundan uzun yazılar sıradan .txt dosyası olarak gider. */
const val NOTE_LIMIT=400_000L

fun Androp.noteItem(text:String):Item {
    val dir=File(cacheDir,"notes").apply { mkdirs() }
    dir.listFiles()?.filter { System.currentTimeMillis()-it.lastModified()>86_400_000 }?.forEach { it.delete() }
    val file=File(dir,uuid()+".txt").apply { writeText(text) }
    val short=text.replace(Regex("\\s+")," ").trim()
    val source=Uri.fromFile(file).toString()
    return Item(if(linkIn(text)!=null) "Bağlantı.txt" else "Metin.txt",file.length(),"file",sources=listOf(source),
        note=if(file.length()>NOTE_LIMIT) "" else if(short.length>140) short.take(139)+"…" else short)
}
/** Yazıdaki ilk web adresi. Yalnızca http ve https açılır. */
fun linkIn(text:String)=Regex("https?://[^\\s<>\"']+",RegexOption.IGNORE_CASE).find(text)?.value?.trimEnd('.',',',')',';','!','?')

fun Context.copyText(text:String) {
    getSystemService(ClipboardManager::class.java)!!.setPrimaryClip(ClipData.newPlainText("Androp",text))
}
fun Context.pasteText()=getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount>0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.trim().orEmpty()

const val FOLDER_LIMIT=5000
/** Klasördeki bütün dosyalar, köke göre yollarıyla. */
fun Context.folderItems(tree:Uri):List<Item> {
    runCatching { contentResolver.takePersistableUriPermission(tree,Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    val top=DocumentsContract.getTreeDocumentId(tree)
    val name=contentResolver.query(DocumentsContract.buildDocumentUriUsingTree(tree,top),arrayOf("_display_name"),null,null,null)?.use { if(it.moveToFirst()) it.getString(0) else null } ?: "Klasör"
    val out=ArrayList<Item>()
    val queue=ArrayDeque(listOf(top to name))
    while(queue.isNotEmpty() && out.size<FOLDER_LIMIT) {
        val (id,path)=queue.removeFirst()
        contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree,id),arrayOf("document_id","_display_name","mime_type","_size"),null,null,null)?.use { c ->
            while(c.moveToNext() && out.size<FOLDER_LIMIT) {
                val child=c.getString(1) ?: continue
                if(c.getString(2)==DocumentsContract.Document.MIME_TYPE_DIR) queue.add(c.getString(0) to "$path/$child")
                else out+=Item(child,c.getLong(3).coerceAtLeast(0),"file",folder=path,sources=listOf(DocumentsContract.buildDocumentUriUsingTree(tree,c.getString(0)).toString()))
            }
        }
    }
    return out.sortedBy { it.folder.lowercase() }
}

/** Listelerde tek satır: bir klasör bütün dosyalarıyla ya da tek bir öğe. */
class Pack(val name:String,val folder:Boolean,val items:List<Item>) {
    val size get()=items.sumOf { it.size }
}
fun packs(items:List<Item>):List<Pack> {
    val roots=LinkedHashMap<String,MutableList<Item>>()
    items.forEach { roots.getOrPut(if(it.folder.isEmpty()) "\u0000"+it.id else it.folder.substringBefore('/')) { mutableListOf() }+=it }
    return roots.map { (key,rows) -> if(key[0]=='\u0000') Pack(rows[0].note.ifEmpty { rows[0].name },false,rows) else Pack(key,true,rows) }
}
/** Klasörün animasyonda görünen ilk üç dalı: alt klasörler dosya sayısıyla, dosyalar uzantısıyla. */
fun branches(items:List<Item>):List<Pair<String,Boolean>> {
    val root=items.firstOrNull()?.folder?.substringBefore('/') ?: return emptyList()
    val inner=items.filter { it.folder.startsWith("$root/") }.groupBy { it.folder.removePrefix("$root/").substringBefore('/') }
    return (inner.map { it.value.size.toString() to true }+items.filter { it.folder==root }.map { it.name.substringAfterLast('.',"•").uppercase().take(4) to false }).take(3)
}
