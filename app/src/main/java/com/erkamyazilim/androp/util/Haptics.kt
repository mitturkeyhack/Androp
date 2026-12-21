@file:Suppress("DEPRECATION")
package com.erkamyazilim.androp

import android.os.VibrationEffect
import android.os.VibrationEffect.Composition.*
import android.os.Vibrator
import android.provider.Settings.System
import android.view.HapticFeedbackConstants
import android.view.View
import kotlinx.coroutines.*

class Haptics(val app:Androp) {
    var view:View?=null
    fun play(event:String) {
        if(!app.data.settings.value.feedback || System.getInt(app.contentResolver,System.HAPTIC_FEEDBACK_ENABLED,1)==0) return
        val vibrator=app.getSystemService(Vibrator::class.java) ?: return
        if(event=="done") sound()
        if(event=="found") app.scope.launch { delay(60); play("select") }
        if(event=="error") {
            if(sdk>=30 && view?.performHapticFeedback(HapticFeedbackConstants.REJECT)==true) return
            app.scope.launch { delay(70); play("select") }
        }
        if(sdk>=30) {
            val tick=PRIMITIVE_TICK
            val id=when(event) {
                "delete" -> if(sdk>=31 && vibrator.areAllPrimitivesSupported(PRIMITIVE_THUD)) PRIMITIVE_THUD else PRIMITIVE_CLICK
                "start" -> PRIMITIVE_CLICK
                "done","paired" -> PRIMITIVE_QUICK_RISE
                "offer" -> if(vibrator.areAllPrimitivesSupported(PRIMITIVE_SLOW_RISE)) PRIMITIVE_SLOW_RISE else tick
                else -> tick
            }
            val strength=when(event) {
                "delete" -> if(id==PRIMITIVE_CLICK) .7f else .6f
                "start","done","paired" -> .6f
                "progress" -> .2f
                "file" -> .45f
                "offer" -> .5f
                else -> .35f
            }
            if(vibrator.areAllPrimitivesSupported(id) && (event!="done" && event!="paired" || vibrator.areAllPrimitivesSupported(PRIMITIVE_CLICK))) {
                val effect=VibrationEffect.startComposition().addPrimitive(id,strength)
                if(event=="done" || event=="paired") effect.addPrimitive(PRIMITIVE_CLICK,.8f,80)
                vibrator.vibrate(effect.compose())
                return
            }
        }
        if(event=="delete") { vibrator.vibrate(15); return }
        if(view?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)==true) return
        if(sdk>=26) vibrator.vibrate(VibrationEffect.createOneShot(8,45)) else vibrator.vibrate(8)
    }
    private val pool by lazy { android.media.SoundPool.Builder().setMaxStreams(1).setAudioAttributes(
        android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).build()).build() }
    private var sample=0
    private fun sound() {
        val id=app.resources.getIdentifier("damla","raw",app.packageName)
        if(id==0) return
        if(sample!=0) pool.play(sample,.45f,.45f,1,0,1f)
        else {
            pool.setOnLoadCompleteListener { p,i,status -> if(status==0) p.play(i,.45f,.45f,1,0,1f) }
            sample=pool.load(app,id,1)
        }
    }
}
