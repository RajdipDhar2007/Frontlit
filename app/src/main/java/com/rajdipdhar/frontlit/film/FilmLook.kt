package com.rajdipdhar.frontlit.film

import androidx.annotation.StringRes
import com.rajdipdhar.frontlit.R

/** How one colour channel responds to light: contrast around mid-grey, then black and white points. */
data class ToneCurve(val contrast: Float = 1f, val black: Float = 0f, val white: Float = 1f)

/** A nudge to one family of hues, in OKLCh. Angles are degrees; [width] is the half-width of the falloff. */
data class HueShift(
    val center: Float,
    val width: Float,
    val rotate: Float = 0f,
    val chroma: Float = 1f,
    val lightness: Float = 0f,
)

/** A colour cast in OKLab: [a] is green to red, [b] is blue to yellow. */
data class Tint(val a: Float = 0f, val b: Float = 0f)

/**
 * A film look. The colour part is baked into a 3D lookup table by [LutBaker]; the rest are the
 * optical effects film has and a lookup table cannot express, applied in the shader.
 */
data class FilmLook(
    val id: String,
    @StringRes val label: Int,
    val exposure: Float = 0f,
    val warmth: Float = 0f,
    val red: ToneCurve = ToneCurve(),
    val green: ToneCurve = ToneCurve(),
    val blue: ToneCurve = ToneCurve(),
    /** Red, green and blue sensitivity of a black and white emulsion, or null for colour. */
    val mono: Triple<Float, Float, Float>? = null,
    val saturation: Float = 1f,
    val shadowTint: Tint = Tint(),
    val highlightTint: Tint = Tint(),
    val hues: List<HueShift> = emptyList(),
    val grain: Float = 0f,
    val halation: Float = 0f,
    val bloom: Float = 0f,
    val vignette: Float = 0f,
) {
    val isIdentity: Boolean get() = id == FilmLooks.ORIGINAL_ID
}

object FilmLooks {
    const val ORIGINAL_ID = "original"

    private fun tone(contrast: Float, black: Float = 0f, white: Float = 1f) = ToneCurve(contrast, black, white)

    val all: List<FilmLook> = listOf(
        FilmLook(ORIGINAL_ID, R.string.look_original),
        // Portrait negative: open shadows, creamy highlights, skin leaning to gold.
        FilmLook(
            "honey", R.string.look_honey,
            exposure = 0.10f, warmth = 0.10f,
            red = tone(1.04f, 0.022f, 0.995f), green = tone(1.05f, 0.020f, 0.985f), blue = tone(1.00f, 0.030f, 0.955f),
            saturation = 0.98f,
            shadowTint = Tint(-0.004f, 0.002f), highlightTint = Tint(0.003f, 0.012f),
            hues = listOf(HueShift(145f, 50f, rotate = -10f, chroma = 0.78f), HueShift(250f, 45f, rotate = -8f, chroma = 0.85f)),
            grain = 0.22f, bloom = 0.10f,
        ),
        // Clean consumer daylight stock: bright, crisp, a little cool in the shade.
        FilmLook(
            "daylight", R.string.look_daylight,
            exposure = 0.16f, warmth = -0.03f,
            red = tone(1.08f, 0.008f), green = tone(1.08f, 0.012f), blue = tone(1.06f, 0.022f),
            saturation = 1.05f,
            shadowTint = Tint(-0.004f, -0.008f), highlightTint = Tint(0.001f, 0.003f),
            hues = listOf(HueShift(145f, 45f, rotate = 6f, chroma = 0.92f), HueShift(245f, 45f, chroma = 1.08f)),
            grain = 0.14f,
        ),
        // Low-contrast studio stock with a porcelain pink cast.
        FilmLook(
            "rose", R.string.look_rose,
            exposure = 0.14f,
            red = tone(0.95f, 0.040f, 1.0f), green = tone(0.98f, 0.030f, 0.975f), blue = tone(0.95f, 0.045f, 0.985f),
            saturation = 0.88f,
            shadowTint = Tint(0.006f, -0.004f), highlightTint = Tint(0.010f, 0.001f),
            hues = listOf(HueShift(145f, 55f, chroma = 0.65f), HueShift(80f, 30f, rotate = -8f, chroma = 0.92f)),
            grain = 0.16f, bloom = 0.22f,
        ),
        // Reversal film: dense blacks and saturated primaries, with skin held back.
        FilmLook(
            "slide", R.string.look_slide,
            exposure = 0.04f,
            red = tone(1.26f), green = tone(1.24f), blue = tone(1.28f, 0.004f),
            saturation = 1.22f,
            shadowTint = Tint(0.001f, -0.006f),
            hues = listOf(HueShift(50f, 28f, chroma = 0.84f), HueShift(145f, 40f, rotate = 6f, chroma = 1.06f), HueShift(250f, 45f, rotate = 4f, chroma = 1.1f, lightness = -0.02f)),
            grain = 0.08f, vignette = 0.10f,
        ),
        // Projection print: teal shade against warm skin.
        FilmLook(
            "matinee", R.string.look_matinee,
            exposure = 0.02f, warmth = 0.03f,
            red = tone(1.18f, 0.012f, 0.985f), green = tone(1.13f, 0.020f, 0.975f), blue = tone(1.08f, 0.034f, 0.94f),
            saturation = 0.94f,
            shadowTint = Tint(-0.018f, -0.016f), highlightTint = Tint(0.008f, 0.016f),
            hues = listOf(HueShift(145f, 50f, rotate = 14f, chroma = 0.7f), HueShift(240f, 50f, rotate = -16f, chroma = 0.9f)),
            grain = 0.24f, halation = 0.18f, vignette = 0.14f,
        ),
        // Tungsten-balanced motion picture stock: blue night, glowing red around every lamp.
        FilmLook(
            "neon", R.string.look_neon,
            exposure = 0.12f, warmth = -0.10f,
            red = tone(1.02f, 0.020f, 1.0f), green = tone(1.06f, 0.024f, 0.985f), blue = tone(1.00f, 0.048f, 1.0f),
            saturation = 1.02f,
            shadowTint = Tint(-0.013f, -0.012f), highlightTint = Tint(0.008f, 0.005f),
            hues = listOf(HueShift(50f, 30f, chroma = 1.06f)),
            grain = 0.38f, halation = 0.75f, bloom = 0.16f, vignette = 0.10f,
        ),
        // A print left in the sun.
        FilmLook(
            "faded", R.string.look_faded,
            exposure = 0.08f, warmth = 0.03f,
            red = tone(0.88f, 0.095f, 0.965f), green = tone(0.90f, 0.090f, 0.955f), blue = tone(0.86f, 0.100f, 0.925f),
            saturation = 0.72f,
            shadowTint = Tint(0.003f, 0.004f), highlightTint = Tint(0.001f, 0.008f),
            grain = 0.26f,
        ),
        // Peel-apart instant print: cream whites, green-blue blacks, uneven light.
        FilmLook(
            "instant", R.string.look_instant,
            exposure = 0.12f, warmth = 0.05f,
            red = tone(1.16f, 0.030f, 0.985f), green = tone(1.06f, 0.055f, 0.970f), blue = tone(0.92f, 0.085f, 0.885f),
            saturation = 0.86f,
            shadowTint = Tint(-0.016f, -0.008f), highlightTint = Tint(0.002f, 0.018f),
            hues = listOf(HueShift(250f, 50f, rotate = -14f, chroma = 0.8f)),
            grain = 0.18f, bloom = 0.20f, vignette = 0.26f,
        ),
        // Amber family-album colour.
        FilmLook(
            "seventies", R.string.look_seventies,
            exposure = 0.05f, warmth = 0.17f,
            red = tone(1.06f, 0.050f, 0.99f), green = tone(1.02f, 0.036f, 0.955f), blue = tone(0.94f, 0.040f, 0.86f),
            saturation = 0.90f,
            shadowTint = Tint(0.008f, 0.012f), highlightTint = Tint(0.003f, 0.016f),
            hues = listOf(HueShift(145f, 55f, rotate = -20f, chroma = 0.75f), HueShift(250f, 50f, chroma = 0.65f)),
            grain = 0.32f, halation = 0.22f, vignette = 0.18f,
        ),
        // General-purpose panchromatic negative.
        FilmLook(
            "silver", R.string.look_silver,
            exposure = 0.06f, mono = Triple(0.36f, 0.50f, 0.14f),
            red = tone(1.14f, 0.012f, 0.99f), green = tone(1.14f, 0.012f, 0.99f), blue = tone(1.14f, 0.012f, 0.99f),
            grain = 0.42f, bloom = 0.06f, vignette = 0.08f,
        ),
        // Pushed two stops and printed hard.
        FilmLook(
            "noir", R.string.look_noir,
            exposure = -0.02f, mono = Triple(0.46f, 0.42f, 0.12f),
            red = tone(1.52f), green = tone(1.52f), blue = tone(1.52f),
            grain = 0.72f, bloom = 0.08f, vignette = 0.30f,
        ),
        // Platinum print: long tonal scale on warm paper.
        FilmLook(
            "platinum", R.string.look_platinum,
            exposure = 0.12f, mono = Triple(0.30f, 0.56f, 0.14f),
            red = tone(0.94f, 0.055f, 0.975f), green = tone(0.94f, 0.050f, 0.955f), blue = tone(0.94f, 0.046f, 0.915f),
            shadowTint = Tint(0.003f, 0.007f), highlightTint = Tint(0.001f, 0.005f),
            grain = 0.20f, bloom = 0.16f,
        ),
    )

    val original: FilmLook = all.first()

    fun byId(id: String?): FilmLook = all.firstOrNull { it.id == id } ?: original
}
