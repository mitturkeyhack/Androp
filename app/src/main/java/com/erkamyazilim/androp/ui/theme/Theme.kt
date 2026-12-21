package com.erkamyazilim.androp

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*

val night=Color(0xFF060B16)
val surface=Color(0xFF0E1626)
val glass=Color(0x0DA0C8FF)
val edge=Color(0x1AA0C8FF)
val blue=Color(0xFF4DA3FF)
val soft=blue.copy(alpha=.14f)
val ink=Color(0xFFEAF3FF)
val muted=Color(0xFF93A4BD)
val label=Color(0xFF8395AF)
val navy=Color(0xFF04101F)
val palette=listOf(blue,Color(0xFFC6CEFF),Color(0xFFB9D6FF),Color(0xFFFFD3AB),Color(0xFFFFBFC7),Color(0xFFE0C5FF))
val inter=FontFamily(Font(R.font.inter_regular),Font(R.font.inter_semibold,FontWeight.SemiBold))
val manrope=FontFamily(Font(R.font.manrope_extrabold,FontWeight.ExtraBold))
val body=TextStyle(fontFamily=inter,fontFeatureSettings="tnum",fontSize=14.sp,color=ink)
val title=body.copy(fontFamily=manrope,fontWeight=FontWeight.ExtraBold,fontSize=28.sp,letterSpacing=(-.04).em)
@Composable fun Theme(content:@Composable ()->Unit) {
    MaterialTheme(colorScheme=darkColorScheme(primary=blue,onPrimary=navy,background=night,surface=surface,onSurface=ink),
        typography=Typography(bodyLarge=body,bodyMedium=body,labelLarge=body.copy(fontWeight=FontWeight.SemiBold))) {
        ProvideTextStyle(body,content)
    }
}
fun mb(bytes:Long)="%.1f MB".format(bytes/1048576.0)
