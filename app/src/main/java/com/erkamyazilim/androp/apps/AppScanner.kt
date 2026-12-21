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
    contentResolver.query(uri,arrayOf("_id","_display_name","_size"),null,null,"date_added DESC")?.use {
        while(it.moveToNext()) {
            val path=ContentUris.withAppendedId(uri,it.getLong(0)).toString()
            add(Item(it.getString(1) ?: kind,it.getLong(2),kind,path,sources=listOf(path)))
        }
    }
}
fun Context.document(uri:Uri):Item? {
    val path=uri.toString()
    return contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE),null,null,null)?.use {
        if(it.moveToFirst()) Item(it.getString(0) ?: "file",it.getLong(1).coerceAtLeast(0),"file",path,sources=listOf(path)) else null
    }
}
