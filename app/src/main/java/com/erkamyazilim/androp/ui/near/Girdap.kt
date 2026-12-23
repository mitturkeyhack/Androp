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

enum class GirdapFaz { Yaklasiyor, Bulustu, Geciyor, Bitti }

@Composable
fun Girdap(
    faz: GirdapFaz, yakinlik: Float, ilerleme: Float, gonderen: Boolean, tur: Int,
    modifier: Modifier = Modifier, titret: (ms: Int, guc: Float) -> Unit = { _, _ -> }
) {
    val phone = androidx.compose.ui.platform.LocalConfiguration.current.smallestScreenWidthDp < 600
    val scene = remember { GirdapScene() }
    val frame = remember { mutableLongStateOf(0L) }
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
        scene.phone = phone
        scene.input(faz, yakinlik, ilerleme, gonderen, tur, titret)
        if (scene.still && scene.step(0f)) frame.longValue = scene.staticFrame--
    }
    LaunchedEffect(scene) {
        var last = 0L
        val advance: (Long) -> Unit = { now ->
            val elapsed = if (last == 0L) 0f else (now - last) / 1e9f
            last = now
            if (scene.step(elapsed)) frame.longValue = now
        }
        while (true) withFrameNanos(advance)
    }
    ComposeCanvas(modifier.fillMaxSize()) {
        @Suppress("UNUSED_VARIABLE") val tick = frame.longValue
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

private class GirdapScene {
    var phone = true
    var staticFrame = -1L
    private class FileDrop {
        var age = 10f
        var send = false
        var kind = 0
        var side = 1f
        val end get() = if (send) 1.35f else 1.1f
        val active get() = age < end + (if (send) .4f else .94f)
    }

    private val files = Array(4) { FileDrop() }
    private var phase = GirdapFaz.Yaklasiyor
    private var target = 0f
    private var near = 0f
    private var open = 0f
    private var clock = 0f
    private var shock = 2f
    private var meet = 2f
    private var pulse = 1f
    private var idle = 0f
    private var delay = 0f
    private var progress = -1f
    private var kind = 0
    private var side = 1f
    private var sending = false
    private var finish = 0f
    private var cooldown = 0f
    private var arrival = 0f
    private var dirty = true
    var still = false
        set(value) {
            if (field != value) dirty = true
            field = value
        }
    private var buzz: (Int, Float) -> Unit = { _, _ -> }
    private val levels = floatArrayOf(.35f, .55f, .75f, .9f)
    private val beats = floatArrayOf(.35f, .5f, .65f, .95f, 1.15f)
    private val pulses = intArrayOf(8, 10, 12, 38, 12)

    fun input(next: GirdapFaz, proximity: Float, value: Float, sender: Boolean,
              type: Int, callback: (Int, Float) -> Unit) {
        buzz = callback
        sending = sender
        kind = type.coerceIn(0, 5)
        if (next != phase || value != progress) idle = 0f
        progress = value
        if (next != phase) {
            dirty = true
            if (next == GirdapFaz.Bulustu && !still) {
                meet = 0f
                if (shock >= 1.25f) shock = 0f
                buzz(32, .9f)
            }
            if (next == GirdapFaz.Yaklasiyor) meet = 2f
            phase = next
        }
        val n = if (next == GirdapFaz.Yaklasiyor) unit(proximity) else 1f
        if (target != n) dirty = true
        target = n
    }

    fun step(elapsed: Float): Boolean {
        val dt = elapsed.coerceIn(0f, .05f)
        val approaching = phase == GirdapFaz.Yaklasiyor
        val done = phase == GirdapFaz.Bitti
        if (still) {
            if (!dirty) return false
            dirty = false
            near = target
            open = if (approaching) 0f else 1f
            finish = if (done) 2.3f else 0f
            meet = 2f
            shock = 2f
            pulse = 1f
            for (file in files) file.age = 10f
            return true
        }
        if (done && finish >= 2.3f && !dirty) return false
        dirty = false
        idle += elapsed
        delay -= dt
        cooldown -= dt
        arrival -= dt
        val flowing = phase == GirdapFaz.Geciyor && idle < 2.5f
        clock += dt * (if (flowing) 1.22f else 1f)
        val old = near
        near = mix(old, target, 1f - exp(-dt * 9f))
        if (abs(near-target) < .0001f) near = target
        if (approaching && cooldown <= 0f) {
            for (i in 3 downTo 0) if (old < levels[i] && near >= levels[i]) {
                buzz(6 + i*2, .3f + i*.1f)
                cooldown = .4f
                break
            }
        }
        open = unit(open + (if (approaching) -dt else dt) / .43f)
        shock += dt
        if (meet < .35f) {
            val before = meet
            meet += dt
            if (before < .18f && meet >= .18f) buzz(14, .55f)
            if (meet >= .35f) buzz(8, .4f)
        }
        pulse += dt
        var busy = false
        for (file in files) {
            if (file.active) {
                val before = file.age
                file.age += dt
                if (before < file.end && file.age >= file.end) {
                    pulse = 0f
                    if (arrival <= 0f) {
                        buzz(8, .4f)
                        arrival = .5f
                    }
                }
            }
            if (!file.active && flowing && delay <= 0f) {
                file.age = 0f
                file.kind = kind
                file.send = sending
                file.side = side
                side = -side
                delay = .55f
            }
            if (file.active) busy = true
        }
        val before = finish
        if (done && !busy) finish = min(2.3f, finish + dt)
        else if (!done) finish = max(0f, finish - dt*3f)
        for (i in beats.indices) if (before < beats[i] && finish >= beats[i])
            buzz(pulses[i], if (i == 3) 1f else .3f + pulses[i] * .012f)
        return true
    }

    private val clamp = Shader.TileMode.CLAMP
    private val unitBox = android.graphics.RectF(-1f,-1f,1f,1f)
    /** Işık halkası bir kez resme çizilir, sonra yalnızca büyütülür: her karede boyu değişen renk geçişi kimi ekran sürücülerini çökertiyor. */
    private fun disc(gradient: Shader): android.graphics.Bitmap {
        val side = 384
        val bitmap = android.graphics.Bitmap.createBitmap(side,side,android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.translate(side/2f,side/2f)
        canvas.scale(side/2f-1,side/2f-1)
        canvas.drawCircle(0f,0f,1f,Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG).apply { shader = gradient })
        bitmap.prepareToDraw()
        return bitmap
    }
    private val sky = LinearGradient(0f,0f,0f,1f,
        intArrayOf(0xff0b356b.toInt(),0xff061d44.toInt(),0xff020a1d.toInt()),null,clamp)
    private val eye = disc(RadialGradient(0f,0f,1f,intArrayOf(0xff010617.toInt(),0xff041335.toInt(),
        0xff138adc.toInt(),0x551761cb,0x004cff),null,clamp))
    private val ball = disc(RadialGradient(0f,0f,1f,intArrayOf(0xff72eeff.toInt(),
        0xaa126aff.toInt(),0xff82ffff.toInt()),floatArrayOf(0f,.76f,1f),clamp))
    private val wash = LinearGradient(0f,0f,1f,0f,
        intArrayOf(0xd08fe0ff.toInt(),0x783f9fff,0x4fc3ff),null,clamp)
    private val shine = LinearGradient(0f,0f,1f,0f,
        intArrayOf(0xfff0fcff.toInt(),0x90a9e6ff.toInt(),0x4fc3ff),null,clamp)
    private val wakeMatrix = Matrix()
    private val source = floatArrayOf(0f,0f,1f,0f)
    private val ends = FloatArray(4)
    private val edge = Path()
    private val vein = Path()
    private val xs = FloatArray(31)
    private val ys = FloatArray(31)
    private val dx = FloatArray(31)
    private val dy = FloatArray(31)

    fun draw(c: Canvas, w: Float, h: Float) = with(c) {
        if (w <= 0f || h <= 0f) return@with
        save()
        clipRect(0f,0f,w,h)
        scale(w,h)
        drawRect(0f,0f,1f,1f,ink(Color.WHITE,1f,shader=sky))
        restore()
        val k = w / (if (phone && h > w) 200f else 252f)
        val bottom = h/k
        val half = w/(2*k)
        val fade = ease(finish,0f,.35f)
        save()
        clipRect(0f,0f,w,h)
        translate(w/2,0f)
        scale(k,k)
        if (fade < 1f) {
            save()
            translate(0f,bottom*.5f*fade)
            val gather = 1-.82f*fade
            scale(gather,gather)
            water(hypot(half,bottom)*1.12f,bottom,1-fade)
            restore()
            for (file in files) if (file.active) flight(file,bottom,half,1-fade)
        }
        if (fade > 0f) {
            translate(0f,bottom/2)
            val z = min(half*2,bottom*.62f)*.33f/R
            scale(z,z)
            finale(fade)
        }
        restore()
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
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val halo = disc(RadialGradient(0f,0f,1f,BLUE,BLUE and 0xffffff,Shader.TileMode.CLAMP))
    private val light = disc(RadialGradient(0f,0f,1f,0xffdff3ff.toInt(),0xdff3ff,Shader.TileMode.CLAMP))
    private val finalWater = LinearGradient(0f,-61.5f,0f,61.5f,0xff9ad6ff.toInt(),0xff1c5fc4.toInt(),Shader.TileMode.CLAMP)

    private fun ink(color: Int, alpha: Float, width: Float = 0f, shader: Shader? = null): Paint {
        paint.shader = shader
        paint.color = color
        paint.alpha = (unit(alpha) * 255).roundToInt()
        paint.style = if (width > 0f) Paint.Style.STROKE else Paint.Style.FILL
        paint.strokeWidth = width
        return paint
    }

    private fun Canvas.glow(x: Float, y: Float, radius: Float, alpha: Float, image: android.graphics.Bitmap = halo) {
        if (alpha <= .005f) return
        save()
        translate(x,y)
        scale(radius,radius)
        drawBitmap(image,null,unitBox,ink(Color.WHITE,alpha))
        restore()
    }


    private fun Canvas.water(span: Float, bottom: Float, alpha: Float) {
        val s = ease(shock,0f,1.25f)
        val hit = ease(shock,0f,.49f)*(1-ease(shock,.51f,1.49f))
        val a = ease(open)
        val beat = sin(TAU*.5f*unit(pulse/.39f))
        val p = beat*beat
        glow(0f,0f,span,alpha*(.2f+.24f*near+.08f*p))
        vortex(span,clock,hit,alpha*(.34f+.2f*near+.1f*hit)*(1-.22f*a))
        save()
        rotate(clock*.75f*360/TAU)
        if (probe!="ic") vortex(span*.62f,clock*1.25f+1,hit,alpha*.3f*near)
        restore()
        if (probe!="nokta") for (i in 0 until 110) {
            val u = 1-(i*.618f+clock*(.09f+.05f*(i%4)))%1f
            val q = i*2.399f+clock*1.15f-u*4.6f
            val r = 22+span*u
            val y = sin(q)*r
            if (y < -2 || y > bottom+2) continue
            val x = cos(q)*r
            if (abs(x)>129 || (abs(x)<48 && y>bottom*.42f && y<bottom*.6f)) continue
            val size = (if (i%9==0) 1.7f else .8f)*sin(TAU*.5f*u)*(1+.25f*p)
            drawCircle(x,y,size,ink(if (i%13==0) Color.WHITE else 0xa5e4ff,alpha*.75f))
        }
        if (probe!="sok" && s>0 && s<1 && android.os.Build.VERSION.SDK_INT>=29) {
            var v = 0
            val lit = alpha*.6f*sin(TAU*.5f*s)
            for (i in 0..3) for (j in 0..36) {
                val u = j/36f
                val swell = 14*(1-s*.5f)*sin(TAU*.5f*u)
                val mid = s*span*(1-.6f*u)
                val q = i*TAU/4+s*2.4f-u*1.9f
                val cx = cos(q); val cy = sin(q)
                for (k in 0..2) {
                    val r = max(0f,mid+(1-k)*swell)
                    verts[v*2]=r*cx; verts[v*2+1]=r*cy; tints[v]=tint(0x9fe6ff,if (k==1) lit else 0f)
                    v++
                }
            }
            drawVertices(Canvas.VertexMode.TRIANGLES,v*2,verts,0,null,0,tints,0,waves,0,waves.size,ink(Color.WHITE,1f))
        }
        val radius = 26+4*p+6*sin(TAU*.5f*s)
        if (probe!="goz") glow(0f,0f,2*radius,a*alpha,eye)
        if (probe!="yay") for (i in 0..2) {
            val r = radius+i-1
            val angle = clock*1.65f*360/TAU+i*120
            drawArc(-r,-r,r,r,angle,85f,false,ink(0x52eaff,a*alpha*.31f,4f))
            drawArc(-r,-r,r,r,angle,85f,false,ink(0xa6fbff,a*alpha,1f))
        }
        if (a<1 && probe!="top") {
            val y = mix(min(100f,bottom*.48f),6f,near)
            val r = 26+6*near
            val opacity = alpha*(1-a)
            glow(0f,y,70f,.6f*opacity)
            glow(0f,y,r,opacity,ball)
            glow(-8f,y-9,14f,opacity*.47f,light)
            val b = r*.86f
            drawArc(-b,y-b,b,y+b,clock*3*360/TAU,72f,false,ink(0xceffff,opacity,1.6f))
        }
    }

    // Şeritler üçgenlerle çizilir: büyük, içbükey yolları her karede yeniden hesaplatmak orta seviye telefonu yorar.
    private val steps = 88
    private val each = (steps+1)*8
    private val verts = FloatArray(12*each*2)
    private val tints = IntArray(verts.size)
    private val order = ShortArray(12*steps*(6+24)).also { o ->
        var n = 0
        for (j in 0..11) for (i in 0 until steps) {
            val b = j*each+i*8
            fun quad(p: Int, q: Int) {
                o[n++]=(b+p).toShort(); o[n++]=(b+q).toShort(); o[n++]=(b+p+8).toShort()
                o[n++]=(b+q).toShort(); o[n++]=(b+q+8).toShort(); o[n++]=(b+p+8).toShort()
            }
            quad(0,1); quad(2,3); quad(3,4); quad(5,6); quad(6,7)
        }
    }
    private val waves = ShortArray(4*36*12).also { o ->
        var n = 0
        for (i in 0..3) for (j in 0 until 36) for (k in 0..1) {
            val b = i*111+j*3+k
            o[n++]=b.toShort(); o[n++]=(b+1).toShort(); o[n++]=(b+3).toShort()
            o[n++]=(b+1).toShort(); o[n++]=(b+4).toShort(); o[n++]=(b+3).toShort()
        }
    }
    private fun tint(rgb: Int, a: Float) = ((unit(a)*255).toInt() shl 24) or (rgb and 0xffffff)
    private fun band(x: Float, y: Float, bright: Boolean, a: Float): Int {
        val t = unit(((x+96)*196+(y+90)*200)/78416f)
        // Kenar rengi -> parlak orta -> kenar rengi
        val mid = if (bright) 0x5bdeff else 0x138aff
        val top = if (bright) .584f else .463f
        val e = if (t<.5f) 0x165eff else 0x344bff
        val ea = if (t<.5f) .078f else .13f
        val u = 1-abs(t-.5f)*2
        val r = mix((e shr 16 and 255).toFloat(),(mid shr 16 and 255).toFloat(),u).toInt()
        val g = mix((e shr 8 and 255).toFloat(),(mid shr 8 and 255).toFloat(),u).toInt()
        return tint((r shl 16) or (g shl 8) or 255,a*mix(ea,top,u))
    }

    private fun Canvas.vortex(span: Float, t: Float, hit: Float, alpha: Float) {
        if (alpha < .001f || probe=="serit") return
        val spin = t*1.15f+near*2+hit*2.6f
        var v = 0
        for (j in 0..11) {
            val bright = j%3==0
            val wide = if (bright) 1.15f else .6f
            val color = if (bright) 0xacffff else 0x57dfff
            val lit = alpha*(if (bright) .56f else .24f)
            for (i in 0..steps) {
                val u = i/steps.toFloat()
                val r = 5+span*u
                val base = j*TAU/12+spin-u*(6.5f+2*near-4*hit)+.18f*sin(u*15-t*3+j)
                val turn = sin(u*3.1f)
                // Eğimin sayısal türevi: çizgi her yerde aynı kalınlıkta dursun.
                val slope = (-(6.5f+2*near-4*hit)+2.7f*cos(u*15-t*3+j))*r/span
                val nl = 1/hypot(1f,slope)
                for (side in 0..1) {
                    val b = base+turn*(if (side==1) .33f else .02f)
                    val cx = cos(b); val cy = sin(b)
                    val x = r*cx; val y = r*sin(b)
                    val f = v+side
                    verts[f*2]=x; verts[f*2+1]=y; tints[f]=band(x,y,bright,alpha)
                    // Yarıçap ve açı yönlerinden dik doğrultu
                    val nx = (-cy-slope*cx)*nl; val ny = (cx-slope*cy)*nl
                    val l = v+2+side*3
                    verts[l*2]=x-nx*wide; verts[l*2+1]=y-ny*wide; tints[l]=tint(color,0f)
                    verts[l*2+2]=x; verts[l*2+3]=y; tints[l+1]=tint(color,lit)
                    verts[l*2+4]=x+nx*wide; verts[l*2+5]=y+ny*wide; tints[l+2]=tint(color,0f)
                }
                v += 8
            }
        }
        // Android 10 öncesinde donanım bu çağrıyı çizmez; orada yalnızca kenar çizgileri kalır.
        if (android.os.Build.VERSION.SDK_INT>=29)
            drawVertices(Canvas.VertexMode.TRIANGLES,verts.size,verts,0,null,0,tints,0,order,0,order.size,ink(Color.WHITE,1f))
        else for (j in 0..11) for (side in 0..1) {
            line.rewind()
            for (i in 0..steps) {
                val l = (j*each+i*8+3+side*3)*2
                if (i==0) line.moveTo(verts[l],verts[l+1]) else line.lineTo(verts[l],verts[l+1])
            }
            drawPath(line,ink(if (j%3==0) 0xacffff else 0x57dfff,alpha*(if (j%3==0) .56f else .22f),if (j%3==0) 1.5f else .65f))
        }
    }

    // Aynı eğriyi iki yönde örnekle. Metin hizasında iki yandan dolaş.
    private fun Canvas.flight(file: FileDrop, bottom: Float, half: Float, alpha: Float) {
        val age = file.age
        val end = file.end
        val size = min(26f,bottom*.115f)
        val landing = bottom*.885f
        var length = 0f
        for (i in 0..30) {
            val time = age-.4f*i/30
            val u = ease(time,0f,end)
            val v = if (file.send) 1-u else u
            // Tek akıcı yay: gözden karşı yana salınır, yazının yanından dolaşır, ortaya döner.
            val lane = ease(v,.16f,.52f)*(1-ease(v,.64f,1f))
            val sway = if (v<.4f) sin(v/.4f*TAU*.5f) else 0f
            xs[i] = file.side*half*(lane*.76f-.2f*sway*sway)
            ys[i] = landing*v
            if (i>0) length += hypot(xs[i]-xs[i-1],ys[i]-ys[i-1])
        }
        val visible = if (file.send) ease(age,0f,.16f)*(1-ease(age,end-.23f,end))
                      else ease(age,0f,.24f)
        if (length>2f) wake(size,unit(length/34),alpha)
        val after = age-end
        if (file.send && after>=0f) return
        val melt = ease(after,.5f,.68f)
        val fall = ease(after,.55f,.94f)
        val bounce = max(0f,after)
        val y = ys[0]+size*.28f*sin(bounce*24)*exp(-bounce*7)+fall*(bottom-landing)
        save()
        translate(xs[0],y)
        rotate(10*file.side*sin(TAU*unit(age/end)))
        val z = size/24*visible*(1-.77f*melt)*(1+.16f*sin(24*bounce)*exp(-7*bounce))
        if (z>.001f && melt<1) {
            save()
            scale(z,z)
            tile(file.kind,alpha*visible*(1-melt))
            restore()
        }
        if (melt>0) {
            val a = alpha*melt*(1-fall)
            glow(0f,0f,12f,a)
            drawCircle(0f,0f,3.8f,ink(ICE,a))
        }
        restore()
    }

    private fun Canvas.wake(size: Float, live: Float, alpha: Float) {
        ends[0] = xs[0]
        ends[1] = ys[0]
        ends[2] = xs[30]
        ends[3] = ys[30]
        wakeMatrix.setPolyToPoly(source,0,ends,0,2)
        wash.setLocalMatrix(wakeMatrix)
        shine.setLocalMatrix(wakeMatrix)
        line.rewind()
        vein.rewind()
        for (i in 0..30) {
            val prev = max(0,i-1)
            val next = min(30,i+1)
            val x = xs[next]-xs[prev]
            val y = ys[next]-ys[prev]
            val u = i/30f
            val w = size*.43f*live*(1-u).pow(1.25f)*(1+.07f*sin(u*13-clock*16)) /
                max(.001f,hypot(x,y))
            dx[i] = -y*w
            dy[i] = x*w
            if (i==0) {
                line.moveTo(xs[i]+dx[i],ys[i]+dy[i])
                vein.moveTo(xs[i]-.35f*dx[i],ys[i]-.35f*dy[i])
            } else {
                line.lineTo(xs[i]+dx[i],ys[i]+dy[i])
                if (i<=21) vein.lineTo(xs[i]-.35f*dx[i],ys[i]-.35f*dy[i])
            }
        }
        edge.set(line)
        for (i in 30 downTo 0) line.lineTo(xs[i]-dx[i],ys[i]-dy[i])
        line.close()
        drawPath(line,ink(Color.WHITE,alpha,shader=wash))
        drawPath(edge,ink(Color.WHITE,alpha,1f,shine))
        drawPath(vein,ink(Color.WHITE,alpha*.8f,1.5f*live,shine))
        for (j in 0..4) {
            val n = 8+j*5
            val z = (if (j%2==0) 1 else -1)*(1.3f+n*.05f)
            drawCircle(xs[n]+dx[n]*z,ys[n]+dy[n]*z,(1.9f-j*.27f)*live,ink(0xc9f1ff,alpha*.8f))
        }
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
        val fill = .95f*alpha*(1-ease(f,.75f,1.35f))
        drawPath(shape,ink(Color.WHITE,fill,shader=finalWater))
        val w = ease(f,.95f,1.75f)
        if (w>0 && w<1) {
            save()
            clipPath(shape)
            translate(mix(-110.7f,110.7f,w),0f)
            rotate(.5f*360/TAU)
            drawRect(-11f,-123f,11f,123f,ink(Color.WHITE,alpha*.5f*sin(TAU*w/2)))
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
            drawPath(arrows,ink(ICE,alpha*ar,2.7f))
        }
        restore()
        for (i in 0..1) {
            val u = unit((land-i*.14f)/.95f)
            if (u<=0 || u>=1) continue
            val z = 1+u*1.5f
            save()
            scale(z,z)
            drawPath(shape,ink(if (i==0) 0xffe3f5ff.toInt() else 0xff5fb0ff.toInt(),
                alpha*(1-u)*(1-u),mix(R*.13f,.6f,u)/z))
            restore()
        }
    }
}
