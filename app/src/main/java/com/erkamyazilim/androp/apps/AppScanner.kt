@file:Suppress("DEPRECATION")
package com.erkamyazilim.androp

import android.content.*
import android.content.pm.*
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.File

val sdk get()=Build.VERSION.SDK_INT
val PackageInfo.code get()=if(sdk>=28) longVersionCode else versionCode.toLong()
fun Context.version(pkg:String)=runCatching { packageManager.getPackageInfo(pkg,0).code }.getOrDefault(-1L)

fun Context.apps()=packageManager.getInstalledPackages(0).mapNotNull { p ->
    val a=p.applicationInfo ?: return@mapNotNull null
    if(a.flags and ApplicationInfo.FLAG_SYSTEM != 0) return@mapNotNull null
    val files=(listOf(a.sourceDir)+a.splitSourceDirs.orEmpty().toList()).map { File(it) }
    Item(a.loadLabel(packageManager).toString(),files.sumOf { it.length() },"app",p.packageName,
        p.packageName,p.code,p.versionName.orEmpty(),files.map { it.name },files.map { Uri.fromFile(it).toString() })
}.sortedBy { it.name.lowercase() }

fun Context.media(kind:String):List<Item> = buildList {
    val uri=if(kind=="image") MediaStore.Images.Media.EXTERNAL_CONTENT_URI else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    contentResolver.query(uri,arrayOf("_id","_display_name","_size","date_modified"),null,null,"date_added DESC")?.use {
        while(it.moveToNext()) {
            val path=ContentUris.withAppendedId(uri,it.getLong(0)).toString()
            add(Item(it.getString(1) ?: kind,it.getLong(2),kind,path,sources=listOf(path),time=it.getLong(3)*1000))
        }
    }
}
fun Context.document(uri:Uri):Item? {
    val path=uri.toString()
    return contentResolver.query(uri,null,null,null,null)?.use {
        fun long(name:String)=it.getColumnIndex(name).let { i -> if(i<0) 0L else runCatching { it.getLong(i) }.getOrDefault(0L) }
        if(!it.moveToFirst()) return@use null
        val name=it.getColumnIndex(OpenableColumns.DISPLAY_NAME).let { i -> if(i<0) null else it.getString(i) }
        // Tarih sütununun adı kaynağa göre değişir: belgelerde ms, galeride saniye.
        val time=long("last_modified").takeIf { t -> t>0 } ?: (long("date_modified")*1000)
        Item(name ?: "file",long(OpenableColumns.SIZE).coerceAtLeast(0),"file",path,sources=listOf(path),time=time)
    }
}
