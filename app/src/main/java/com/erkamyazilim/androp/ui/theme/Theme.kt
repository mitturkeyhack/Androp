package com.erkamyazilim.androp

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*

val LocalLight=compositionLocalOf { false }
val night @Composable get()=if(LocalLight.current) Color(0xFFF4F8FF) else Color(0xFF060B16)
val surface @Composable get()=if(LocalLight.current) Color(0xFFFFFFFF) else Color(0xFF0E1626)
val glass @Composable get()=if(LocalLight.current) Color(0x0A143C78) else Color(0x0DA0C8FF)
val edge @Composable get()=if(LocalLight.current) Color(0x1A143C78) else Color(0x1AA0C8FF)
val blue @Composable get()=if(LocalLight.current) Color(0xFF2F7FE0) else Color(0xFF4DA3FF)
val soft @Composable get()=blue.copy(alpha=.14f)
val ink @Composable get()=if(LocalLight.current) Color(0xFF0A1426) else Color(0xFFEAF3FF)
val muted @Composable get()=if(LocalLight.current) Color(0xFF55657E) else Color(0xFF93A4BD)
val label @Composable get()=if(LocalLight.current) Color(0xFF6A7A93) else Color(0xFF8395AF)
val navy=Color(0xFF04101F)
val palette @Composable get()=listOf(blue,Color(0xFFC6CEFF),Color(0xFFB9D6FF),Color(0xFFFFD3AB),Color(0xFFFFBFC7),Color(0xFFE0C5FF))
val inter=FontFamily(Font(R.font.inter_regular),Font(R.font.inter_semibold,FontWeight.SemiBold))
val manrope=FontFamily(Font(R.font.manrope_extrabold,FontWeight.ExtraBold))
val body @Composable get()=TextStyle(fontFamily=inter,fontFeatureSettings="tnum",fontSize=14.sp,color=ink)
val title @Composable get()=body.copy(fontFamily=manrope,fontWeight=FontWeight.ExtraBold,fontSize=28.sp,letterSpacing=(-.04).em)
/** Koyu tam ekran sahne açıkken durum çubuğu yazıları açık renk kalır. */
val darkBars=mutableStateOf(false)
@Composable fun Theme(content:@Composable ()->Unit) {
    val cfg by (androidx.compose.ui.platform.LocalContext.current.applicationContext as Androp).data.settings.collectAsState()
    val light=cfg.theme==2 || cfg.theme==0 && !androidx.compose.foundation.isSystemInDarkTheme()
    val view=androidx.compose.ui.platform.LocalView.current
    val dark by darkBars
    SideEffect {
        (view.context as? android.app.Activity)?.window?.let { window ->
            androidx.core.view.WindowCompat.getInsetsController(window,view).apply {
                isAppearanceLightStatusBars=light && !dark
                isAppearanceLightNavigationBars=light && !dark
            }
        }
    }
    CompositionLocalProvider(LocalLight provides light,LocalAndropColors provides destructive(light)) {
    MaterialTheme(colorScheme=(if(light) lightColorScheme() else darkColorScheme()).copy(primary=blue,onPrimary=navy,background=night,surface=surface,onSurface=ink),
        typography=Typography(bodyLarge=body,bodyMedium=body,labelLarge=body.copy(fontWeight=FontWeight.SemiBold))) {
        ProvideTextStyle(body,content)
    }
    }
}
fun mb(bytes:Long):String {
    val tr=java.util.Locale.getDefault()
    val b=bytes.coerceAtLeast(0)
    return when {
        b<1024 -> "$b B"
        b<1048576 -> "${(b+512)/1024} KB"
        b<1073741824 -> String.format(tr,"%.1f MB",b/1048576.0)
        else -> String.format(tr,"%.2f GB",b/1073741824.0)
    }
}

data class AndropColors(val danger:Color,val dangerSoft:Color,val dangerEdge:Color)
private fun destructive(light:Boolean):AndropColors {
    val red=if(light) Color(0xFFD93F3F) else Color(0xFFFF6B6B)
    return AndropColors(red,red.copy(alpha=if(light) .08f else .12f),red.copy(alpha=.22f))
}
val LocalAndropColors=staticCompositionLocalOf { destructive(false) }
