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
    Box(Modifier.size(258.dp).clip(RoundedCornerShape(24.dp)),contentAlignment=Alignment.Center) {
        Image(bitmap,"QR",Modifier.fillMaxSize())
        Box(Modifier.background(Color.White,CircleShape).padding(5.dp)) { DamlaLogo(28) }
        Box(Modifier.offset(y=(phase*258-129).dp).fillMaxWidth().height(2.dp).background(blue.copy(alpha=.65f)))
    }
}
@Composable fun PairPage(repo:TransferRepository,cfg:Settings,s:State,exit:()->Unit) {
    var scan by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(target,s.peers) {
        s.peers.firstOrNull { it.id==target }?.let { repo.choose(it); exit() }
    }
    Page {
        EkranBasligi("QR ile bağlan")
        Segments(listOf("Kodumu göster","Kod tara"),if(scan) 1 else 0) { scan=it==1; target=null }
        if(!scan) {
            var left by remember { mutableIntStateOf(120) }
            LaunchedEffect(Unit) {
                if(!cfg.enabled) repo.data.change { it.copy(visible=System.currentTimeMillis()+120000) }
                while(left>0) { delay(1000); left-- }
            }
            if(left>0) {
                Code("androp://pair?d=${cfg.id}&n=${Uri.encode(cfg.name)}&c=${cfg.color}")
                Line(cfg.name+" (bu cihaz)")
                Caption("Diğer telefon bu kodu Androp ile okutsun")
                Pill("%d:%02d".format(left/60,left%60))
            } else Caption("Kod süresi doldu")
        } else if(target!=null) Caption("Cihaz aranıyor…") else {
            val permission=android.Manifest.permission.CAMERA
            var granted by remember { mutableStateOf(repo.app.checkSelfPermission(permission)==0) }
            val launcher=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted=it }
            if(!granted) AnaButon("Kameraya izin ver") { launcher.launch(permission) }
            else Scanner(repo) { value ->
                val uri=Uri.parse(value)
                val id=if(uri.scheme=="androp" && uri.host=="pair") uri.getQueryParameter("d") else null
                if(id!=null && id.matches(Regex("[A-Za-z0-9]{8}")) && id!=cfg.id && target==null) {
                    val device=TrustedDevice(uri.getQueryParameter("n").orEmpty(),auto=false)
                    repo.data.change { it.copy(trusted=it.trusted+(id to (it.trusted[id] ?: device))) }
                    target=id
                }
            }
        }
    }
}
@Composable private fun Scanner(repo:TransferRepository,read:(String)->Unit) {
    val ctx=LocalContext.current
    val lifecycle=LocalLifecycleOwner.current
    val view=remember { PreviewView(ctx) }
    AndroidView({ view },Modifier.size(300.dp))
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
                camera.bindToLifecycle(lifecycle,CameraSelector.DEFAULT_BACK_CAMERA,preview,analysis)
            }.onFailure { repo.warn(R.string.error) }
        },main)
        onDispose { closed=true; provider?.unbindAll(); worker.shutdown() }
    }
}
