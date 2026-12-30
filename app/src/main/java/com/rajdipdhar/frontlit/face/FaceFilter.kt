package com.rajdipdhar.frontlit.face

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.rajdipdhar.frontlit.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Where a prop is this instant, in centimetres and degrees; see [FaceMesh] for the axes. */
class Pose {
    var x = 0f
    var y = 0f
    var z = 0f
    var yaw = 0f
    var pitch = 0f
    var roll = 0f

    /** Turns the card around its own upright, like a page; applied before everything else. */
    var fold = 0f
    var scaleX = 1f
    var scaleY = 1f
    var alpha = 1f
}

sealed interface Prop {
    val art: Art
}

/**
 * A flat piece of art standing in space. It turns around ([pivotX], [pivotY]) of itself, where 0, 0 is
 * the middle and 1, 1 the top right corner.
 */
class Card(
    override val art: Art,
    val x: Float, val y: Float, val z: Float, val width: Float, val height: Float,
    val yaw: Float = 0f, val pitch: Float = 0f, val roll: Float = 0f,
    val pivotX: Float = 0f, val pivotY: Float = 0f,
    val flip: Boolean = false,
    /** Adds light instead of covering, for things that glow. */
    val glows: Boolean = false,
    /** Landmark this must line up with. Faces differ, and a nose has to sit on the nose. */
    val anchor: Int = -1,
    /** Given the pose, seconds passed, and how open the mouth is. */
    val move: (Pose.(time: Float, mouth: Float) -> Unit)? = null,
) : Prop

/** Art wrapped all the way around the head. */
class Ring(
    override val art: Art, val radiusX: Float, val radiusZ: Float, val z: Float,
    val bottom: Float, val top: Float, val pitch: Float = 0f, val flare: Float = 1f,
) : Prop

/** Swells the picture around a landmark; [strength] of 0.3 makes it about a third larger. */
class Bulge(val landmarks: IntArray, val radius: Float, val strength: Float)

class FaceFilter(
    val id: String,
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
    val props: List<Prop> = emptyList(),
    /** Painted onto the skin, and moves with it. */
    val makeup: Art? = null,
    /** 0..1; evens out skin while keeping its texture. */
    val softness: Float = 0f,
    val bulges: List<Bulge> = emptyList(),
)

object FaceFilters {
    private const val TIP = 4
    private const val LIPS = 13
    private const val BRIDGE = 168
    private val leftEye = intArrayOf(33, 133, 159, 145)
    private val rightEye = intArrayOf(263, 362, 386, 374)

    /** The same prop on both sides of the head. */
    private fun pair(make: (side: Float) -> Prop) = listOf(make(-1f), make(1f))

    private fun ears(art: Art, x: Float, y: Float, z: Float, w: Float, h: Float, roll: Float, yaw: Float = 12f, sway: Float) = pair { side ->
        Card(art, side * x, y, z, w, h, yaw = side * yaw, roll = -side * roll, pivotY = -1f, flip = side > 0) { t, _ ->
            // Ears twitch now and then instead of rocking all the time.
            val beat = (t * 0.45f + if (side > 0) 0.12f else 0f) % 1f
            this.roll += side * sway * (sin(t * 1.7f) * 0.25f + if (beat < 0.16f) sin(beat / 0.16f * PI.toFloat() * 2f) else 0f)
        }
    }

    private val blooms: List<Prop> = buildList {
        val kinds = listOf(Art.Peony, Art.Daisy, Art.Rose, Art.Blossom)
        for (layer in 0..1) for (i in -9..9) {
            val angle = i * 14f + layer * 7f
            val radians = Math.toRadians(angle.toDouble()).toFloat()
            val size = if (layer == 0) 4.4f - abs(i) * 0.08f else 2.7f
            val art = if (layer == 0) kinds[(i + 9) % 4] else if (i % 2 == 0) Art.Daisy else Art.Blossom
            val lift = 9.4f + cos(radians) * 0.9f + if (layer == 0) 0f else if (i % 2 == 0) 1.7f else -1.3f
            add(Card(Art.Leaves, sin(radians) * 8.3f, lift, cos(radians) * 7.4f - 2.6f, size * 1.35f, size * 1.35f, yaw = angle * 0.8f, roll = i * 47f))
            add(Card(art, sin(radians) * 8.7f, lift, cos(radians) * 8.0f - 2.6f + layer * 0.4f, size, size, yaw = angle * 0.8f, pitch = -8f, roll = i * 33f + layer * 60f))
        }
    }

    private fun butterfly(art: Art, x: Float, y: Float, z: Float, size: Float, yaw: Float, roll: Float, phase: Float) = pair { side ->
        Card(art, x, y, z, size, size * 1.25f, yaw = yaw, roll = roll, pivotX = -side, flip = side < 0) { t, _ ->
            // Slow opening and closing with a quick flutter every few seconds.
            val cycle = (t + phase) % 4f
            val flap = if (cycle < 0.9f) abs(sin(cycle * 17f)) * 62f else 18f + 14f * sin((t + phase) * 2.2f)
            fold = side * -flap
        }
    }

    private fun orbit(count: Int) = (0 until count).map { i ->
        Card(Art.Heart, 0f, 0f, 0f, 3f, 3f) { t, _ ->
            val a = (t * 0.8f + i * 2f * PI.toFloat() / count)
            x = sin(a) * 10.6f
            z = cos(a) * 10f - 3f
            y = 9.2f + sin(a * 2f + i) * 1.1f
            val beat = 1f + 0.12f * sin(t * 6f + i * 1.7f)
            scaleX = beat * if (i % 2 == 0) 1f else 0.72f
            scaleY = scaleX
            roll = sin(t * 1.5f + i) * 14f
        }
    }

    val all: List<FaceFilter> = listOf(
        FaceFilter(
            "puppy", R.string.face_puppy, R.drawable.face_puppy,
            ears(Art.PuppyEar, 5.7f, 7.4f, 0.6f, 7.6f, 8.6f, roll = 20f, sway = 7f) + listOf(
                Card(Art.PuppyMuzzle, 0f, -2.1f, 6.9f, 8.4f, 5.4f, anchor = TIP),
                Card(Art.PuppyNose, 0f, -0.7f, 7.7f, 4.3f, 3.2f, anchor = TIP),
                Card(Art.Tongue, 0f, -4.4f, 6.1f, 3.6f, 6.2f, pivotY = 1f, anchor = LIPS) { t, mouth ->
                    val out = ((mouth - 0.045f) / 0.10f).coerceIn(0f, 1f)
                    y -= mouth * 15f
                    scaleY = out
                    scaleX = 0.7f + 0.3f * out
                    alpha = (out * 4f).coerceAtMost(1f)
                    roll = sin(t * 5f) * 3f * out
                },
            ),
            makeup = Art.WarmBlush, softness = 0.35f,
        ),
        FaceFilter(
            "kitten", R.string.face_kitten, R.drawable.face_kitten,
            ears(Art.KittenEar, 5.1f, 8.2f, 0.4f, 6.2f, 6.8f, roll = 16f, sway = 8f) +
                Card(Art.KittenNose, 0f, -0.7f, 7.65f, 2.6f, 2.0f, anchor = TIP) +
                pair { side ->
                    Card(Art.Whiskers, side * 2.7f, -2.0f, 6.1f, 8.4f, 4.6f, yaw = side * 34f, pivotX = -side, flip = side < 0, anchor = TIP) { t, _ ->
                        roll = side * sin(t * 2.3f) * 1.6f
                    }
                },
            makeup = Art.CatEyes, softness = 0.4f,
        ),
        FaceFilter(
            "bunny", R.string.face_bunny, R.drawable.face_bunny,
            ears(Art.BunnyEar, 3.6f, 8.8f, -0.8f, 4.7f, 13f, roll = 9f, yaw = 6f, sway = 5f) + Card(Art.BunnyNose, 0f, -0.7f, 7.65f, 2.7f, 2.1f, anchor = TIP),
            makeup = Art.PinkBlush, softness = 0.4f,
        ),
        FaceFilter("blooms", R.string.face_blooms, R.drawable.face_blooms, blooms, makeup = Art.PinkBlush, softness = 0.3f),
        FaceFilter(
            "flutter", R.string.face_flutter, R.drawable.face_flutter,
            butterfly(Art.BlueWing, -5.6f, 8.8f, 3.4f, 3.7f, -18f, 24f, 0f) +
                butterfly(Art.BlueWing, 0.6f, 10.6f, 3.6f, 2.7f, 4f, -14f, 1.3f) +
                butterfly(Art.LilacWing, 6.0f, 8.4f, 2.8f, 3.3f, 26f, -28f, 2.5f) +
                butterfly(Art.LilacWing, 5.5f, -0.4f, 4.6f, 1.7f, 30f, 18f, 3.2f) +
                butterfly(Art.BlueWing, -7.6f, 4.2f, 0.4f, 2.1f, -42f, 34f, 0.7f),
            makeup = Art.Shimmer, softness = 0.35f,
        ),
        FaceFilter("sweet", R.string.face_sweet, R.drawable.face_sweet, glasses(Art.HeartGlasses, Art.PinkArm, 15.6f, 6.9f), makeup = Art.GlassesShade, softness = 0.2f),
        FaceFilter("aviator", R.string.face_aviator, R.drawable.face_aviator, glasses(Art.Aviators, Art.GoldArm, 15.4f, 6.4f), makeup = Art.GlassesShade),
        FaceFilter(
            "angel", R.string.face_angel, R.drawable.face_angel,
            listOf(
                Card(Art.HaloGlow, 0f, 14.6f, -2f, 21f, 21f, pitch = -74f, glows = true) { t, _ ->
                    y += sin(t * 1.6f) * 0.35f
                    alpha = 0.8f + 0.2f * sin(t * 2.1f)
                },
                Card(Art.Halo, 0f, 14.6f, -2f, 15f, 15f, pitch = -74f) { t, _ -> y += sin(t * 1.6f) * 0.35f },
            ),
            makeup = Art.Shimmer, softness = 0.55f,
        ),
        FaceFilter(
            "devil", R.string.face_devil, R.drawable.face_devil,
            pair { side -> Card(Art.Horn, side * 4.6f, 7.7f, 1.6f, 4.2f, 6.6f, yaw = side * 14f, roll = -side * 10f, pivotY = -1f, flip = side > 0) },
            makeup = Art.DevilEyes,
        ),
        FaceFilter(
            "royal", R.string.face_royal, R.drawable.face_royal,
            listOf(Ring(Art.Crown, 8.5f, 8.7f, -3.2f, 8.0f, 15.0f, pitch = -8f, flare = 1.12f)),
            makeup = Art.Shimmer, softness = 0.2f,
        ),
        FaceFilter("smitten", R.string.face_smitten, R.drawable.face_smitten, orbit(7), makeup = Art.HeartCheeks, softness = 0.4f),
        FaceFilter("freckles", R.string.face_freckles, R.drawable.face_freckles, makeup = Art.Freckles, softness = 0.15f),
        FaceFilter("glam", R.string.face_glam, R.drawable.face_glam, makeup = Art.Glam, softness = 0.6f),
        FaceFilter(
            "doll", R.string.face_doll, R.drawable.face_doll, makeup = Art.Doll, softness = 0.6f,
            bulges = listOf(Bulge(leftEye, 0.21f, 0.34f), Bulge(rightEye, 0.21f, 0.34f)),
        ),
        FaceFilter("soft", R.string.face_soft, R.drawable.face_soft, softness = 0.8f),
        FaceFilter("grin", R.string.face_grin, R.drawable.face_grin, bulges = listOf(Bulge(intArrayOf(61, 291, 13, 14), 0.36f, 0.62f))),
    )

    private fun glasses(front: Art, arm: Art, width: Float, height: Float): List<Prop> = listOf(
        Card(front, 0f, 2.3f, 6.3f, width, height, pitch = -4f, anchor = BRIDGE),
    ) + pair { side -> Card(arm, side * width * 0.485f, 3.3f, 6.2f, 10f, 1.3f, yaw = 90f - side * 4f, pivotX = -1f, anchor = BRIDGE) }

    fun byId(id: String?): FaceFilter? = all.firstOrNull { it.id == id }
}
