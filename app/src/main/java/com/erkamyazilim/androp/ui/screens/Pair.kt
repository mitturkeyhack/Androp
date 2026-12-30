package com.erkamyazilim.androp

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import android.net.Uri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

@Composable fun Code(text:String) {
    val bitmap=remember(text) {
        val bits=QRCodeWriter().encode(text,BarcodeFormat.QR_CODE,720,720,mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.H))
        android.graphics.Bitmap.createBitmap(IntArray(720*720) { if(bits[it%720,it/720]) 0xff060b16.toInt() else -1 },
            720,720,android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    val phase=cycle(2400)
    BoxWithConstraints(Modifier.padding(horizontal=24.dp).widthIn(max=280.dp).fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(24.dp)),contentAlignment=Alignment.Center) {
        Image(bitmap,"QR",Modifier.fillMaxSize())
        Box(Modifier.background(Color.White,CircleShape).padding(5.dp)) { DamlaLogo(28) }
        Box(Modifier.graphicsLayer { translationY=maxWidth.toPx()*(phase.value-.5f) }.fillMaxWidth().height(2.dp).background(blue.copy(alpha=.65f)))
    }
}
@Composable fun PairPage(repo:TransferRepository,cfg:Settings,exit:(String)->Unit) {
    var scan by rememberSaveable { mutableStateOf(false) }
    var target by rememberSaveable { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(target) {
        target?.let { delay(1350); exit(it) }
    }
    Box(Modifier.fillMaxSize()) {
        Page {
            EkranBasligi(L("QR ile bağlan","Connect with QR code"))
            Segments(listOf(L("Kodumu göster","Show my code"),L("Kod tara","Scan code")),if(scan) 1 else 0) { if(target==null) scan=it==1 }
            RadioCard(repo)
            LaunchedEffect(scan) {
                if(!cfg.enabled) repo.data.change { it.copy(visible=System.currentTimeMillis()+120000) }
            }
            if(!scan) {
                var left by remember { mutableIntStateOf(120) }
                LaunchedEffect(Unit) {
                    while(left>0) { delay(1000); left-- }
                }
                if(left>0) {
                    Code("androp://pair?d=${cfg.id}&n=${Uri.encode(cfg.name)}&c=${cfg.color}")
                    Line(cfg.name+L(" (bu cihaz)"," (this device)"))
                    Caption(L("Diğer telefon bu kodu Androp ile okutsun","Scan this code with Androp on the other phone"))
                    Pill("%d:%02d".format(left/60,left%60))
                } else Caption(L("Kod süresi doldu","Code expired"))
            } else {
                val permission=android.Manifest.permission.CAMERA
                var granted by remember { mutableStateOf(repo.app.checkSelfPermission(permission)==0) }
                val ctx=LocalContext.current
                val activity=ctx as android.app.Activity
                val prefs=repo.app.getSharedPreferences("camera",0)
                var blocked by remember { mutableStateOf(false) }
                fun refresh() {
                    granted=ctx.checkSelfPermission(permission)==0
                    blocked=prefs.getBoolean("asked",false) && !activity.shouldShowRequestPermissionRationale(permission)
                }
                LifecycleResumeEffect(Unit) { refresh(); onPauseOrDispose {} }
                val launcher=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                    prefs.edit().putBoolean("asked",true).apply()
                    refresh()
                }
                var camera by remember { mutableStateOf<androidx.camera.core.Camera?>(null) }
                var torch by remember { mutableStateOf(false) }
                Box(Modifier.widthIn(max=360.dp).fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(28.dp)).background(glass),contentAlignment=Alignment.Center) {
                    if(!granted) Column(Modifier.padding(16.dp),Arrangement.spacedBy(12.dp),Alignment.CenterHorizontally) {
                        Symbol(R.drawable.camera,36)
                        Line(L("Kamera izni gerekli","Camera access required"))
                        AnaButon(if(blocked) L("Ayarları aç","Open settings") else L("İzin ver","Allow")) {
                            if(blocked) ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+ctx.packageName)))
                            else launcher.launch(permission)
                        }
                    } else {
                        Scanner(repo,{ camera=it }) { value ->
                            val uri=Uri.parse(value)
                            val id=if(uri.scheme=="androp" && uri.host=="pair") uri.getQueryParameter("d") else null
                            if(id!=null && id.matches(Regex("[A-Za-z0-9]{8}")) && id!=cfg.id && target==null) {
                                val device=TrustedDevice(uri.getQueryParameter("n").orEmpty(),auto=false)
                                repo.data.change { it.copy(trusted=it.trusted+(id to (it.trusted[id] ?: device))) }
                                name=device.name.ifBlank { L("Cihaz","Device") }
                                repo.haptic.play("paired")
                                target=id
                            }
                        }
                        Viewfinder(target!=null)
                    }
                }
                Text(L("Diğer telefondaki kodu çerçeveye getir","Center the code from the other phone in the frame"),fontSize=16.sp,fontWeight=FontWeight.SemiBold,color=ink,textAlign=TextAlign.Center)
                Caption(L("Androp > Cihazlar > QR ile bağlan > Kodumu göster","Androp > Devices > Connect with QR code > Show my code"))
                Row(horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                    IconButton({
                        val unit=camera ?: return@IconButton
                        torch=!torch
                        unit.cameraControl.enableTorch(torch)
                    },Modifier.background(if(torch) blue else glass,CircleShape),enabled=granted && camera?.cameraInfo?.hasFlashUnit()==true) {
                        Symbol(R.drawable.flash,24,if(torch) Color.White else blue,description=L("Fener","Flashlight"))
                    }
                    IconButton({ scan=false },Modifier.background(glass,CircleShape),enabled=target==null) {
                        Symbol(R.drawable.qr,24,description=L("Kodumu göster","Show my code"))
                    }
                }
            }
        }
        AnimatedVisibility(target!=null,Modifier.align(Alignment.BottomCenter).padding(bottom=20.dp),
            enter=slideInVertically { it }+fadeIn()) {
            Box(Modifier.background(surface,RoundedCornerShape(24.dp))) {
                CamKart { Text(L("$name güvenilenlere eklendi · bağlanılıyor…","Added $name to trusted devices · Connecting…"),color=ink) }
            }
        }
    }
}

@Composable private fun Viewfinder(success:Boolean) {
    val tint=blue
    val corner by animateColorAsState(if(success) Color.White else tint,tween(200))
    val phase by rememberInfiniteTransition().animateFloat(0f,1f,infiniteRepeatable(tween(1100),RepeatMode.Reverse))
    Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy=CompositingStrategy.Offscreen }) {
        val low=size.width*.15f
        val high=size.width-low
        drawRect(Color.Black.copy(alpha=.45f))
        drawRect(Color.Transparent,Offset(low,low),Size(high-low,high-low),blendMode=BlendMode.Clear)
        val length=28.dp.toPx()
        for(x in listOf(low,high)) for(y in listOf(low,high)) {
            val start=Offset(x,y)
            drawLine(corner,start,Offset(x+if(x==low) length else -length,y),4.dp.toPx(),StrokeCap.Round)
            drawLine(corner,start,Offset(x,y+if(y==low) length else -length),4.dp.toPx(),StrokeCap.Round)
        }
        clipRect(low,low,high,high) {
            val y=low+(high-low)*phase
            val glow=24.dp.toPx()
            drawRect(Brush.verticalGradient(listOf(tint.copy(alpha=.45f),Color.Transparent),y,y+glow),Offset(low,y),Size(high-low,glow))
            drawLine(tint,Offset(low,y),Offset(high,y),2.dp.toPx())
        }
    }
}
@Composable private fun Scanner(repo:TransferRepository,bound:(androidx.camera.core.Camera)->Unit,read:(String)->Unit) {
    val ctx=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current
    val view=remember { PreviewView(ctx).apply {
        implementationMode=PreviewView.ImplementationMode.COMPATIBLE
        scaleType=PreviewView.ScaleType.FILL_CENTER
    } }
    AndroidView({ view },Modifier.fillMaxSize())
    DisposableEffect(lifecycle) {
        val main=ContextCompat.getMainExecutor(ctx)
        val worker=java.util.concurrent.Executors.newSingleThreadExecutor()
        val future=ProcessCameraProvider.getInstance(ctx)
        var closed=false
        var provider:ProcessCameraProvider?=null
        future.addListener({
            if(!closed) runCatching {
                val camera=future.get()
                provider=camera
                val preview=Preview.Builder().build().apply { setSurfaceProvider(view.surfaceProvider) }
                val analysis=ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(worker) { frame ->
                    try {
                        val y=frame.planes[0]
                        val data=ByteArray(y.buffer.remaining())
                        y.buffer.get(data)
                        val src=PlanarYUVLuminanceSource(data,y.rowStride,frame.height,0,0,frame.width,frame.height,false)
                        val result=MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(src)))
                        main.execute { if(!closed) read(result.text) }
                    } catch(_:ReaderException) { } finally { frame.close() }
                }
                bound(camera.bindToLifecycle(lifecycle,CameraSelector.DEFAULT_BACK_CAMERA,preview,analysis))
            }.onFailure { repo.warn(R.string.error) }
        },main)
        onDispose { closed=true; provider?.unbindAll(); worker.shutdown() }
    }
}
