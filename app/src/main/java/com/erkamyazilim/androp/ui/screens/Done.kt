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
import kotlin.math.*


@Composable fun Done(s:State,p:Peer,repo:TransferRepository,tab:(Int)->Unit) {
    Page {
        EkranBasligi("Androp",true)
        Completion()
        Heading("Tamamlandı",38)
        if(s.skipped.isNotEmpty()) Pill("${s.skipped.size} kopya atlandı")
        Line(p.name+" · "+s.items.size+" öğe · "+mb(s.total),color=muted)
        Stats(s)
        AnaButon("Yeni aktarım",Modifier.fillMaxWidth()) { tab(0); repo.reset() }
        AnaButon("Bitti",Modifier.fillMaxWidth(),false) { tab(if(s.incoming) 1 else 0); repo.reset() }
    }
}
