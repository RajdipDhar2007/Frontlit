package com.rajdipdhar.frontlit.face

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import androidx.core.graphics.withRotation
import androidx.core.graphics.withSave
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Every picture the filters use, drawn in code the first time it is needed. Each is laid out in units
 * where the width is 100, so the size in pixels can change without redrawing anything.
 */
enum class Art(private val pixels: Int, private val aspect: Float, private val paint: Canvas.(FaceMesh) -> Unit) {
    PuppyEar(640, 1.13f, { puppyEar(); fadeOut(86f, 110f) }),
    PuppyMuzzle(640, 0.643f, { puppyMuzzle() }),
    PuppyNose(512, 0.744f, { puppyNose() }),
    Tongue(384, 1.722f, { tongue() }),
    KittenEar(640, 1.097f, { kittenEar(); fadeOut(88f, 106.7f) }),
    KittenNose(384, 0.77f, { pinkNose(0xFFF59DB0, 0xFFD96A86) }),
    Whiskers(768, 0.548f, { whiskers() }),
    BunnyEar(512, 2.766f, { bunnyEar(); fadeOut(236f, 273.6f) }),
    BunnyNose(384, 0.78f, { pinkNose(0xFFFFB7C5, 0xFFEB7F9B) }),
    Peony(512, 1f, { peony() }),
    Rose(512, 1f, { rose() }),
    Daisy(512, 1f, { daisy() }),
    Blossom(512, 1f, { blossom() }),
    Leaves(512, 1f, { leaves() }),
    BlueWing(512, 1.25f, { wing(0xFF0B2E8A, 0xFF1E7BFF, 0xFF8FE3FF) }),
    LilacWing(512, 1.25f, { wing(0xFF4A2380, 0xFFB06BF0, 0xFFFFD0F4) }),
    HeartGlasses(1024, 0.4423f, { heartGlasses() }),
    PinkArm(256, 0.13f, { arm(0xFFFF5C93, 0xFFC22560) }),
    Aviators(1024, 0.4156f, { aviators() }),
    GoldArm(256, 0.13f, { arm(0xFFF3D68A, 0xFF8E6A24) }),
    Halo(768, 1f, { halo() }),
    HaloGlow(384, 1f, { haloGlow() }),
    Horn(512, 1.571f, { horn(); fadeOut(134f, 154f) }),
    Crown(2048, 0.1296f, { crown() }),
    Heart(384, 1f, { glossyHeart() }),
    WarmBlush(MAKEUP, FACE, { face(it) { blush(0xFFE8826A, 0.30f) } }),
    PinkBlush(MAKEUP, FACE, { face(it) { blush(0xFFF0607F, 0.36f); gloss(0xFFD9506C, 0.30f) } }),
    CatEyes(MAKEUP, FACE, { face(it) { blush(0xFFF0607F, 0.26f); liner(wing = 1.5f, thick = 0.26f); lashes(0.75f); gloss(0xFFC93D5C, 0.34f) } }),
    Shimmer(MAKEUP, FACE, { face(it) { shimmer() } }),
    GlassesShade(MAKEUP, FACE, { face(it) { glassesShade() } }),
    DevilEyes(MAKEUP, FACE, { face(it) { smoke(0xFF7A0010, 0.62f); liner(wing = 1.8f, thick = 0.32f); lashes(0.8f); gloss(0xFF8E0018, 0.72f) } }),
    HeartCheeks(MAKEUP, FACE, { face(it) { heartCheeks() } }),
    Freckles(MAKEUP, FACE, { face(it) { freckles() } }),
    Glam(MAKEUP, FACE, { face(it) { glam() } }),
    Doll(MAKEUP, FACE, { face(it) { doll() } }),

    /** Not make-up: marks which parts of the face are skin. */
    Skin(512, FACE, { face(it) { skin() } }),
    ;

    /** Draws it. Takes a moment, so keep the result. */
    fun draw(mesh: FaceMesh): Bitmap {
        val bitmap = createBitmap(pixels, (pixels * aspect).toInt())
        val canvas = Canvas(bitmap)
        canvas.scale(pixels / 100f, pixels / 100f)
        canvas.paint(mesh)
        return bitmap
    }
}

private const val MAKEUP = 1024
private const val FACE = (FaceMesh.TOP - FaceMesh.BOTTOM) / (FaceMesh.HALF_WIDTH * 2f)

/** Lets the foot of a prop melt into the hair it stands in. */
private fun Canvas.fadeOut(from: Float, to: Float) {
    val fade = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    drawRect(0f, from, 100f, 400f, fade.down(from, to, 0xFF000000, 0x00000000))
}

// Animals

private fun Canvas.puppyEar() {
    // Rises from the head and folds over, so the tip hangs down and out to the left.
    val back = shape {
        moveTo(88f, 108f)
        cubicTo(96f, 66f, 86f, 22f, 60f, 12f)
        cubicTo(36f, 4f, 16f, 22f, 10f, 48f)
        cubicTo(6f, 68f, 8f, 88f, 18f, 94f)
        cubicTo(30f, 100f, 42f, 84f, 48f, 68f)
        cubicTo(52f, 78f, 54f, 96f, 56f, 108f)
        close()
    }
    val flow = { x: Float, y: Float -> if (x < 56f) 1.75f + (56f - x) * 0.006f else if (y < 40f) 2.6f else -1.4f }
    drawPath(back, ink(0xFF6B4023).down(8f, 108f, 0xFF7A4A2A, 0xFF5B351D))
    fur(back, 2600, 11f, 0.75f, 1, flow = flow) { x, y, r ->
        shade(0xFF8A5631, 0xFF4A2A16, (y - 20f) / 90f + if (x < 40f) 0.15f else 0f, r, 0.2f)
    }
    val inner = shape {
        moveTo(82f, 108f)
        cubicTo(86f, 76f, 80f, 44f, 62f, 32f)
        cubicTo(56f, 44f, 54f, 58f, 58f, 74f)
        cubicTo(61f, 86f, 62f, 98f, 63f, 108f)
        close()
    }
    drawPath(inner, ink(0xFFD9A08A, 0.9f).blur(3f))
    fur(inner, 420, 9f, 0.6f, 2, 0.6f, flow = { _, _ -> -1.5f }) { _, _, r -> shade(0xFFE8B8A2, 0xFFA96F58, r.nextFloat(), r) }
    // The fold catches the light and shades what is under it.
    val fold = shape { moveTo(62f, 26f); cubicTo(50f, 36f, 48f, 54f, 48f, 70f) }
    drawPath(fold.moved(4f, 3f), line(0xFF2B150A, 5f, 0.45f).blur(4f))
    fur(shape { addOval(oval(36f, 24f, 26f, 9f), Path.Direction.CW) }, 420, 12f, 0.7f, 3, 0.6f, flow = flow) { _, _, r -> shade(0xFFB98356, 0xFF8F5C36, r.nextFloat(), r) }
}

private fun Canvas.puppyMuzzle() {
    val muzzle = shape {
        moveTo(50f, 4f)
        cubicTo(66f, 2f, 76f, 14f, 88f, 26f)
        cubicTo(97f, 38f, 88f, 54f, 70f, 54f)
        cubicTo(60f, 54f, 54f, 48f, 50f, 42f)
        cubicTo(46f, 48f, 40f, 54f, 30f, 54f)
        cubicTo(12f, 54f, 3f, 38f, 12f, 26f)
        cubicTo(24f, 14f, 34f, 2f, 50f, 4f)
        close()
    }
    drawPath(muzzle, ink(0xFFFFF6EA, 0.34f).blur(6f))
    fur(muzzle, 900, 8f, 0.5f, 4, 0.34f, flow = { x, y -> away(x, y, 50f, 8f) }) { _, _, r -> shade(0xFFFFFFFF, 0xFFE8D3BD, r.nextFloat(), r, 0.05f) }
    drawPath(shape { moveTo(50f, 20f); lineTo(50f, 38f) }, line(0xFF3A2418, 1.3f, 0.7f))
    val random = Random(5)
    for (side in listOf(-1f, 1f)) for (row in 0..2) for (i in 0..2) {
        drawCircle(50f + side * (17f + i * 8f + row * 2f), 27f + row * 7f + i * 1.5f + random.nextFloat(), 1.15f, ink(0xFF3A2418, 0.75f))
    }
}

private fun Canvas.puppyNose() {
    val nose = shape {
        moveTo(50f, 6f)
        cubicTo(72f, 4f, 93f, 12f, 93f, 28f)
        cubicTo(93f, 46f, 68f, 52f, 60f, 64f)
        cubicTo(56f, 70f, 44f, 70f, 40f, 64f)
        cubicTo(32f, 52f, 7f, 46f, 7f, 28f)
        cubicTo(7f, 12f, 28f, 4f, 50f, 6f)
        close()
    }
    drawPath(nose.moved(0f, 3f), ink(0xFF000000, 0.35f).blur(4f))
    drawPath(nose, ink(0xFF000000).round(50f, 20f, 62f, 0xFF4A403E, 0xFF231C1B, 0xFF0C0909))
    withClip(nose) {
        // Leathery texture.
        val random = Random(6)
        repeat(900) {
            drawCircle(random.nextFloat() * 100f, random.nextFloat() * 74f, 0.7f, ink(if (it % 2 == 0) 0xFF6A5D5A else 0xFF000000, 0.22f))
        }
        for (side in listOf(-1f, 1f)) {
            drawPath(
                shape {
                    moveTo(50f + side * 12f, 40f)
                    cubicTo(50f + side * 18f, 28f, 50f + side * 34f, 28f, 50f + side * 34f, 38f)
                    cubicTo(50f + side * 30f, 46f, 50f + side * 18f, 48f, 50f + side * 12f, 40f)
                    close()
                },
                ink(0xFF000000, 0.95f).blur(1.4f),
            )
        }
        drawPath(shape { moveTo(50f, 44f); lineTo(50f, 72f) }, line(0xFF000000, 2f, 0.8f).blur(0.8f))
    }
    drawOval(oval(40f, 17f, 21f, 6.5f), ink(0xFFFFFFFF, 0.62f).blur(3.4f))
    drawOval(oval(35f, 15f, 9f, 2.8f), ink(0xFFFFFFFF, 0.92f).blur(1.1f))
}

private fun Canvas.tongue() {
    val tongue = shape {
        moveTo(12f, 0f)
        cubicTo(10f, 40f, 2f, 90f, 8f, 124f)
        cubicTo(14f, 156f, 34f, 168f, 50f, 168f)
        cubicTo(66f, 168f, 86f, 156f, 92f, 124f)
        cubicTo(98f, 90f, 90f, 40f, 88f, 0f)
        close()
    }
    drawPath(tongue, ink(0xFF000000).down(0f, 168f, 0xFFB43A50, 0xFFE8677F, 0xFFF58A9C, 0xFFEE7C90))
    withClip(tongue) {
        drawPath(tongue, line(0xFFA82F48, 12f, 0.5f).blur(7f))
        drawPath(shape { moveTo(50f, 0f); cubicTo(48f, 50f, 52f, 90f, 50f, 132f) }, line(0xFF9E2C44, 5f, 0.75f).blur(2.6f))
        val random = Random(7)
        repeat(700) { drawCircle(random.nextFloat() * 100f, random.nextFloat() * 168f, 0.9f, ink(if (it % 3 == 0) 0xFFC24A62 else 0xFFFFB3C0, 0.35f)) }
        drawOval(oval(30f, 112f, 6f, 28f), ink(0xFFFFFFFF, 0.55f).blur(4.5f))
        drawOval(oval(68f, 138f, 5f, 12f), ink(0xFFFFFFFF, 0.42f).blur(3.5f))
        drawRect(0f, 0f, 100f, 20f, ink(0xFF000000).down(0f, 20f, 0x99350812, 0x00350812))
    }
}

private fun Canvas.kittenEar() {
    val ear = shape {
        moveTo(4f, 108f)
        cubicTo(8f, 70f, 20f, 28f, 38f, 9f)
        cubicTo(42f, 5f, 46f, 6f, 50f, 11f)
        cubicTo(72f, 34f, 90f, 72f, 97f, 108f)
        close()
    }
    val flow = { x: Float, y: Float -> -1.57f + (x - 48f) * 0.007f + (y - 60f) * 0.001f }
    drawPath(ear, ink(0xFF000000).down(6f, 108f, 0xFF2A2523, 0xFF57504C))
    fur(ear, 2500, 10f, 0.65f, 11, flow = flow) { _, y, r -> shade(0xFF231E1D, 0xFF7C746F, (y - 12f) / 105f, r, 0.25f) }
    val inner = shape {
        moveTo(20f, 108f)
        cubicTo(24f, 76f, 32f, 46f, 43f, 30f)
        cubicTo(58f, 48f, 72f, 78f, 78f, 108f)
        close()
    }
    drawPath(inner, ink(0xFF000000).down(26f, 108f, 0xFFD98C98, 0xFFF7B9C0).blur(2.4f))
    withClip(inner) { drawPath(inner, line(0xFF7D3B49, 9f, 0.5f).blur(6f)) }
    for ((x, tilt) in listOf(20f to -1.15f, 74f to -1.95f)) {
        fur(shape { addOval(oval(x, 88f, 9f, 26f), Path.Direction.CW) }, 150, 24f, 0.55f, x.toInt(), 0.8f, flow = { _, _ -> tilt }) { _, _, r -> shade(0xFFFFFFFF, 0xFFD9CFC9, r.nextFloat(), r, 0.05f) }
    }
}

private fun Canvas.pinkNose(light: Long, dark: Long) {
    val nose = shape {
        moveTo(50f, 10f)
        cubicTo(68f, 6f, 90f, 10f, 90f, 24f)
        cubicTo(90f, 42f, 66f, 54f, 56f, 65f)
        cubicTo(53f, 69f, 47f, 69f, 44f, 65f)
        cubicTo(34f, 54f, 10f, 42f, 10f, 24f)
        cubicTo(10f, 10f, 32f, 6f, 50f, 10f)
        close()
    }
    drawPath(nose.moved(0f, 3f), ink(0xFF5A1626, 0.35f).blur(4f))
    drawPath(nose, ink(0xFF000000).round(46f, 18f, 58f, light, light, dark))
    withClip(nose) {
        for (side in listOf(-1f, 1f)) drawOval(oval(50f + side * 21f, 37f, 9f, 5f), ink(0xFF8F2F49, 0.7f).blur(2.5f))
    }
    drawOval(oval(40f, 18f, 17f, 4.6f), ink(0xFFFFFFFF, 0.8f).blur(2.2f))
}

private fun Canvas.whiskers() {
    val starts = listOf(16f to 18f, 14f to 27f, 17f to 36f)
    val ends = listOf(94f to 4f, 98f to 25f, 92f to 46f)
    for (i in 0..2) {
        val (x0, y0) = starts[i]
        val (x1, y1) = ends[i]
        // Tapered: thick at the cheek, a hair at the tip.
        val whisker = shape {
            moveTo(x0, y0 - 0.62f)
            quadTo((x0 + x1) / 2, (y0 + y1) / 2 - 6f, x1, y1)
            quadTo((x0 + x1) / 2, (y0 + y1) / 2 - 4.9f, x0, y0 + 0.62f)
            close()
        }
        drawPath(whisker.moved(0.6f, 1.2f), ink(0xFF000000, 0.35f).blur(0.9f))
        drawPath(whisker, ink(0xFFFFFFFF, 0.96f))
        for (j in 0..1) drawCircle(x0 - 6f - j * 5f, y0 + j * 1.5f, 1f, ink(0xFF2A1C18, 0.6f))
    }
}

private fun Canvas.bunnyEar() {
    val ear = shape {
        moveTo(26f, 274f)
        cubicTo(10f, 210f, 4f, 120f, 22f, 52f)
        cubicTo(30f, 22f, 42f, 7f, 52f, 7f)
        cubicTo(64f, 7f, 78f, 26f, 86f, 58f)
        cubicTo(100f, 124f, 92f, 214f, 78f, 274f)
        close()
    }
    val flow = { x: Float, _: Float -> -1.57f + (x - 50f) * 0.009f }
    drawPath(ear, ink(0xFF000000).across(4f, 96f, 0xFFE4DAD3, 0xFFFFFDFA, 0xFFE6DDD7))
    fur(ear, 3000, 13f, 0.8f, 21, 0.7f, flow = flow) { x, _, r -> shade(0xFFFFFFFF, 0xFFCDBFB6, abs(x - 50f) / 60f + r.nextFloat() * 0.25f, r, 0.04f) }
    val inner = shape {
        moveTo(38f, 274f)
        cubicTo(26f, 210f, 22f, 128f, 34f, 74f)
        cubicTo(40f, 50f, 46f, 40f, 52f, 40f)
        cubicTo(60f, 40f, 68f, 56f, 73f, 80f)
        cubicTo(82f, 132f, 76f, 212f, 66f, 274f)
        close()
    }
    drawPath(inner, ink(0xFF000000).down(36f, 274f, 0xFFF7A9B8, 0xFFFBC6CE, 0xFFF0A0AF).blur(3.4f))
    withClip(inner) {
        drawPath(inner, line(0xFFC26A7E, 9f, 0.45f).blur(7f))
        drawPath(shape { moveTo(52f, 60f); cubicTo(48f, 130f, 52f, 200f, 52f, 274f) }, line(0xFFD98296, 3f, 0.4f).blur(3f))
    }
    fur(inner, 260, 15f, 0.5f, 22, 0.35f, flow = flow) { _, _, r -> shade(0xFFFFFFFF, 0xFFFFDCE2, r.nextFloat(), r, 0.03f) }
}

// Flowers and butterflies

private fun Canvas.petals(count: Int, reach: Float, width: Float, turn: Float, tip: Long, base: Long, edge: Long, notch: Float = 0f) {
    val petal = shape {
        moveTo(50f, 50f)
        cubicTo(50f - width, 50f - reach * 0.35f, 50f - width, 50f - reach * 0.95f, 50f - width * 0.18f, 50f - reach)
        quadTo(50f, 50f - reach + notch, 50f + width * 0.18f, 50f - reach)
        cubicTo(50f + width, 50f - reach * 0.95f, 50f + width, 50f - reach * 0.35f, 50f, 50f)
        close()
    }
    for (i in 0 until count) withRotation(turn + i * 360f / count, 50f, 50f) {
        drawPath(petal.moved(0f, 1f), ink(0xFF2A0A14, 0.32f).blur(2f))
        drawPath(petal, ink(0xFF000000).down(50f - reach, 50f, tip, tip, base))
        withClip(petal) {
            for (v in -2..2) drawPath(shape { moveTo(50f, 50f); quadTo(50f + v * width * 0.32f, 50f - reach * 0.5f, 50f + v * width * 0.3f, 50f - reach * 0.93f) }, line(edge, 0.5f, 0.35f))
            drawPath(petal, line(edge, 1.6f, 0.4f).blur(1f))
        }
    }
}

private fun Canvas.peony() {
    petals(8, 46f, 19f, 0f, 0xFFF7B7C8, 0xFFDB6F8F, 0xFFC25578, notch = 5f)
    petals(8, 37f, 16f, 22f, 0xFFFAC9D5, 0xFFE07E9B, 0xFFC9607F, notch = 4f)
    petals(7, 28f, 13f, 8f, 0xFFFDDCE3, 0xFFE58CA6, 0xFFD06C8B, notch = 3f)
    petals(6, 19f, 10f, 30f, 0xFFFFEBEE, 0xFFEB9CB2, 0xFFD57C98, notch = 2f)
    glow(50f, 50f, 12f, 12f, 0xFFB03A60, 0.6f)
    val random = Random(31)
    repeat(36) {
        val a = random.nextFloat() * 6.28f
        val r = random.nextFloat() * 7f
        drawCircle(50f + cos(a) * r, 50f + sin(a) * r, 1.1f, ink(if (it % 3 == 0) 0xFFFFF0B8 else 0xFFF2BC4E))
    }
}

private fun Canvas.rose() {
    petals(6, 46f, 24f, 10f, 0xFFF2654F, 0xFFA82A2C, 0xFF7F1B22, notch = 3f)
    petals(5, 37f, 21f, 40f, 0xFFF67A62, 0xFFB53033, 0xFF8A2027, notch = 2f)
    // The middle is a spiral of tightly wrapped petals.
    drawCircle(50f, 50f, 24f, ink(0xFF000000).round(46f, 44f, 26f, 0xFFF98C74, 0xFFD2453F, 0xFF9C2529))
    for (i in 0 until 13) {
        val r = 22f - i * 1.65f
        val from = i * 137f
        drawArc(oval(50f, 50f, r, r * 0.94f), from, 150f, false, line(0xFF7A161D, 1.5f, 0.55f).blur(0.6f))
        drawArc(oval(50f, 50.6f, r - 1.1f, r * 0.94f - 1.1f), from + 8f, 134f, false, line(0xFFFFB49F, 1.1f, 0.5f))
    }
    glow(50f, 51f, 5f, 5f, 0xFF5E0F16, 0.7f)
}

private fun Canvas.daisy() {
    petals(15, 46f, 7.4f, 0f, 0xFFFFFFFF, 0xFFD9DDEA, 0xFFB9BFD2)
    petals(13, 40f, 7f, 12f, 0xFFFFFFFF, 0xFFE6E8F1, 0xFFC4C9DA)
    drawCircle(50f, 51.5f, 13f, ink(0xFF000000, 0.3f).blur(2.5f))
    drawCircle(50f, 50f, 12.5f, ink(0xFF000000).round(46f, 45f, 15f, 0xFFFFE27A, 0xFFF7B52C, 0xFFC97A12))
    val random = Random(33)
    repeat(150) {
        val a = random.nextFloat() * 6.28f
        val r = 11.5f * random.nextFloat()
        drawCircle(50f + cos(a) * r, 50f + sin(a) * r, 0.75f, ink(if (it % 2 == 0) 0xFFFFEFA0 else 0xFFB96C0E, 0.7f))
    }
}

private fun Canvas.blossom() {
    petals(5, 45f, 21f, 0f, 0xFFFFF4F2, 0xFFF3A6B4, 0xFFDE8297, notch = 7f)
    glow(50f, 50f, 16f, 16f, 0xFFD6496E, 0.55f)
    for (i in 0 until 14) withRotation(i * 25.7f, 50f, 50f) {
        val r = if (i % 2 == 0) 19f else 14f
        drawLine(50f, 50f, 50f, 50f - r, line(0xFFF7C6CF, 0.7f))
        drawCircle(50f, 50f - r, 1.6f, ink(0xFFF4B63C))
    }
}

private fun Canvas.leaves() {
    for ((i, angle) in listOf(-140f, -35f, 65f, 165f).withIndex()) withRotation(angle, 50f, 50f) {
        val leaf = shape {
            moveTo(50f, 50f)
            cubicTo(34f, 36f, 36f, 14f, 50f, 1f)
            cubicTo(64f, 14f, 66f, 36f, 50f, 50f)
            close()
        }
        drawPath(leaf, ink(0xFF000000).across(36f, 64f, if (i % 2 == 0) 0xFF3F6B3A else 0xFF56814A, 0xFF8DB574, 0xFF36592F))
        withClip(leaf) {
            drawLine(50f, 50f, 50f, 3f, line(0xFFC9DDAE, 0.9f, 0.8f))
            for (v in 1..6) for (side in listOf(-1f, 1f)) drawLine(50f, 50f - v * 6.5f, 50f + side * 13f, 42f - v * 6.5f, line(0xFFC9DDAE, 0.5f, 0.5f))
        }
    }
}

/** The right-hand wings of a butterfly, with half its body on the left edge. */
private fun Canvas.wing(dark: Long, main: Long, light: Long) {
    val upper = shape {
        moveTo(3f, 60f)
        cubicTo(16f, 26f, 48f, 3f, 82f, 5f)
        cubicTo(98f, 7f, 97f, 32f, 86f, 48f)
        cubicTo(72f, 66f, 36f, 70f, 3f, 64f)
        close()
    }
    val lower = shape {
        moveTo(3f, 62f)
        cubicTo(34f, 64f, 68f, 66f, 74f, 84f)
        cubicTo(78f, 100f, 62f, 118f, 46f, 117f)
        cubicTo(28f, 115f, 10f, 92f, 3f, 68f)
        close()
    }
    for ((n, wing) in listOf(lower, upper).withIndex()) {
        drawPath(wing, ink(0xFF000000).round(8f, 62f, 92f, light, main, main, dark))
        withClip(wing) {
            for (v in 0..6) {
                val a = if (n == 1) -1.15f + v * 0.2f else 0.15f + v * 0.2f
                drawPath(shape { moveTo(4f, 63f); quadTo(4f + cos(a) * 50f, 63f + sin(a) * 50f - 5f, 4f + cos(a) * 112f, 63f + sin(a) * 104f) }, line(0xFF0A0A16, 1.1f, 0.75f))
            }
            glow(30f, if (n == 1) 44f else 82f, 26f, 14f, 0xFFFFFFFF, 0.38f)
            drawPath(wing, line(0xFF07070F, 13f, 0.92f).blur(1.6f))
        }
        val measure = android.graphics.PathMeasure(wing, false)
        val at = FloatArray(2)
        for (i in 0 until 26) {
            measure.getPosTan(measure.length * (0.2f + i * 0.024f), at, null)
            drawCircle(at[0] + (28f - at[0]) * 0.055f, at[1] + (62f - at[1]) * 0.055f, 1.15f, ink(0xFFFFFFFF, 0.9f))
        }
    }
    drawOval(oval(1.5f, 62f, 3.6f, 22f), ink(0xFF000000).down(40f, 84f, 0xFF3A2E2A, 0xFF120D0C))
    drawPath(shape { moveTo(2f, 42f); cubicTo(5f, 30f, 10f, 22f, 17f, 19f) }, line(0xFF120D0C, 0.9f))
    drawCircle(17f, 19f, 1.5f, ink(0xFF120D0C))
}

// Things to wear

private fun Canvas.heartGlasses() {
    for (side in listOf(-1f, 1f)) {
        val x = 50f + side * 25.5f
        val lens = heart(x, 22.5f, 19f)
        drawPath(lens.moved(0f, 1.4f), line(0xFF3A0A1C, 3.4f, 0.4f).blur(1.8f))
        drawPath(lens, ink(0xFF000000).down(3f, 42f, 0xD9F0226E, 0xB8FF6A9E, 0x80FFB3CC))
        withClip(lens) {
            drawPath(shape { moveTo(x - 17f, 24f); lineTo(x - 3f, 2f); lineTo(x + 3f, 2f); lineTo(x - 13f, 32f); close() }, ink(0xFFFFFFFF, 0.34f).blur(0.5f))
            drawPath(shape { moveTo(x - 7f, 34f); lineTo(x + 9f, 4f); lineTo(x + 11f, 4f); lineTo(x - 5f, 37f); close() }, ink(0xFFFFFFFF, 0.24f).blur(0.4f))
        }
        drawPath(lens, line(0xFFD81E5E, 3f))
        drawPath(lens.moved(-0.25f, -0.45f), line(0xFFFF7FAE, 1.3f))
        drawPath(lens.moved(-0.4f, -0.7f), line(0xFFFFFFFF, 0.45f, 0.75f))
        drawRoundRect(minOf(50f + side * 43f, 50f + side * 49.5f), 11f, maxOf(50f + side * 43f, 50f + side * 49.5f), 15.5f, 2f, 2f, ink(0xFFD81E5E))
    }
    val bridge = shape { moveTo(43f, 17f); quadTo(50f, 11f, 57f, 17f) }
    drawPath(bridge, line(0xFFD81E5E, 3.2f))
    drawPath(bridge.moved(0f, -0.6f), line(0xFFFF9BBF, 1f))
}

private fun Canvas.aviators() {
    for (side in listOf(-1f, 1f)) withSave {
        if (side < 0) scale(-1f, 1f, 50f, 0f)
        val lens = shape {
            moveTo(56f, 9f)
            cubicTo(68f, 5f, 86f, 4f, 93f, 8f)
            cubicTo(99f, 13f, 96f, 27f, 89f, 34f)
            cubicTo(82f, 40.5f, 70f, 40.5f, 63f, 34f)
            cubicTo(56f, 27f, 52f, 13f, 56f, 9f)
            close()
        }
        drawPath(lens.moved(0f, 1.2f), line(0xFF1A1208, 2.4f, 0.4f).blur(1.6f))
        drawPath(lens, ink(0xFF000000).down(5f, 40f, 0xF2191A20, 0xD9393642, 0x99806A5E))
        withClip(lens) {
            // Horizon reflected in the glass.
            drawRect(50f, 5f, 100f, 21f, ink(0xFF000000).down(5f, 21f, 0x666FA8D8, 0x1AC9DDF0))
            drawPath(shape { moveTo(60f, 36f); lineTo(76f, 4f); lineTo(82f, 4f); lineTo(66f, 40f); close() }, ink(0xFFFFFFFF, 0.2f).blur(0.6f))
            drawPath(shape { moveTo(69f, 40f); lineTo(86f, 4f); lineTo(88f, 4f); lineTo(72f, 41f); close() }, ink(0xFFFFFFFF, 0.14f).blur(0.4f))
        }
        drawPath(lens, line(0xFF8E6A24, 1.6f))
        drawPath(lens.moved(-0.15f, -0.2f), line(0xFFF0CF7E, 0.95f))
        drawPath(lens.moved(-0.25f, -0.4f), line(0xFFFFF6D8, 0.3f, 0.9f))
    }
    for ((y, bow) in listOf(6.6f to 0.6f, 14f to 3f)) {
        val bar = shape { moveTo(if (bow > 1f) 45.5f else 42f, y + bow * 0.4f); quadTo(50f, y - bow, if (bow > 1f) 54.5f else 58f, y + bow * 0.4f) }
        drawPath(bar, line(0xFF8E6A24, 1.8f))
        drawPath(bar.moved(0f, -0.25f), line(0xFFF7DC94, 0.9f))
    }
}

private fun Canvas.arm(light: Long, dark: Long) {
    drawRoundRect(0f, 3f, 100f, 10f, 3f, 3f, ink(0xFF000000).down(3f, 10f, light, dark))
    // The far end disappears into the hair over the ear.
    val fade = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    drawRect(62f, 0f, 101f, 14f, fade.across(62f, 98f, 0xFF000000, 0x00000000))
}

private fun Canvas.halo() {
    drawCircle(50f, 50f, 40f, line(0xFFB9770E, 9f))
    drawCircle(50f, 50f, 40f, line(0xFFFFC94A, 7f))
    drawCircle(50f, 50f, 41f, line(0xFFFFE9A8, 3.4f).blur(1f))
    drawCircle(50f, 50f, 41.4f, line(0xFFFFFFFF, 1.2f))
    drawCircle(50f, 50f, 37.4f, line(0xFF8F5806, 1f, 0.7f).blur(0.7f))
}

private fun Canvas.haloGlow() {
    // Drawn as added light, so black is nothing.
    for ((width, alpha) in listOf(26f to 0.10f, 16f to 0.16f, 8f to 0.26f)) drawCircle(50f, 50f, 29f, line(0xFFFFC765, width, alpha).blur(width * 0.55f))
}

private fun Canvas.horn() {
    val horn = shape {
        moveTo(12f, 154f)
        cubicTo(14f, 104f, 26f, 58f, 6f, 6f)
        cubicTo(48f, 28f, 88f, 84f, 92f, 154f)
        quadTo(52f, 164f, 12f, 154f)
        close()
    }
    drawPath(horn, ink(0xFF000000).across(6f, 92f, 0xFF5A0610, 0xFFE0263A, 0xFF9C0F20, 0xFF3A0309))
    withClip(horn) {
        for (i in 0..9) {
            val y = 40f + i * 12.5f
            drawPath(shape { moveTo(0f, y + 6f); quadTo(48f, y - 10f, 100f, y + 10f) }, line(0xFF2A0206, 2.6f, 0.5f).blur(1.4f))
            drawPath(shape { moveTo(0f, y + 9f); quadTo(48f, y - 7f, 100f, y + 13f) }, line(0xFFFF7C82, 1.4f, 0.4f).blur(1f))
        }
        drawPath(shape { moveTo(18f, 22f); cubicTo(38f, 60f, 38f, 110f, 34f, 150f) }, line(0xFFFFC4C4, 5f, 0.6f).blur(3.4f))
        drawRect(0f, 124f, 100f, 157f, ink(0xFF000000).down(124f, 157f, 0x00200205, 0xCC200205))
    }
}

/** Unrolled: the strip goes once around the head, with the front in the middle. */
private fun Canvas.crown() {
    val points = 10
    val step = 100f / points
    val h = 12.96f
    val edge = shape {
        moveTo(0f, h)
        for (i in 0 until points) {
            val x = i * step
            lineTo(x, 7.4f)
            quadTo(x + step * 0.30f, 7.0f, x + step * 0.5f, 1.7f)
            quadTo(x + step * 0.70f, 7.0f, x + step, 7.4f)
        }
        lineTo(100f, h)
        close()
    }
    drawPath(edge, ink(0xFF000000).down(1f, h, 0xFFFFF0B0, 0xFFF2C24B, 0xFFC68A1E, 0xFFF5CF63))
    withClip(edge) {
        // Brushed metal.
        val random = Random(41)
        repeat(900) { val x = random.nextFloat() * 100f; drawLine(x, 0f, x + 0.1f, h, line(if (it % 2 == 0) 0xFFFFF6CE else 0xFF9A6410, 0.12f, 0.16f)) }
        drawPath(edge, line(0xFF9A6410, 0.7f, 0.7f))
        drawPath(edge.moved(0.07f, 0.14f), line(0xFFFFFBE2, 0.22f, 0.9f))
        for ((y, w) in listOf(8.3f to 0.34f, 12.5f to 0.5f)) {
            drawLine(0f, y + 0.12f, 100f, y + 0.12f, line(0xFF7D4F0A, w))
            drawLine(0f, y, 100f, y, line(0xFFFFEFB4, w * 0.6f))
        }
        for (i in 0 until 100) drawCircle(i + 0.5f, 11.75f, 0.27f, ink(0xFF000000).round(i + 0.4f, 11.6f, 0.35f, 0xFFFFFFFF, 0xFFD8D8E4, 0xFF8A8AA0))
    }
    val gems = listOf(0xFFC8102E, 0xFF1552C9, 0xFF0E8A4F)
    for (i in 0 until points) {
        val x = (i + 0.5f) * step
        gem(x, 10.05f, 1.15f, 1.0f, gems[i % 3])
        gem(i * step, 10.05f, 0.55f, 0.55f, 0xFFE8EEFF)
        if (i == 0) gem(100f, 10.05f, 0.55f, 0.55f, 0xFFE8EEFF)
        gem(x, 5.6f, 0.62f, 0.8f, gems[(i + 1) % 3])
        drawCircle(x, 1.55f, 0.85f, ink(0xFF000000).round(x - 0.25f, 1.25f, 1.1f, 0xFFFFFFFF, 0xFFE9E6F0, 0xFF9C98B0))
    }
}

private fun Canvas.gem(x: Float, y: Float, rx: Float, ry: Float, color: Long) {
    drawOval(oval(x, y, rx * 1.24f, ry * 1.24f), ink(0xFF7D4F0A))
    drawOval(oval(x, y, rx * 1.13f, ry * 1.13f), ink(0xFFFFE79A))
    drawOval(oval(x, y, rx, ry), ink(color))
    drawOval(oval(x, y, rx, ry), ink(0xFF000000).down(y - ry, y + ry, 0x99000000, 0x11000000, 0x66FFFFFF))
    drawOval(oval(x - rx * 0.28f, y - ry * 0.38f, rx * 0.38f, ry * 0.24f), ink(0xFFFFFFFF, 0.92f))
}

private fun Canvas.glossyHeart() {
    val body = heart(50f, 50f, 42f)
    drawPath(body, ink(0xFF000000).round(40f, 34f, 70f, 0xFFFF7D9C, 0xFFF0244F, 0xFF9E0A30))
    withClip(body) {
        drawPath(body, line(0xFF7A0322, 10f, 0.45f).blur(6f))
        drawPath(shape { moveTo(18f, 40f); cubicTo(16f, 22f, 32f, 16f, 40f, 24f) }, line(0xFFFFFFFF, 7f, 0.85f).blur(2.4f))
        drawOval(oval(72f, 28f, 7f, 4f), ink(0xFFFFFFFF, 0.6f).blur(2f))
        drawPath(shape { moveTo(60f, 80f); quadTo(82f, 64f, 88f, 42f) }, line(0xFFFF9DB4, 4f, 0.6f).blur(3f))
    }
}

// Make-up. Drawn straight onto the face plane, in its own centimetres.

private class Painter(val canvas: Canvas, val mesh: FaceMesh) {
    fun x(i: Int) = mesh.x(i)
    fun y(i: Int) = -mesh.y(i)

    fun through(points: IntArray, close: Boolean = false) = shape {
        // A smooth curve through the points, by way of the middles between them.
        val n = points.size
        fun px(i: Int) = x(points[(i + n) % n])
        fun py(i: Int) = y(points[(i + n) % n])
        if (close) {
            moveTo((px(0) + px(-1)) / 2, (py(0) + py(-1)) / 2)
            for (i in 0 until n) quadTo(px(i), py(i), (px(i) + px(i + 1)) / 2, (py(i) + py(i + 1)) / 2)
            close()
        } else {
            moveTo(px(0), py(0))
            for (i in 1 until n - 1) quadTo(px(i), py(i), (px(i) + px(i + 1)) / 2, (py(i) + py(i + 1)) / 2)
            lineTo(px(n - 1), py(n - 1))
        }
    }
}

private fun Canvas.face(mesh: FaceMesh, paint: Painter.() -> Unit) {
    val unit = 100f / (FaceMesh.HALF_WIDTH * 2f)
    scale(unit, unit)
    translate(FaceMesh.HALF_WIDTH, FaceMesh.TOP)
    Painter(this, mesh).paint()
    // The edge of the tracked face must fade out, or it would show as a line on the forehead.
    val fade = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    withSave {
        scale(1f, 1.24f, 0f, 0.4f)
        drawRect(-9f, -20f, 9f, 20f, fade.round(0f, 0.4f, 7.7f, 0xFF000000, 0xFF000000, 0xFF000000, 0xFF000000, 0xFF000000, 0x00000000))
    }
}

private val LID = arrayOf(intArrayOf(133, 173, 157, 158, 159, 160, 161, 246, 33), intArrayOf(362, 398, 384, 385, 386, 387, 388, 466, 263))
private val LOWER_LID = arrayOf(intArrayOf(133, 155, 154, 153, 145, 144, 163, 7, 33), intArrayOf(362, 382, 381, 380, 374, 373, 390, 249, 263))
private val LIPS = intArrayOf(61, 185, 40, 39, 37, 0, 267, 269, 270, 409, 291, 375, 321, 405, 314, 17, 84, 181, 91, 146)
private val MOUTH = intArrayOf(78, 191, 80, 81, 82, 13, 312, 311, 310, 415, 308, 324, 318, 402, 317, 14, 87, 178, 88, 95)

private fun Painter.blush(color: Long, alpha: Float) {
    for (side in listOf(-1f, 1f)) canvas.withRotation(side * -24f, side * 4.5f, 0.4f) { glow(side * 4.5f, 0.4f, 2.9f, 1.9f, color, alpha) }
    canvas.glow(0f, 0.1f, 1.3f, 0.9f, color, alpha * 0.4f)
}

private fun Painter.gloss(color: Long, alpha: Float) {
    val lips = through(LIPS, close = true)
    canvas.drawPath(lips, ink(color, alpha).blur(0.16f))
    canvas.drawPath(shape { moveTo(-0.9f, y(17) - 0.55f); quadTo(0f, y(17) - 0.36f, 0.9f, y(17) - 0.55f) }, line(0xFFFFFFFF, 0.2f, alpha * 0.8f).blur(0.13f))
    canvas.drawPath(through(MOUTH, close = true), Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) })
}

private fun Painter.liner(wing: Float, thick: Float) {
    for ((n, lid) in LID.withIndex()) {
        val side = if (n == 0) -1f else 1f
        val outer = lid.last()
        val curve = through(lid)
        canvas.drawPath(curve, line(0xFF120A0C, thick, 0.92f).blur(0.04f))
        val tipX = x(outer) + side * wing
        val tipY = y(outer) - wing * 0.52f
        canvas.drawPath(
            shape {
                moveTo(x(lid[5]), y(lid[5]) - thick * 0.3f)
                quadTo(x(outer) + side * 0.1f, y(outer) - thick * 1.6f, tipX, tipY)
                quadTo(x(outer) + side * 0.3f, y(outer) + thick * 0.2f, x(outer) - side * 0.1f, y(outer) + thick * 0.4f)
                close()
            },
            ink(0xFF120A0C, 0.92f).blur(0.04f),
        )
    }
}

private fun Painter.lashes(length: Float) {
    val random = Random(71)
    for ((n, lid) in LID.withIndex()) {
        val side = if (n == 0) -1f else 1f
        val curve = through(lid)
        // A soft dark root line ties the lashes together.
        canvas.drawPath(curve, line(0xFF140B0C, 0.13f, 0.6f).blur(0.05f))
        val measure = android.graphics.PathMeasure(curve, false)
        val at = FloatArray(2)
        val count = 30
        for (i in 0 until count) {
            val t = 0.14f + i / (count - 1f) * 0.86f
            measure.getPosTan(measure.length * t, at, null)
            // Lashes grow in little clusters: every third is long, the ones around it fill in.
            val long = if (i % 3 == 0) 1f else 0.62f
            val reach = length * (0.30f + 0.70f * t * t) * long * (0.9f + random.nextFloat() * 0.2f)
            val lean = side * (0.12f + (t - 0.3f) * 1.25f) + (random.nextFloat() - 0.5f) * 0.12f
            canvas.drawPath(
                shape {
                    moveTo(at[0] - 0.026f, at[1] + 0.03f)
                    quadTo(at[0] + lean * reach * 0.62f, at[1] - reach * 0.34f, at[0] + lean * reach, at[1] - reach * (0.92f - 0.30f * t))
                    quadTo(at[0] + lean * reach * 0.62f + 0.045f, at[1] - reach * 0.26f, at[0] + 0.026f, at[1] + 0.03f)
                    close()
                },
                ink(0xFF0D0708, 0.9f),
            )
        }
    }
}

private fun Painter.smoke(color: Long, alpha: Float) {
    for (n in 0..1) {
        val side = if (n == 0) -1f else 1f
        canvas.glow(side * 3.5f, -3.5f, 2.5f, 1.35f, color, alpha)
        canvas.drawPath(through(LOWER_LID[n]).moved(0f, 0.16f), line(color, 0.42f, alpha * 0.8f).blur(0.2f))
    }
}

private fun Painter.shimmer() {
    blush(0xFFF58B9B, 0.26f)
    gloss(0xFFDB6A80, 0.28f)
    val random = Random(51)
    for (side in listOf(-1f, 1f)) {
        canvas.glow(side * 4.9f, -1.0f, 1.9f, 0.8f, 0xFFFFF1DC, 0.42f)
        repeat(46) {
            val a = random.nextFloat() * 6.28f
            val r = kotlin.math.sqrt(random.nextFloat())
            val px = side * 4.8f + cos(a) * r * 2.3f
            val py = -0.9f + sin(a) * r * 1.1f
            canvas.drawCircle(px, py, 0.035f + random.nextFloat() * 0.06f, ink(listOf(0xFFFFFFFF, 0xFFFFE3A6, 0xFFFFC7DA)[it % 3], 0.85f))
        }
        repeat(4) { canvas.sparkle(side * (3.6f + random.nextFloat() * 2.4f), -1.7f + random.nextFloat() * 1.6f, 0.26f + random.nextFloat() * 0.16f) }
    }
    canvas.glow(0f, -1.6f, 0.42f, 2.2f, 0xFFFFF6E8, 0.28f)
}

private fun Painter.glassesShade() {
    // Soft shadow where the frame would sit.
    for (side in listOf(-1f, 1f)) {
        canvas.drawOval(oval(side * 3.7f, -1.7f, 3.4f, 2.7f), ink(0xFF2A1410, 0.20f).blur(0.8f))
        canvas.drawOval(oval(side * 1.2f, -1.6f, 0.5f, 0.9f), ink(0xFF2A1410, 0.24f).blur(0.35f))
    }
    gloss(0xFFC94A64, 0.2f)
}

private fun Painter.heartCheeks() {
    for (side in listOf(-1f, 1f)) {
        canvas.glow(side * 4.5f, 0.4f, 2.6f, 1.9f, 0xFFF0567C, 0.30f)
        canvas.withRotation(side * 10f, side * 4.4f, 0.4f) { drawPath(heart(side * 4.4f, 0.4f, 0.85f), ink(0xFFE8325E, 0.72f).blur(0.07f)) }
        canvas.drawPath(heart(side * 5.9f, -0.9f, 0.36f), ink(0xFFE8325E, 0.62f).blur(0.04f))
    }
    gloss(0xFFD63A5E, 0.42f)
    lashes(0.65f)
}

private fun Painter.freckles() {
    blush(0xFFE0745C, 0.34f)
    val random = Random(61)
    repeat(210) {
        // Thickest over the nose and cheeks, thinning outwards.
        val px = (random.nextFloat() + random.nextFloat() - 1f) * 6.4f
        val py = -0.6f + (random.nextFloat() + random.nextFloat() - 1f) * 2.5f + abs(px) * 0.05f
        if (py < -1.7f && abs(px) > 1.1f) return@repeat
        val r = 0.045f + random.nextFloat() * random.nextFloat() * 0.13f
        canvas.drawOval(oval(px, py, r * 1.15f, r), ink(if (it % 3 == 0) 0xFF8A4B2C else 0xFFA6623E, 0.42f + random.nextFloat() * 0.34f).blur(0.035f))
    }
    canvas.glow(0f, 0.5f, 0.55f, 0.45f, 0xFFFFFFFF, 0.24f)
    gloss(0xFFC95A5A, 0.24f)
}

private fun Painter.glam() {
    // Contour, colour, then light on top.
    for (side in listOf(-1f, 1f)) {
        canvas.withRotation(side * -32f, side * 5.2f, 2.0f) { glow(side * 5.2f, 2.0f, 2.7f, 0.85f, 0xFF7A4530, 0.26f) }
        canvas.withRotation(side * -26f, side * 5.0f, -0.9f) { glow(side * 5.0f, -0.9f, 2.0f, 0.62f, 0xFFFFF0DA, 0.50f) }
    }
    blush(0xFFE8687A, 0.26f)
    smoke(0xFF7D3F45, 0.42f)
    for (side in listOf(-1f, 1f)) canvas.glow(side * 3.1f, -3.25f, 1.0f, 0.42f, 0xFFFFD9B0, 0.5f)
    canvas.glow(0f, -1.6f, 0.34f, 2.4f, 0xFFFFF6E8, 0.34f)
    liner(wing = 1.15f, thick = 0.2f)
    lashes(0.95f)
    gloss(0xFFB3122F, 0.74f)
}

private fun Painter.doll() {
    blush(0xFFFF6F8E, 0.46f)
    for (side in listOf(-1f, 1f)) canvas.glow(side * 3.4f, -3.4f, 2.0f, 0.9f, 0xFFF2A0B8, 0.42f)
    lashes(1.0f)
    for (lid in LOWER_LID) canvas.drawPath(through(lid).moved(0f, 0.1f), line(0xFFFFFFFF, 0.14f, 0.5f).blur(0.07f))
    gloss(0xFFE0436B, 0.55f)
    canvas.glow(0f, 0.4f, 0.4f, 0.32f, 0xFFFFFFFF, 0.5f)
}

private val BROWS = arrayOf(intArrayOf(70, 63, 105, 66, 107, 55, 65, 52, 53, 46), intArrayOf(300, 293, 334, 296, 336, 285, 295, 282, 283, 276))

private fun Painter.skin() {
    canvas.drawRect(-9f, -10f, 9f, 11f, ink(0xFFFFFFFF))
    val erase = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
    fun gap(path: Path, soft: Float, grow: Float = 0f) {
        canvas.drawPath(path, ink(0xFFFFFFFF).blur(soft).apply { xfermode = erase })
        if (grow > 0f) canvas.drawPath(path, line(0xFFFFFFFF, grow).blur(soft).apply { xfermode = erase })
    }
    for (n in 0..1) {
        gap(through(LID[n] + LOWER_LID[n].reversedArray(), close = true), 0.15f, 0.5f)
        gap(through(BROWS[n], close = true), 0.2f, 0.3f)
    }
    gap(through(LIPS, close = true), 0.15f, 0.2f)
}
