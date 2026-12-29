@file:Suppress("DEPRECATION")
package com.erkamyazilim.androp

import com.erkamyazilim.androp.link.*
import android.app.*
import android.content.*
import android.content.pm.PackageInstaller
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.*

fun mime(name:String)=MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.').lowercase()) ?: "application/octet-stream"
val freeSpace get()=StatFs(Environment.getExternalStorageDirectory().path).availableBytes

internal fun partName(part:String):String {
    val name=shortName(File(part).name.replace(unsafeName,"_").trimStart('.').trimEnd('.',' '))
    require(name.isNotBlank())
    return name
}
@Synchronized internal fun movePart(file:File,dir:File,name:String):File {
    val stem=name.substringBeforeLast('.')
    val end=name.removePrefix(stem)
    var target=File(dir,name); var n=2
    while(target.exists()) target=File(dir,"$stem (${n++})$end")
    check(file.renameTo(target))
    return target
}
fun Context.createPart(part:String,folder:String=""):String {
    val name=partName(part)
    val resolver=contentResolver
    val target=if(sdk>=29) {
        val sub=folderPath(folder)
        resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,ContentValues().apply {
            put("_display_name",name)
            put("mime_type",mime(name))
            put("relative_path",if(sub.isEmpty()) "Download/Androp/" else "Download/Androp/$sub/")
            put("is_pending",1)
        })!!
    } else {
        val dir=File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),"Androp")
        dir.mkdirs()
        Uri.fromFile(File(dir,".androp-${uuid()}.part"))
    }
    return target.toString()
}
/** Gönderilen klasör yolunu güvenli hâle getirir; üst klasöre çıkılamaz. */
fun folderPath(folder:String)=folder.split('/','\\').map { shortName(it.replace(unsafeName,"_").trim().trimStart('.').trimEnd('.',' '),120) }
    .filter { it.isNotEmpty() }.take(10).joinToString("/")

/** Aynı klasörde aynı adı alacak satırlar; depolama büyük/küçük harf ayırmaz. */
internal fun twins(rows:List<Item>):Set<Int> =rows.indices.groupBy { "${folderPath(rows[it].folder)}/${partName(rows[it].name)}".lowercase(java.util.Locale.ROOT) }
    .values.filter { it.size>1 }.flatten().toSet()

/** Dosyaya özgün tarihini geri verir; galeride doğru günde görünsün. */
fun Context.stamp(path:String,time:Long,scan:(String)->Unit={ MediaScannerConnection.scanFile(this,arrayOf(it),null,null) }) {
    if(time !in 1..System.currentTimeMillis()+86_400_000) return
    runCatching {
        val uri=Uri.parse(path)
        val file=if(uri.scheme=="file") uri.path else contentResolver.query(uri,arrayOf("_data"),null,null,null)?.use { if(it.moveToFirst()) it.getString(0) else null }
        if(file!=null && File(file).setLastModified(time)) scan(file)
    }
}
/** Paket parçası baştan son adıyla açıldı. */
internal fun Context.publishPart(path:String,time:Long,scan:(String)->Unit):String {
    check(contentResolver.update(Uri.parse(path),ContentValues().apply { put("is_pending",0) },null,null)>0)
    stamp(path,time,scan)
    return path
}
fun Context.publish(path:String,part:String,folder:String="",time:Long=0) : String {
    val sub=folderPath(folder)
    val target=Uri.parse(path)
    val name=partName(part)
    if(sdk>=29) {
        check(contentResolver.update(target,ContentValues().apply {
            put("_display_name",name)
            put("mime_type",mime(name))
            if(sub.isNotEmpty()) put("relative_path","Download/Androp/$sub/")
            put("is_pending",0)
        },null,null)>0)
        stamp(path,time)
        return path
    }
    val file=File(target.path!!)
    val dir=if(sub.isEmpty()) file.parentFile!! else File(file.parentFile,sub).apply { mkdirs() }
    val final=movePart(file,dir,name)
    if(time>0) final.setLastModified(time)
    MediaScannerConnection.scanFile(this,arrayOf(final.path),null,null)
    return Uri.fromFile(final).toString()
}

suspend fun Context.openRecord(row:Record) {
    if(row.text.isNotEmpty()) { (applicationContext as Androp).repo.reading.value=row; return }
    if(row.item.kind=="app" || row.item.name.endsWith(".apk",true)) {
        if(sdk>=26 && !packageManager.canRequestPackageInstalls()) {
            startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:$packageName")))
            return
        }
        installApks(row.paths)
    } else {
        val uri=Uri.parse(row.paths.first())
        val view=if(uri.scheme=="file") FileProvider.getUriForFile(this,"$packageName.files",File(uri.path!!)) else uri
        startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(view,mime(row.item.name)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
}
suspend fun Context.installApks(paths:List<String>)=withContext(Dispatchers.IO) {
            val installer=packageManager.packageInstaller
            val id=installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
            installer.openSession(id).use { session ->
                try {
                    paths.forEachIndexed { i,path ->
                        contentResolver.openInputStream(Uri.parse(path))!!.use { input ->
                            session.openWrite("part$i.apk",0,-1).use { input.copyTo(it); session.fsync(it) }
                        }
                    }
                    val result=PendingIntent.getBroadcast(this@installApks,id,Intent(this@installApks,Actions::class.java).setAction("install"),
                        PendingIntent.FLAG_UPDATE_CURRENT or (if(sdk>=31) PendingIntent.FLAG_MUTABLE else 0))
                    session.commit(result.intentSender)
                } catch(e:Exception) { session.abandon(); throw e }
            }
}

fun installError(message:String?)=L("Kurulamadı: ","Installation failed: ")+message.orEmpty().let { m -> when {
    "UPDATE_INCOMPATIBLE" in m || "SHARED_USER" in m -> L("telefondaki sürümün imzası farklı","the installed version has a different signature")
    "VERSION_DOWNGRADE" in m -> L("telefonda daha yeni sürümü var","a newer version is already installed")
    "NO_MATCHING_ABIS" in m -> L("uygulama bu telefonun işlemcisine uygun değil","this app doesn’t support your phone’s processor")
    "OLDER_SDK" in m -> L("bu telefonun Android sürümü eski","this app needs a newer version of Android")
    "INSUFFICIENT_STORAGE" in m -> L("telefonda yeterli yer yok","not enough space on your phone")
    "MISSING_SPLIT" in m -> L("uygulamanın bir parçası eksik","part of the app is missing")
    "INVALID_APK" in m || "PARSE" in m || "NOT_APK" in m -> L("APK dosyası bozuk","the APK is damaged")
    m.isBlank() -> L("telefon sebep bildirmedi","your phone didn’t give a reason")
    else -> m.take(120)
} }
