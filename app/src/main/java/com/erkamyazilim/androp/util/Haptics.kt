@file:Suppress("DEPRECATION")
package com.erkamyazilim.androp

import android.os.VibrationEffect
import android.os.VibrationEffect.Composition.*
import android.os.Vibrator
import android.provider.Settings.System
import android.view.HapticFeedbackConstants
import android.view.View

class Haptics(val app:Androp) {
    var view:View?=null
    fun play(event:String) {
        if(!app.data.settings.value.feedback || System.getInt(app.contentResolver,System.HAPTIC_FEEDBACK_ENABLED,1)==0) return
        val vibrator=app.getSystemService(Vibrator::class.java) ?: return
        if(sdk>=30) {
            if(event=="select" || event=="error") {
                if(view?.performHapticFeedback(if(event=="select") HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.REJECT)==true) return
            }
            val ids=when(event) {
                "done" -> intArrayOf(PRIMITIVE_QUICK_RISE,PRIMITIVE_CLICK)
                "offer" -> intArrayOf(PRIMITIVE_TICK)
                else -> intArrayOf(PRIMITIVE_CLICK)
            }
            if(sdk>=31 && vibrator.areAllPrimitivesSupported(*ids)) {
                val composition=VibrationEffect.startComposition()
                ids.forEach { composition.addPrimitive(it,0.5f) }
                vibrator.vibrate(composition.compose())
                return
            }
        }
        if(sdk>=26) vibrator.vibrate(VibrationEffect.createOneShot(15,55)) else vibrator.vibrate(15)
    }
}
