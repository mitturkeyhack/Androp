package com.erkamyazilim.androp

import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.foundation.interaction.collectIsPressedAsState


@Composable fun AnaButon(text:String,modifier:Modifier=Modifier,primary:Boolean=true,enabled:Boolean=true,icon:Int?=null,click:()->Unit) {
    val feedback=feedback()
    val shape=RoundedCornerShape(18.dp)
    val source=remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if(pressed) .97f else 1f,label="press")
    val glow=blue.copy(alpha=.25f)
    Button({ feedback.play("select"); click() },modifier.scale(scale).heightIn(min=56.dp).then(if(primary && enabled) Modifier.shadow(12.dp,shape,spotColor=glow,ambientColor=glow) else Modifier.border(1.dp,edge,shape)),
        interactionSource=source,enabled=enabled,shape=shape,colors=ButtonDefaults.buttonColors(if(primary) blue else glass,if(primary) navy else ink),
        contentPadding=PaddingValues(horizontal=if(LocalDensity.current.fontScale>1.3f) 6.dp else 12.dp)) {
        // Çok büyük yazıda yer yazıya kalır; simge süstür.
        if(icon!=null && LocalDensity.current.fontScale<=1.3f) {
            Icon(painterResource(icon),null,Modifier.size(21.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text,fontSize=16.sp,maxLines=if(LocalDensity.current.fontScale>1.2f) 3 else 1,overflow=TextOverflow.Ellipsis,textAlign=TextAlign.Center,color=if(!enabled) label else if(primary) navy else ink,fontWeight=FontWeight.SemiBold)
    }
}

@Composable fun feedback()=(LocalContext.current.applicationContext as Androp).repo.haptic
fun Modifier.premiumClick(onClick:()->Unit)=composed {
    val h=feedback()
    clickable { h.play("select"); onClick() }
}
