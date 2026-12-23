package com.erkamyazilim.androp

import android.database.ContentObserver
import android.graphics.*
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import kotlin.math.*

enum class Faz { Bekle, Takildi, Baglaniyor, Hazir, Tasiyor, Koptu, Bitti }

@Composable
fun Makara(
    faz: Faz, ilerleme: Float, gonderen: Boolean, tur: Int,
    modifier: Modifier = Modifier, titret: (ms: Int, guc: Float) -> Unit = { _, _ -> }
) {
    val scene = remember { Reel() }
    val frame = remember { mutableStateOf(0L) }
    val resolver = LocalContext.current.contentResolver
    DisposableEffect(resolver) {
        val key = Settings.Global.ANIMATOR_DURATION_SCALE
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                scene.still = Settings.Global.getFloat(resolver, key, 1f) == 0f
            }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(key), false, observer)
        observer.onChange(false)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    SideEffect {
        scene.kind = tur
        scene.input(faz, ilerleme, gonderen, titret)
        if (scene.still && scene.step(0f)) frame.value = scene.staticFrame--
    }
    LaunchedEffect(scene) {
        var last = 0L
        while (true) withFrameNanos { now ->
            val dt = if (last == 0L) 0f else ((now - last) / 1e9f).coerceIn(0f, .05f)
            last = now
            if (scene.step(dt)) frame.value = now
        }
    }
    ComposeCanvas(modifier.fillMaxSize()) {
        @Suppress("UNUSED_VARIABLE") val tick = frame.value
        scene.draw(drawContext.canvas.nativeCanvas, size.width, size.height)
    }
}

private const val R = 60f
private const val TAU = 6.2831853f
private const val BLUE = 0xff4da3ff.toInt()
private const val ICE = 0xffd9f0ff.toInt()
private const val INK = 0xff08182e.toInt()
private fun unit(x: Float) = x.coerceIn(0f, 1f)
private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
private fun ease(x: Float, a: Float = 0f, b: Float = 1f): Float {
    val u = unit((x - a) / (b - a))
    return u * u * (3 - 2 * u)
}
private fun svg(d: String) = PathParser().parsePathString(d).toPath().asAndroidPath()

private class Reel {
    var staticFrame = -1L
    var kind = 0
    var still = false
    private var dirty = true
    private var wasStill = false
    private var phase: Faz? = null
    private var sending = false
    private var target = 0f
    private var progress = 0f
    private var retained = false
    private var plugged = false
    private var locked = false
    private var plug = 0f
    private var ring = 0f
    private var thread = 0f
    private var lock = 0f
    private var broken = 0f
    private var flow = 0f
    private var label = 0f
    private var finish = 0f
    private var wave = 1f
    private var time = 0f
    private var spin = 0f
    private var turn = 0f
    private var travel = 0f
    private var buzz: (Int, Float) -> Unit = { _, _ -> }
    private var lockAge = 1f
    private var endAge = 2f
    private val beats = floatArrayOf(.35f, .5f, .65f, .95f, 1.15f)
    private val pulses = intArrayOf(8, 10, 12, 38, 12)

    fun input(next: Faz, value: Float, sender: Boolean, callback: (Int, Float) -> Unit) {
        buzz = callback
        if (sending != sender) dirty = true
        sending = sender
        val p = if (value.isFinite()) unit(value) else 0f
        val old = phase
        if (old != next) {
            if (old == null && next == Faz.Koptu) {
                progress = p
                target = p
            }
            if (next == Faz.Bekle || (old == Faz.Bitti && next != Faz.Koptu)) {
                target = 0f
                retained = false
            }
            val connected = next != Faz.Bekle && next != Faz.Koptu
            val ready = next == Faz.Hazir || next == Faz.Tasiyor || next == Faz.Bitti
            if (connected && !plugged && !ready) buzz(14, .5f)
            if (ready && !locked && next != Faz.Bitti) {
                lockAge = 0f
                wave = 0f
                buzz(26, .85f)
            }
            if (!ready) lockAge = 1f
            if (next == Faz.Koptu) buzz(18, .65f)
            endAge = if (next == Faz.Bitti) 0f else 2f
            plugged = connected
            locked = ready
            if (old != Faz.Tasiyor && next == Faz.Tasiyor) target = p
            phase = next
            dirty = true
        }
        if (next == Faz.Tasiyor || next == Faz.Bitti || next == Faz.Koptu) retained = true
        // Sıradaki aktarıma geçiliyor: su yumuşakça başa döner.
        if (next == Faz.Hazir && p == 0f && target > 0f) {
            target = 0f
            dirty = true
        }
        if (next != Faz.Bekle && next != Faz.Koptu) {
            val goal = if (next == Faz.Bitti) 1f else max(target, p)
            if (goal != target) dirty = true
            target = goal
        }
    }

    fun step(dt: Float): Boolean {
        if (lockAge < .2f) {
            lockAge += dt
            if (lockAge >= .2f) buzz(10, .4f)
        }
        if (endAge < 1.15f) {
            val before = endAge
            endAge += dt
            for (i in beats.indices) if (before < beats[i] && endAge >= beats[i])
                buzz(pulses[i], if (i == 3) 1f else .3f + pulses[i] * .012f)
        }
        if (still && wasStill && !dirty) return false
        dirty = false
        wasStill = still
        fun ramp(x: Float, on: Boolean, duration: Float): Float =
            if (still) { if (on) 1f else 0f }
            else unit(x + (if (on) dt else -dt) / duration)
        val lost = phase == Faz.Koptu
        val done = phase == Faz.Bitti
        // Bitince ip damlanın içine çekilir, giriş ışığı söner; ekranda yalnızca simge kalır.
        plug = ramp(plug, plugged && !done, .45f)
        ring = ramp(ring, phase != Faz.Bekle, .85f)
        broken = ramp(broken, lost, .35f)
        thread = ramp(thread, plugged && !done && phase != Faz.Takildi, if (plugged && !done) .8f else .45f)
        lock = ramp(lock, locked || retained, .5f)
        label = ramp(label, locked || retained, .3f)
        flow = ramp(flow, phase == Faz.Tasiyor, .25f)
        finish = ramp(finish / 2.3f, done, if (done) 2.3f else .65f) * 2.3f
        wave = ramp(wave, true, 1.1f)
        if (!lost) {
            progress = if (still || abs(target - progress) < .0001f) target
                else mix(progress, target, 1f - exp(-dt * 14f))
        }
        if (!still) {
            time += dt
            spin = (spin + dt * 2.4f * (1 - ease(lock))) % TAU
            if (phase == Faz.Baglaniyor) turn = (turn + dt * 2) % TAU
            travel = (travel + dt * .42f * if (sending) 1f else -1f) % 1f
        }
        return true
    }

    private val drop = svg("M20 2C17 7 6 15 6 24a14 14 0 0 0 28 0C34 15 23 7 20 2Z")
    private val arrows = svg("M13 23a7.2 7.2 0 0 1 12-5l2 2m0-5v5h-5 M27 25a7.2 7.2 0 0 1-12 5l-2-2m0 5v-5h5")
    private val outline = FloatArray(194)
    private val circle = FloatArray(194)
    init {
        val measure = PathMeasure(drop, true)
        val pos = FloatArray(2)
        for (i in 0..96) {
            measure.getPosTan(measure.length * (i / 96f), pos, null)
            val a = -TAU * (.25f + i / 96f)
            outline[i*2] = (pos[0] - 20) * 123 / 36
            outline[i*2+1] = (pos[1] - 20) * 123 / 36
            circle[i*2] = cos(a) * R
            circle[i*2+1] = sin(a) * R
        }
    }
    private val shape = Path()
    private val line = Path()
    private val pool = Path().apply { addCircle(0f, 0f, R-3, Path.Direction.CW) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val font = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
        textSize = R * .56f
        color = 0xffe9f5ff.toInt()
    }
    private val baseline = 1f - (font.ascent() + font.descent()) / 2
    private val labels = Array(101) { "%$it" }
    private val halo = RadialGradient(0f,0f,1f,BLUE,BLUE and 0xffffff,Shader.TileMode.CLAMP)
    private val light = RadialGradient(0f,0f,1f,0xffdff3ff.toInt(),0xdff3ff,Shader.TileMode.CLAMP)
    private val water = LinearGradient(0f,-R,0f,R,0xff8fd0ff.toInt(),0xff1c5fc4.toInt(),Shader.TileMode.CLAMP)
    private val finalWater = LinearGradient(0f,-61.5f,0f,61.5f,0xff9ad6ff.toInt(),0xff1c5fc4.toInt(),Shader.TileMode.CLAMP)

    private fun ink(color: Int, alpha: Float, width: Float = 0f, shader: Shader? = null): Paint {
        paint.shader = shader
        paint.color = color
        paint.alpha = (unit(alpha) * 255).roundToInt()
        paint.style = if (width > 0f) Paint.Style.STROKE else Paint.Style.FILL
        paint.strokeWidth = width
        return paint
    }

    private fun Canvas.glow(x: Float, y: Float, radius: Float, alpha: Float, shader: Shader = halo) {
        if (alpha <= .005f) return
        save()
        translate(x,y)
        scale(radius,radius)
        drawCircle(0f,0f,1f,ink(Color.WHITE,alpha,shader=shader))
        restore()
    }

    fun draw(c: Canvas, w: Float, h: Float) = with(c) {
        drawColor(0xff050f21.toInt())
        val k = min(w,h*.62f)*.33f/R
        if (k <= 0f) return@with
        save()
        translate(w/2,h*if (w > h) .4f else .45f)
        scale(k,k)
        val bottom = h*(if (w > h) .6f else .55f)/k
        val t = if (still) 0f else time
        for (i in 0 until 26) {
            drawCircle(sin(i*45.3f)*w/(2*k), (.1f+.5f*cos(i*81.7f+t*.05f))*h/k,
                if (i%3==0) 1.1f else .6f, ink(BLUE,.2f+.2f*sin(t*1.3f+i*2)))
        }
        val fade = ease(finish,0f,.35f)
        val normal = 1-fade
        val r = ease(ring)
        val l = ease(lock)
        glow(0f,bottom,44f,.7f*ease(plug))
        glow(0f,0f,R*1.9f,.35f*r*normal)
        val length = ease(thread)*(1-ease(broken))
        if (length > 0f) {
            line.rewind()
            for (i in 0..40) {
                val f = i/40f*length
                val x = sin(f*TAU*2+t*3)*12*(1-l)*(1-f)*min(1f,f*6)
                if (i==0) line.moveTo(0f,R) else line.lineTo(x,mix(R,bottom,f))
            }
            drawPath(line,ink(0xff8fcfff.toInt(),.85f,2.4f))
        }
        if (normal > 0f) {
            drawPath(pool,ink(0xff0b2446.toInt(),.67f*normal))
            save()
            clipPath(pool)
            val level = if (sending) 1-progress else progress
            val y = R-2*R*mix(.05f,.93f,level)
            for (j in 1 downTo 0) {
                val q = j*3f
                line.rewind()
                line.moveTo(-R,R)
                for (i in -60..60 step 3)
                    line.lineTo(i.toFloat(),y-q+sin(i*.13f+t*4+q)*2.2f)
                line.lineTo(R,R)
                line.close()
                drawPath(line,ink(Color.WHITE,l*normal*(if (j==1) .4f else .95f),shader=water))
            }
            restore()
            if (r>0f) drawArc(-R,-R,R,R,90f,360*r,false,ink(0xff8fcfff.toInt(),normal,3f))
            val outer = R+8-3*l
            val gap = 31.5f*(1-l)
            for (i in 0..2) {
                drawArc(-outer,-outer,outer,outer,i*120f-spin*360/TAU+gap,120-gap,false,
                    ink(BLUE,normal*ease(r,.5f,1f),2f))
                val a = (if (sending) t else -t)*3+i*TAU/3
                drawCircle(cos(a)*65,sin(a)*65,2.3f,ink(Color.WHITE,normal*ease(flow)))
            }
            val a = normal*(1-ease(label))
            if (a>0f) {
                save()
                scale(R*.95f/36,R*.95f/36)
                translate(-20f,-20f)
                drawPath(drop,ink(ICE,a,2.7f))
                rotate(if (still) 0f else turn*360/TAU,20f,24f)
                drawPath(arrows,paint)
                restore()
            }
            font.alpha = (255*normal*ease(label)).roundToInt()
            drawText(labels[(progress*100).roundToInt()],0f,baseline,font)
            for (i in 0..1) {
                val u = unit(wave*1.3f-i*.25f)
                if (u>0 && u<1) drawCircle(0f,0f,R*2.42f*u,ink(0xff9bd4ff.toInt(),normal*(1-u)*.8f,1.8f))
            }
            tile(kind.coerceIn(0,5),normal*ease(label))
        }
        if (fade>0) finale(fade)
        val intensity = ease(flow)*length*normal
        if (intensity>0) for (i in 0..8) {
            val f = ((if (still) 0f else travel)+i/9f+1f)%1f
            val y = mix(R,bottom,f)
            glow(0f,y,9f,.8f*intensity)
            drawCircle(0f,y,2.1f,ink(0xffe3f4ff.toInt(),intensity))
        }
        restore()
    }

    private val hues = intArrayOf(0xffb07a,0x8f86ff,0x4fd0a4,0xff86ab,0xffd36b,0x63bbff)
    private val icons = arrayOf(
        svg("M-8 7L-2 -2L2 3L4 1L8 7Z"),
        svg("M-4 -6L6 0L-4 6Z"),
        svg("M-6.3 8a6.3 6.3 0 0 1 12.6 0Z"),
        svg("M-3 5V-6L6 -8V3"),
        svg("M-6 -5H6M-6 0H6M-6 5H1")
    )

    private fun Canvas.tile(i: Int, a: Float) {
        if (a <= .01f) return
        save()
        translate(0f,-R-(if (sending) 17f else 24f))
        val s = (if (sending) 17f else 26f)/24
        scale(s,s)
        drawRoundRect(-12f,-12f,12f,12f,7f,7f,ink(hues[i],a))
        if (i<5) drawPath(icons[i],ink(INK,a,if (i>=3) 2f else 0f))
        ink(INK,a)
        when (i) {
            0 -> drawCircle(4f,-5f,2.2f,paint)
            2 -> drawCircle(0f,-3.5f,3.4f,paint)
            3 -> {
                drawCircle(-5f,5f,2.6f,paint)
                drawCircle(4f,3f,2.6f,paint)
            }
            5 -> for (n in 0..3) {
                val x = (n%2)*8f-4
                val y = (n/2)*8f-4
                drawRoundRect(x-2.7f,y-2.7f,x+2.7f,y+2.7f,1.6f,1.6f,paint)
            }
        }
        restore()
    }

    private fun morph(m: Float) {
        shape.rewind()
        for (i in 0..192 step 2) {
            val x = mix(circle[i],outline[i],m)
            val y = mix(circle[i+1],outline[i+1],m)
            if (i==0) shape.moveTo(x,y) else shape.lineTo(x,y)
        }
        shape.close()
    }

    private fun Canvas.finale(alpha: Float) {
        val f = finish
        val m = ease(f,.35f,.95f)
        val land = f-.95f
        val sq = 1-.1f*ease(f,.1f,.55f)*(1-m)
        val breathe = if (land>0 && !still) 1+.09f*exp(-5*land)*sin(12*land) else 1f
        val flash = exp(-abs(land)*6)
        glow(0f,0f,R*(2.1f+flash),alpha*(.35f+.65f*flash))
        glow(0f,0f,R*1.1f,alpha*flash*.55f,light)
        for (i in 0 until 44) {
            val g = ease(f,.05f+(i%11)*.035f,.85f+(i%7)*.03f)
            if (g<=0 || g>=1) continue
            val a = i*2.399f+g*3.2f
            val d = mix(R*(1.5f+.7f*((i*.37f)%1)),R*.25f,g)
            drawCircle(cos(a)*d,sin(a)*d,R*.028f,
                ink(if (i%4==0) 0xffe9f7ff.toInt() else 0xff6dbbff.toInt(),alpha*sin(TAU*g/2)))
        }
        save()
        scale(breathe*sq,breathe*(2-sq))
        morph(m)
        val fill = (if (sending) .12f else .95f)*alpha*(1-ease(f,.75f,1.35f))
        drawPath(shape,ink(Color.WHITE,fill,shader=finalWater))
        val w = ease(f,.95f,1.75f)
        if (w>0 && w<1) {
            save()
            clipPath(shape)
            translate(mix(-110.7f,110.7f,w),0f)
            rotate(.5f*360/TAU)
            drawRect(-11f,-123f,11f,123f,ink(Color.WHITE,.5f*sin(TAU*w/2)))
            restore()
        }
        drawPath(shape,ink(ICE,alpha,mix(3f,123f/36*2.7f,m)))
        val ar = ease(f,.6f,1f)
        if (ar>0) {
            val x = (f-.6f)*.75f
            val angle = if (still) 0f else -5.5f*exp(-6*x)*cos(9*x)
            val k = mix(.3f,1f,ar)
            scale(123f/36,123f/36)
            translate(0f,4f)
            rotate(angle*360/TAU)
            scale(k,k)
            translate(-20f,-24f)
            drawPath(arrows,ink(ICE,ar,2.7f))
        }
        restore()
        for (i in 0..1) {
            val u = unit((land-i*.14f)/.95f)
            if (u<=0 || u>=1) continue
            val z = 1+u*1.5f
            save()
            scale(z,z)
            drawPath(shape,ink(if (i==0) 0xffe3f5ff.toInt() else 0xff5fb0ff.toInt(),
                (1-u)*(1-u),mix(R*.13f,.6f,u)/z))
            restore()
        }
    }
}
