package com.erkamyazilim.androp

import android.Manifest.permission.*
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings as SystemSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect

private const val SELECTED="android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
fun mediaPermissions()=when {
    sdk>=34 -> arrayOf(READ_MEDIA_IMAGES,READ_MEDIA_VIDEO,SELECTED)
    sdk>=33 -> arrayOf(READ_MEDIA_IMAGES,READ_MEDIA_VIDEO)
    else -> arrayOf(READ_EXTERNAL_STORAGE)
}
// 0: izin yok, 1: yalnızca seçilen öğeler, 2: tam erişim
fun Context.mediaAccess()=when {
    mediaPermissions().filter { it!=SELECTED }.all { checkSelfPermission(it)==0 } -> 2
    sdk>=34 && checkSelfPermission(SELECTED)==0 -> 1
    else -> 0
}

/** Fotoğraf erişimi eksikse kart gösterir; erişim veya seçim değişince [changed] çağrılır. */
@Composable fun MediaAccess(limited:String,changed:()->Unit) {
    val ctx=LocalContext.current
    var level by remember { mutableIntStateOf(ctx.mediaAccess()) }
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        level=ctx.mediaAccess()
        changed()
        val activity=ctx as? Activity
        if(level==0 && activity!=null && mediaPermissions().none { p -> activity.shouldShowRequestPermissionRationale(p) })
            ctx.startActivity(Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+ctx.packageName)))
    }
    LifecycleResumeEffect(Unit) {
        val now=ctx.mediaAccess()
        if(now!=level) { level=now; changed() }
        onPauseOrDispose { }
    }
    if(level==2) return
    CamKart {
        Symbol(R.drawable.photo)
        Column(Modifier.weight(1f)) {
            Line(if(level==0) L("Fotoğraf erişimi kapalı","Photo access is off") else L("Sınırlı fotoğraf erişimi","Limited photo access"))
            Caption(if(level==0) L("Fotoğraf ve videoları göstermek için izin ver","Allow access to show photos and videos") else limited)
        }
        AnaButon(if(level==0) L("İzin ver","Allow") else L("Seç","Select")) { launcher.launch(mediaPermissions()) }
    }
}
