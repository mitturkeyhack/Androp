package com.erkamyazilim.androp

import androidx.compose.ui.semantics.*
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
import kotlin.math.*


val tabs=listOf(R.string.share,R.string.inbox,R.string.devices,R.string.settings)
val categories=listOf(R.string.apps,R.string.photos,R.string.videos,R.string.files)
@Composable fun MenuCubugu(tab:Int,unread:Boolean,onTab:(Int)->Unit) {
    val icons=listOf(R.drawable.drop,R.drawable.inbox,R.drawable.phones,R.drawable.sliders)
    CalmFont { BoxWithConstraints(Modifier.fillMaxWidth().padding(16.dp).shadow(16.dp,CircleShape).background(surface.copy(alpha=.92f),CircleShape)
        .border(1.dp,edge.copy(alpha=.12f),CircleShape).padding(6.dp)) {
        val w=maxWidth/4
        val x by animateDpAsState(w*tab,spring(stiffness=250f),label="tab")
        Box(Modifier.offset(x).width(w).height(56.dp).background(blue.copy(alpha=.16f),CircleShape))
        Row {
            tabs.forEachIndexed { i,id ->
                val c=if(tab==i) blue else muted
                Column(Modifier.width(w).height(56.dp).clip(CircleShape).semantics { role=Role.Tab; selected=tab==i; if(i==1 && unread) stateDescription=L("Yeni dosya var","New files") }.premiumClick { onTab(i) },
                    Arrangement.Center,Alignment.CenterHorizontally) {
                    Box {
                        Icon(painterResource(icons[i]),null,Modifier.size(24.dp),tint=c)
                        if(i==1 && unread) Box(Modifier.align(Alignment.TopEnd).size(7.dp).background(blue,CircleShape))
                    }
                    Text(t(id),color=c,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
            }
        }
    } }
}
/** Yan yana dar sekmelerde yazı en çok 1,3 kat büyür; daha fazlası adları okunmaz biçimde keser. */
@Composable fun CalmFont(content:@Composable ()->Unit) {
    val d=androidx.compose.ui.platform.LocalDensity.current
    CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides Density(d.density,d.fontScale.coerceAtMost(1.3f)),content=content)
}
/** Dönüp duran 0→1 evresi. Değeri çizimde (Canvas, graphicsLayer) oku: birleştirmede okunursa ekran her karede baştan kurulur. */
@Composable fun cycle(duration:Int):androidx.compose.runtime.State<Float> {
    val ctx=LocalContext.current
    if(android.provider.Settings.Global.getFloat(ctx.contentResolver,"animator_duration_scale",1f)==0f) return remember { mutableFloatStateOf(1f) }
    return rememberInfiniteTransition(label="cycle").animateFloat(0f,1f,
        infiniteRepeatable(tween(duration,easing=LinearEasing)),label="phase")
}
