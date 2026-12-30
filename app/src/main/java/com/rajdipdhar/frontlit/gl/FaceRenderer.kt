package com.rajdipdhar.frontlit.gl

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.Matrix
import com.rajdipdhar.frontlit.face.Art
import com.rajdipdhar.frontlit.face.ArtStore
import com.rajdipdhar.frontlit.face.Bulge
import com.rajdipdhar.frontlit.face.Card
import com.rajdipdhar.frontlit.face.Face
import com.rajdipdhar.frontlit.face.FaceFilter
import com.rajdipdhar.frontlit.face.FaceMesh
import com.rajdipdhar.frontlit.face.Pose
import com.rajdipdhar.frontlit.face.Ring
import com.rajdipdhar.frontlit.face.art
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws a picture with a face filter on it. The viewfinder, clips and photos all use this class, so
 * a filter looks the same in each. Everything drawn here sits under the film look.
 */
class FaceRenderer(private val context: Context) {
    private val mesh = FaceMesh.get(context)
    private val base = Program(FaceShaders.BASE_VERTEX, FaceShaders.BASE)
    private val soften = Program(FaceShaders.SKIN_VERTEX, FaceShaders.SOFTEN)
    private val paint = Program(FaceShaders.SKIN_VERTEX, FaceShaders.PAINT)
    private val prop = Program(FaceShaders.PROP_VERTEX, FaceShaders.PROP)
    private val textures = HashMap<Art, Int>()

    private val sharpens = GLES30.glGetString(GLES30.GL_EXTENSIONS).orEmpty().contains("texture_filter_anisotropic")

    private val shown = floats(mesh.count * 2)
    private val taken = floats(mesh.count * 2)
    private val plane = floats(mesh.count * 2).apply {
        for (i in 0 until mesh.count) {
            put(mesh.x(i) / (FaceMesh.HALF_WIDTH * 2f) + 0.5f)
            put((FaceMesh.TOP - mesh.y(i)) / (FaceMesh.TOP - FaceMesh.BOTTOM))
        }
        position(0)
    }
    private val card = floats(4 * STRIDE)
    private val ring = floats((RING_STEPS + 1) * 2 * STRIDE)
    private val head = headShape()

    /**
     * True once everything [filter] needs is on the GPU. With [wait] the art is made on the spot;
     * without, it is made in the background and this should be asked again on the next frame.
     */
    fun prepare(filter: FaceFilter, wait: Boolean): Boolean {
        val needed = filter.art
        textures.keys.filter { it !in needed }.forEach { deleteTexture(textures.remove(it)!!) }
        var ready = true
        for (art in needed) if (art !in textures) {
            val picture = if (wait) ArtStore.get(context, art) else ArtStore.poll(context, art)
            if (picture == null) ready = false else textures[art] = upload(picture)
        }
        return ready
    }

    private fun upload(picture: Bitmap): Int {
        val id = newTexture()
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, picture, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        // Keeps petals and wings crisp when they are seen almost from the side. Not every GPU has it.
        if (sharpens) GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D, TEXTURE_MAX_ANISOTROPY, 8f)
        checkGl("upload art")
        return id
    }

    /**
     * Draws [source] into [target], which needs depth, with [filter] on every one of [faces].
     *
     * @param sourceMatrix maps the upright, mirrored picture (y up) onto [source].
     * @param post applied to everything last; used to write photos top row first.
     * @param time seconds, for the parts that move.
     */
    fun draw(
        source: Int, sourceMatrix: FloatArray, target: Target, filter: FaceFilter?, faces: List<Face>,
        time: Float, post: FloatArray = IDENTITY,
    ) {
        val aspect = target.width / target.height.toFloat()
        val bulges = if (filter == null) emptyList() else faces.flatMap { face -> filter.bulges.map { it.on(face, aspect) } }.take(MAX_BULGES)
        target.bind()
        GLES30.glDisable(GLES30.GL_BLEND)
        base.use().apply {
            texture("source", 0, source)
            set("matrix", sourceMatrix)
            set("post", post)
            set("aspect", aspect)
            set("count", bulges.size)
            if (bulges.isNotEmpty()) setAll("bulges", FloatArray(bulges.size * 4) { bulges[it / 4][it % 4] })
            draw()
        }
        if (filter == null || faces.isEmpty()) return

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        for (face in faces) drawSkin(source, sourceMatrix, filter, face, bulges, aspect, post)
        if (filter.props.isNotEmpty()) drawProps(filter, faces, time, aspect, post)
        GLES30.glDisable(GLES30.GL_BLEND)
        for (i in 0..2) GLES30.glDisableVertexAttribArray(i)
        checkGl("face filter")
    }

    private fun drawSkin(
        source: Int, sourceMatrix: FloatArray, filter: FaceFilter, face: Face, bulges: List<FloatArray>, aspect: Float, post: FloatArray,
    ) {
        if (filter.softness <= 0f && filter.makeup == null) return
        val moved = FloatArray(2)
        for (i in 0 until mesh.count) {
            taken.put(i * 2, face.x(i)).put(i * 2 + 1, face.y(i))
            swell(face.x(i), face.y(i), bulges, aspect, moved)
            shown.put(i * 2, moved[0]).put(i * 2 + 1, moved[1])
        }
        for ((slot, data) in listOf(shown, taken, plane).withIndex()) {
            GLES30.glEnableVertexAttribArray(slot)
            GLES30.glVertexAttribPointer(slot, 2, GLES30.GL_FLOAT, false, 0, data)
        }
        // At the far side of a nose the mesh folds behind itself; that part must not be painted.
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glFrontFace(if (post[5] < 0f) GLES30.GL_CW else GLES30.GL_CCW)
        fun drawMesh() = GLES30.glDrawElements(GLES30.GL_TRIANGLES, mesh.triangles.capacity(), GLES30.GL_UNSIGNED_SHORT, mesh.triangles)
        if (filter.softness > 0f) {
            val reach = face.distance(10, 152, aspect) * 0.026f
            soften.use().apply {
                texture("source", 0, source)
                texture("mask", 1, textures.getValue(Art.Skin))
                set("matrix", sourceMatrix)
                set("post", post)
                set("reach", reach / aspect, reach)
                set("amount", filter.softness)
            }
            drawMesh()
        }
        filter.makeup?.let { art ->
            paint.use().apply {
                texture("source", 0, source)
                texture("art", 1, textures.getValue(art))
                set("matrix", sourceMatrix)
                set("post", post)
            }
            drawMesh()
        }
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glFrontFace(GLES30.GL_CCW)
    }

    private class Placed(val art: Art, val view: FloatArray, val depth: Float, val light: Float, val alpha: Float, val glows: Boolean, val ring: Ring?, val card: Card?)

    private fun drawProps(filter: FaceFilter, faces: List<Face>, time: Float, aspect: Float, post: FloatArray) {
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        prop.use().set("post", post)

        // Invisible heads first, so that whatever passes behind one is hidden.
        GLES30.glColorMask(false, false, false, false)
        prop.set("cutout", 0f)
        prop.texture("art", 0, textures.getValue(filter.props.first().art))
        for (face in faces) {
            prop.set("view", face.view)
            feed(head)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, head.capacity() / STRIDE)
        }
        // A crown is filled by the hair in it, so its far side must not show from below.
        for (item in filter.props) if (item is Ring) for (face in faces) {
            ring.clear()
            prop.set("view", place(item, face, 1f, 0f, 0f)!!.view)
            for (i in 0 until RING_STEPS) {
                val a = i * 2f * PI.toFloat() / RING_STEPS
                ring.put(sin(a) * item.radiusX * 0.98f).put(0.02f).put(cos(a) * item.radiusZ * 0.98f).put(0f).put(0f).put(1f)
            }
            feed(ring)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_FAN, 0, RING_STEPS)
        }
        GLES30.glColorMask(true, true, true, true)

        val placed = faces.flatMap { face ->
            val light = (0.42f + face.light * 1.05f).coerceIn(0.45f, 1.06f)
            val mouth = face.mouthOpen(aspect)
            filter.props.mapNotNull { place(it, face, light, mouth, time) }
        }.sortedByDescending { it.depth }

        for (item in placed) {
            prop.texture("art", 0, textures.getValue(item.art))
            prop.set("view", item.view)
            prop.set("light", item.light)
            prop.set("alpha", item.alpha)
            prop.set("glows", if (item.glows) 1f else 0f)
            prop.set("cutout", if (item.ring != null) 0.5f else 0.004f)
            // Cards have soft edges, so they are layered back to front instead of hiding each other.
            GLES30.glDepthMask(item.ring != null)
            if (item.ring != null) drawRing(item.ring, item.view) else drawCard(item.card!!)
        }
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
    }

    private fun place(item: com.rajdipdhar.frontlit.face.Prop, face: Face, light: Float, mouth: Float, time: Float): Placed? {
        val local = FloatArray(16)
        Matrix.setIdentityM(local, 0)
        val pose = Pose()
        when (item) {
            is Card -> {
                pose.x = item.x
                pose.y = item.y
                pose.z = item.z
                pose.yaw = item.yaw
                pose.pitch = item.pitch
                pose.roll = item.roll
                item.move?.invoke(pose, time, mouth)
                if (pose.alpha <= 0.01f) return null
                Matrix.translateM(local, 0, pose.x, pose.y, pose.z)
                Matrix.rotateM(local, 0, pose.yaw, 0f, 1f, 0f)
                Matrix.rotateM(local, 0, pose.pitch, 1f, 0f, 0f)
                Matrix.rotateM(local, 0, pose.roll, 0f, 0f, 1f)
                Matrix.rotateM(local, 0, pose.fold, 0f, 1f, 0f)
                Matrix.scaleM(local, 0, pose.scaleX, pose.scaleY, 1f)
            }
            is Ring -> {
                Matrix.translateM(local, 0, 0f, item.bottom, item.z)
                Matrix.rotateM(local, 0, item.pitch, 1f, 0f, 0f)
            }
        }
        val view = FloatArray(16)
        val home = (item as? Card)?.anchor?.takeIf { it >= 0 }?.let { lineUp(face, it) } ?: face.view
        Matrix.multiplyMM(view, 0, home, 0, local, 0)
        return Placed(item.art, view, view[15], light, pose.alpha, item is Card && item.glows, item as? Ring, item as? Card)
    }

    /** The face's own matrix, shifted sideways so that [landmark] lands exactly where it was seen. */
    private fun lineUp(face: Face, landmark: Int): FloatArray {
        val p = FloatArray(4)
        Matrix.multiplyMV(p, 0, face.view, 0, floatArrayOf(mesh.x(landmark), mesh.y(landmark), mesh.points[landmark * 3 + 2], 1f), 0)
        val dx = face.x(landmark) * 2f - 1f - p[0] / p[3]
        val dy = face.y(landmark) * 2f - 1f - p[1] / p[3]
        return FloatArray(16) {
            when (it % 4) {
                0 -> face.view[it] + dx * face.view[it + 3]
                1 -> face.view[it] + dy * face.view[it + 2]
                else -> face.view[it]
            }
        }
    }

    private fun drawCard(item: Card) {
        card.clear()
        for (row in 0..1) for (column in 0..1) {
            val x = (column * 2f - 1f - item.pivotX) * item.width / 2f
            val y = (row * 2f - 1f - item.pivotY) * item.height / 2f
            card.put(x).put(y).put(0f).put(if (item.flip) 1f - column else column.toFloat()).put(1f - row).put(1f)
        }
        feed(card)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun drawRing(item: Ring, view: FloatArray) {
        // Which way each part faces decides whether its lit outside or shadowed inside is seen.
        val height = item.top - item.bottom
        val across = FloatArray(RING_STEPS + 1)
        for (i in 0..RING_STEPS) {
            val a = (i / RING_STEPS.toFloat() - 0.5f) * 2f * PI.toFloat()
            val x = sin(a) * item.radiusX
            val z = cos(a) * item.radiusZ
            val w = view[3] * x + view[11] * z + view[15]
            across[i] = (view[0] * x + view[8] * z + view[12]) / w
        }
        val upright = view[5] >= 0f == view[0] >= 0f
        ring.clear()
        for (i in 0..RING_STEPS) {
            val t = i / RING_STEPS.toFloat()
            val a = (t - 0.5f) * 2f * PI.toFloat()
            val rising = across[(i + 1).coerceAtMost(RING_STEPS)] - across[(i - 1).coerceAtLeast(0)] > 0f
            val shade = if (rising == upright) 0.74f + 0.30f * cos(a).coerceAtLeast(0f) else 0.36f
            for (up in 0..1) {
                val wide = if (up == 1) item.flare else 1f
                ring.put(sin(a) * item.radiusX * wide).put(up * height).put(cos(a) * item.radiusZ * wide).put(t).put(1f - up).put(shade)
            }
        }
        feed(ring)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, (RING_STEPS + 1) * 2)
    }

    private fun feed(data: FloatBuffer) {
        for ((slot, size, start) in LAYOUT) {
            data.position(start)
            GLES30.glEnableVertexAttribArray(slot)
            GLES30.glVertexAttribPointer(slot, size, GLES30.GL_FLOAT, false, STRIDE * 4, data)
        }
        data.position(0)
    }

    fun release() {
        listOf(base, soften, paint, prop).forEach(Program::release)
        textures.values.forEach(::deleteTexture)
        textures.clear()
    }

    companion object {
        private const val STRIDE = 6
        private const val TEXTURE_MAX_ANISOTROPY = 0x84FE
        private const val RING_STEPS = 72
        private const val MAX_BULGES = 12
        private val LAYOUT = listOf(Triple(0, 3, 0), Triple(1, 2, 3), Triple(2, 1, 5))
        val IDENTITY = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

        private fun floats(count: Int): FloatBuffer =
            ByteBuffer.allocateDirect(count * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

        /** Where a bulge sits on one face: middle x and y, reach as a share of picture height, strength. */
        private fun Bulge.on(face: Face, aspect: Float): FloatArray = floatArrayOf(
            landmarks.map(face::x).average().toFloat(), landmarks.map(face::y).average().toFloat(),
            radius * face.distance(10, 152, aspect), strength,
        )

        /** Where the point photographed at [x], [y] is shown once [bulges] are applied. */
        fun swell(x: Float, y: Float, bulges: List<FloatArray>, aspect: Float, out: FloatArray) {
            out[0] = x
            out[1] = y
            if (bulges.isEmpty()) return
            // The shader works from shown to photographed, so the way back is found step by step.
            repeat(12) {
                var px = out[0]
                var py = out[1]
                for (b in bulges) {
                    val dx = (px - b[0]) * aspect
                    val dy = py - b[1]
                    val d = (dx * dx + dy * dy) / (b[2] * b[2])
                    if (d < 1f) {
                        val pull = b[3] * (1f - d) * (1f - d)
                        px -= (px - b[0]) * pull
                        py -= (py - b[1]) * pull
                    }
                }
                out[0] += x - px
                out[1] += y - py
            }
        }

        /** A rounded skull, a little smaller than a real one so that props resting on it are not cut into. */
        private fun headShape(): FloatBuffer {
            val across = 24
            val down = 16
            val data = floats(across * down * 6 * STRIDE)
            fun put(i: Int, j: Int) {
                val a = i * 2.0 * PI / across
                val b = j * PI / down
                data.put((sin(b) * sin(a) * 7.2).toFloat()).put((cos(b) * 10.2 + 1.2).toFloat()).put((sin(b) * cos(a) * 7.8 - 4.0).toFloat())
                data.put(0f).put(0f).put(1f)
            }
            for (j in 0 until down) for (i in 0 until across) {
                put(i, j); put(i + 1, j); put(i, j + 1)
                put(i + 1, j); put(i + 1, j + 1); put(i, j + 1)
            }
            data.position(0)
            return data
        }
    }
}
