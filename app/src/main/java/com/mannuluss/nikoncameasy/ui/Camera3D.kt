package com.mannuluss.nikoncameasy.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas as NCanvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.PathParser
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class CamMood { IDLE, SEARCHING, ON }

/** Animated pseudo-3D Nikon D5600 drawn in a single Canvas pass. */
@Composable
fun Camera3D(mood: CamMood, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val moodState = rememberUpdatedState(mood)
    val gear = remember { Gear() }
    val anim = remember { CamAnim() }
    val tick = remember { mutableLongStateOf(0L) }
    var resumed by remember { mutableStateOf(false) }
    val still = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }

    // Lifecycle + tilt sensor: registered only while resumed.
    DisposableEffect(lifecycleOwner) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = if (still) null else
            sm?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
                ?: sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val rot = FloatArray(9)
        val ori = FloatArray(3)
        var baseR = 0f
        var baseP = 0f
        var hasBase = false
        var registered = false
        fun wrap(a: Float): Float {
            var v = a
            while (v > PI) v -= (2 * PI).toFloat()
            while (v < -PI) v += (2 * PI).toFloat()
            return v
        }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(rot, e.values)
                SensorManager.getOrientation(rot, ori)
                val p = ori[1]
                val r = ori[2]
                if (!hasBase) { baseR = r; baseP = p; hasBase = true }
                // Baseline slowly follows the current reading.
                baseR += wrap(r - baseR) * 0.004f
                baseP += (p - baseP) * 0.004f
                val dr = Math.toDegrees(wrap(r - baseR).toDouble()).toFloat()
                val dp = Math.toDegrees((p - baseP).toDouble()).toFloat()
                val ty = (dr * 0.6f).coerceIn(-18f, 18f)
                val tp = (dp * 0.4f).coerceIn(-12f, 12f)
                anim.tiltYaw += (ty - anim.tiltYaw) * 0.15f
                anim.tiltPitch += (tp - anim.tiltPitch) * 0.15f
            }

            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) {}
        }
        fun register() {
            if (sensor != null && !registered) {
                hasBase = false
                registered = sm!!.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
            }
        }
        fun unregister() {
            if (registered) { sm?.unregisterListener(listener); registered = false }
        }
        val observer = LifecycleEventObserver { _, ev ->
            when (ev) {
                Lifecycle.Event.ON_RESUME -> { resumed = true; register() }
                Lifecycle.Event.ON_PAUSE -> { resumed = false; unregister() }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            unregister()
        }
    }

    // Frame loop: smoothing is frame-time independent.
    LaunchedEffect(resumed, still) {
        if (!resumed) return@LaunchedEffect
        if (still) {
            anim.yaw = -24f; anim.pitch = -6f; anim.push = 0f; anim.glint = -1f
            tick.longValue++
            return@LaunchedEffect
        }
        var last = 0L
        var prev = moodState.value
        while (true) {
            androidx.compose.runtime.withFrameNanos { t ->
                val dt = if (last == 0L) 1f / 60f else ((t - last) / 1e9f).coerceIn(0.001f, 0.1f)
                last = t
                val m = moodState.value
                if (m != prev) {
                    if (m == CamMood.ON) anim.glint = 0f
                    prev = m
                }
                val ms = t / 1_000_000.0
                val searching = m == CamMood.SEARCHING
                val amp = when (m) { CamMood.IDLE -> 6f; CamMood.SEARCHING -> 30f; CamMood.ON -> 16f }
                val period = if (searching) 700.0 else 1700.0
                val yawT = (if (searching) 0f else -20f) +
                    (sin(ms / period) * amp).toFloat() + anim.tiltYaw + anim.dragYaw
                val pitchT = -6f + anim.tiltPitch
                val k = 1f - Math.pow(0.92, dt * 60.0).toFloat()
                anim.yaw += (yawT - anim.yaw) * k
                anim.pitch += (pitchT - anim.pitch) * k
                anim.push = if (searching) (sin(ms / 420.0) * 7).toFloat() else 0f
                if (anim.glint >= 0f) {
                    anim.glint += dt / 0.8f
                    if (anim.glint >= 1f) anim.glint = -1f
                }
                tick.longValue = t
            }
        }
    }

    Canvas(
        modifier
            .fillMaxWidth()
            .height(310.dp)
            .semantics { contentDescription = "Nikon D5600" }
            .pointerInput(still) {
                if (still) return@pointerInput
                detectHorizontalDragGestures(
                    onDragEnd = { anim.dragYaw = 0f },
                    onDragCancel = { anim.dragYaw = 0f },
                ) { change, amount ->
                    change.consume()
                    anim.dragYaw = (anim.dragYaw + amount / density * 0.6f).coerceIn(-42f, 42f)
                }
            }
    ) {
        tick.longValue // read here: redraw only, no recomposition
        val lamp = when (moodState.value) {
            CamMood.ON -> 0xFF4BE58C
            CamMood.SEARCHING -> 0xFFFFB020
            CamMood.IDLE -> 0xFF4A4D53
        }.toInt()
        drawIntoCanvas { c ->
            gear.render(c.nativeCanvas, size.width, size.height, density, anim.yaw, anim.pitch, anim.push, lamp, anim.glint)
        }
    }
}

private class CamAnim {
    var yaw = -24f
    var pitch = -6f
    var push = 0f
    var glint = -1f
    var tiltYaw = 0f
    var tiltPitch = 0f
    var dragYaw = 0f
}

private fun hc(s: String) = Color.parseColor(s)

private const val BODY = "M28 94Q28 76 46 73L104 68Q113 66 118 56L131 31Q135 22 146 21H198Q209 22 213 31L225 56Q229 66 238 68L276 73Q292 76 292 94V196Q292 214 274 214H50Q28 214 28 194Z"
private const val GRIP = "M30 100Q30 82 48 82H76Q97 84 97 108V194Q97 212 80 212H50Q30 212 30 194Z"
private const val RING_TEXT = "AF-P NIKKOR 18-55mm 1:3.5-5.6G VR"

/** All preallocated drawing objects; design space is 320x240 (1 unit = 1 dp). */
private class Gear {
    private val vals = FloatArray(9)
    private val mat = Matrix()
    private var cx = 1f
    private var sx = 0f
    private var cy = 1f
    private var sy = 0f

    private fun p(style: Paint.Style) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.style = style }
    private val fill = p(Paint.Style.FILL)
    private val stroke = p(Paint.Style.STROKE)

    private val body = PathParser.createPathFromPathData(BODY)
    private val grip = PathParser.createPathFromPathData(GRIP)
    private val bodyHi = PathParser.createPathFromPathData("M46 74.500L105 69.500Q114 67 119.500 57L132.500 32Q136 23 146 22.500H198Q208 23 211.500 32L223.500 57Q228 67 238 69.500L276 74.500")
    private val brow = PathParser.createPathFromPathData("M124 58Q172 44 220 58")
    private val rubber = PathParser.createPathFromPathData("M246 112H291V196Q291 213 274 213H232Q250 180 246 112Z")
    private val gripHi = PathParser.createPathFromPathData("M32 100Q32 84 48 83.500H76Q95 85 95.500 106")
    private val redMark = PathParser.createPathFromPathData("M66 90H93Q92 104 80 111Q74 98 66 90Z")
    private val glare = PathParser.createPathFromPathData("M145 128Q152 112 169 110Q158 118 153 133Z")
    private val ringTextPath = Path().apply {
        moveTo(127.5f, 142f)
        arcTo(RectF(127.5f, 97.5f, 216.5f, 186.5f), 180f, 359.99f)
    }
    private val glassClip = Path().apply { addCircle(172f, 142f, 37f, Path.Direction.CW) }
    private val glintBand = Path().apply {
        moveTo(-6f, -40f); lineTo(10f, -40f); lineTo(0f, 40f); lineTo(-16f, 40f); close()
    }
    private val rectA = RectF(82f, 54f, 110f, 74f)
    private val rectB = RectF(48f, 66f, 72f, 78f)
    private val rectC = RectF(243f, 128f, 255f, 150f)

    private val cBody = hc("#33363B")
    private val cBodyFront = hc("#1B1D20")

    // Rubber dot pattern: 5x5 design-unit tile rendered at 4x.
    private val patternPaint = p(Paint.Style.FILL).apply {
        val bmp = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
        val bc = NCanvas(bmp)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG)
        tp.color = hc("#1A1C1F"); bc.drawRect(0f, 0f, 20f, 20f, tp)
        tp.color = hc("#2B2E33"); bc.drawCircle(6f, 6f, 3.6f, tp)
        tp.color = hc("#0F1012"); bc.drawCircle(16f, 16f, 3.6f, tp)
        val sh = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        sh.setLocalMatrix(Matrix().apply { setScale(0.25f, 0.25f) })
        shader = sh
        isFilterBitmap = true
    }
    private val bodyGrad = p(Paint.Style.FILL).apply {
        // objectBoundingBox (28,21)-(292,214), vector (0,0)->(0.6,1)
        shader = LinearGradient(
            28f, 21f, 28f + 0.6f * 264f, 214f,
            intArrayOf(hc("#4A4E55"), hc("#2A2D32"), hc("#17191C")), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
        )
    }
    private val rimGrad = p(Paint.Style.FILL).apply {
        shader = LinearGradient(
            114f, 84f, 230f, 200f,
            intArrayOf(hc("#7B8088"), hc("#2C2F34"), hc("#0E0F11")), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP
        )
    }
    private val glassGrad = p(Paint.Style.FILL).apply {
        shader = RadialGradient(
            164.6f, 130.9f, 55.5f,
            intArrayOf(hc("#5A7FB8"), hc("#23305E"), hc("#070A14")), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
        )
    }
    private val shadowPaint = p(Paint.Style.FILL).apply {
        shader = RadialGradient(
            0f, 0f, 148f, intArrayOf(0x802E2205.toInt(), 0x002E2205), null, Shader.TileMode.CLAMP
        )
    }
    private val glintPaint = p(Paint.Style.FILL)

    private val nikonPaint = p(Paint.Style.FILL).apply {
        color = hc("#F5F6F7"); textSize = 19f; textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, 800, true)
    }
    private val modelPaint = p(Paint.Style.FILL).apply {
        color = hc("#E3E5E8"); textSize = 12.5f; textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, 600, false)
    }
    private val ringTextPaint = p(Paint.Style.FILL).apply {
        color = hc("#D3D7DD"); textSize = 7.2f; letterSpacing = 0.6f / 7.2f
        typeface = Typeface.create(Typeface.DEFAULT, 600, false)
    }
    private val ringTextOffset = 0.03f * (2f * PI.toFloat() * 44.5f)

    private val dashZoom = DashPathEffect(floatArrayOf(5f, 4f), 0f)
    private val dashFocus = DashPathEffect(floatArrayOf(2f, 2.5f), 0f)

    // Lens ring table (z 18..86 step 2).
    private val ringCount = 35
    private val ringZ = FloatArray(ringCount)
    private val ringR = FloatArray(ringCount)
    private val ringColor = IntArray(ringCount)
    private val ringDash = IntArray(ringCount)

    init {
        val light = hc("#3E4249")
        val dark = hc("#2A2D31")
        for (i in 0 until ringCount) {
            val z = 18 + i * 2
            val zoom = z > 32 && z < 58
            val focus = z > 68 && z < 82
            ringZ[i] = z.toFloat()
            ringR[i] = if (z < 26) 64f else if (zoom) 62f else 58f
            ringColor[i] = if (zoom || focus) light else dark
            ringDash[i] = if (zoom) 1 else if (focus) 2 else 0
        }
    }

    /** Saves the canvas and concats the homography for a layer at height z. */
    private fun begin(nc: NCanvas, z: Float, d: Float, px: Float, py: Float) {
        val s = 1.12f
        vals[0] = s * cy; vals[1] = 0f; vals[2] = s * z * sy
        vals[3] = s * sx * sy; vals[4] = s * cx; vals[5] = -s * sx * z * cy
        vals[6] = cx * sy / 1000f; vals[7] = -sx / 1000f; vals[8] = 1f - cx * cy * z / 1000f
        mat.setValues(vals)
        mat.preTranslate(-160f, -120f)
        mat.postScale(d, d)
        mat.postTranslate(px, py)
        nc.save()
        nc.concat(mat)
    }

    private fun circle(nc: NCanvas, r: Float, color: Int, cxp: Float = 172f, cyp: Float = 142f) {
        fill.color = color
        nc.drawCircle(cxp, cyp, r, fill)
    }

    fun render(
        nc: NCanvas, w: Float, h: Float, d: Float,
        yaw: Float, pitch: Float, push: Float, lamp: Int, glint: Float,
    ) {
        val rx = Math.toRadians(pitch.toDouble())
        val ry = Math.toRadians(yaw.toDouble())
        cx = cos(rx).toFloat(); sx = sin(rx).toFloat()
        cy = cos(ry).toFloat(); sy = sin(ry).toFloat()
        val px = w / 2f
        val top = (h - 310f * d) / 2f
        val py = top + 148f * d

        // Floor shadow
        nc.save()
        nc.translate(px, top + 283f * d)
        nc.scale(d, d * 22f / 148f)
        nc.drawCircle(0f, 0f, 148f, shadowPaint)
        nc.restore()

        // Body slabs
        var z = -26f
        while (z < 16f) {
            begin(nc, z, d, px, py)
            fill.color = if (z < -20f) cBody else cBodyFront
            val col = fill.color
            fill.color = 0xFF24272B.toInt(); nc.drawRoundRect(rectA, 4f, 4f, fill)
            fill.color = 0xFF3A3D43.toInt(); nc.drawRoundRect(rectB, 5f, 5f, fill)
            fill.color = col; nc.drawPath(body, fill)
            nc.restore()
            z += 3f
        }

        // Front face
        begin(nc, 16f, d, px, py)
        nc.drawPath(body, bodyGrad)
        stroke.pathEffect = null
        stroke.color = 0xFF8B9098.toInt(); stroke.strokeWidth = 1.6f; nc.drawPath(bodyHi, stroke)
        stroke.color = 0xFF101113.toInt(); stroke.strokeWidth = 1.5f; nc.drawPath(brow, stroke)
        nc.drawPath(rubber, patternPaint)
        nc.drawText("Nikon", 172f, 44f, nikonPaint)
        nc.drawText("D5600", 264f, 99f, modelPaint)
        circle(nc, 5f, 0xFF0E0F11.toInt(), 108f, 88f)
        circle(nc, 3f, lamp, 108f, 88f)
        fill.color = 0xFF3B3E44.toInt(); nc.drawRoundRect(rectC, 6f, 6f, fill)
        stroke.color = 0xFF0E0F11.toInt(); stroke.strokeWidth = 1f; nc.drawRoundRect(rectC, 6f, 6f, stroke)
        circle(nc, 72f, 0xFF0D0E10.toInt())
        stroke.color = 0xFFA9AEB6.toInt(); stroke.strokeWidth = 2.5f; nc.drawCircle(172f, 142f, 69f, stroke)
        nc.restore()

        // Grip slabs
        z = 17f
        while (z < 35f) {
            begin(nc, z, d, px, py)
            fill.color = 0xFF141518.toInt(); nc.drawPath(grip, fill)
            nc.restore()
            z += 2f
        }
        begin(nc, 35f, d, px, py)
        nc.drawPath(grip, patternPaint)
        stroke.color = 0xFF6B7078.toInt(); stroke.strokeWidth = 1.5f; nc.drawPath(gripHi, stroke)
        fill.color = 0xFFD8232A.toInt(); nc.drawPath(redMark, fill)
        nc.restore()

        // Lens barrel rings
        fill.color = 0xFF1A1C1F.toInt()
        stroke.strokeWidth = 3f
        for (i in 0 until ringCount) {
            begin(nc, ringZ[i] + push, d, px, py)
            fill.color = 0xFF1A1C1F.toInt()
            nc.drawCircle(172f, 142f, ringR[i], fill)
            stroke.color = ringColor[i]
            stroke.pathEffect = when (ringDash[i]) { 1 -> dashZoom; 2 -> dashFocus; else -> null }
            nc.drawCircle(172f, 142f, ringR[i], stroke)
            nc.restore()
        }
        stroke.pathEffect = null

        // Lens front ring
        begin(nc, 88f + push, d, px, py)
        nc.drawCircle(172f, 142f, 58f, rimGrad)
        circle(nc, 52f, 0xFF101114.toInt())
        stroke.color = 0xFFD9AE4A.toInt(); stroke.strokeWidth = 1.8f; nc.drawCircle(172f, 142f, 53.5f, stroke)
        nc.drawTextOnPath(RING_TEXT, ringTextPath, ringTextOffset, 0f, ringTextPaint)
        nc.restore()

        // Glass
        begin(nc, 89f + push, d, px, py)
        circle(nc, 40f, 0xFF050609.toInt())
        nc.drawCircle(172f, 142f, 37f, glassGrad)
        stroke.color = 0x598C9DD8; stroke.strokeWidth = 2f; nc.drawCircle(172f, 142f, 22f, stroke)
        circle(nc, 12f, 0xFF04060C.toInt())
        fill.color = 0xD9E6F4FF.toInt(); nc.drawPath(glare, fill)
        circle(nc, 5f, 0x8CB48CE0.toInt(), 190f, 160f)
        circle(nc, 2.5f, 0xB38FE0C8.toInt(), 183f, 152f)
        if (glint >= 0f) {
            nc.save()
            nc.clipPath(glassClip)
            nc.translate(172f - 50f + 100f * glint, 142f)
            glintPaint.color = Color.argb((sin(PI * glint) * 170).toInt(), 255, 255, 255)
            nc.drawPath(glintBand, glintPaint)
            nc.restore()
        }
        nc.restore()
    }
}
