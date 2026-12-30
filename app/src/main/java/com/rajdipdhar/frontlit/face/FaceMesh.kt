package com.rajdipdhar.frontlit.face

import android.content.Context
import com.rajdipdhar.frontlit.R
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer

/**
 * The average face the tracker measures everyone against. Units are centimetres, with the origin
 * inside the head, y up and z towards the camera.
 */
class FaceMesh private constructor(val points: FloatArray, val triangles: ShortBuffer) {
    val count: Int get() = points.size / 3

    fun x(i: Int) = points[i * 3]
    fun y(i: Int) = points[i * 3 + 1]

    companion object {
        /** The part of the face plane that make-up is painted on, in centimetres. */
        const val HALF_WIDTH = 9f
        const val TOP = 10f
        const val BOTTOM = -11f

        @Volatile private var loaded: FaceMesh? = null

        fun get(context: Context): FaceMesh = loaded ?: synchronized(this) {
            loaded ?: load(context.applicationContext).also { loaded = it }
        }

        private fun load(context: Context): FaceMesh {
            val bytes = context.resources.openRawResource(R.raw.face_mesh).use { it.readBytes() }
            val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val vertices = data.short.toInt()
            val faces = data.short.toInt()
            val points = FloatArray(vertices * 3) { data.float }
            val triangles = ByteBuffer.allocateDirect(faces * 6).order(ByteOrder.nativeOrder()).asShortBuffer()
            repeat(faces * 3) { triangles.put(data.short) }
            triangles.position(0)
            return FaceMesh(points, triangles)
        }
    }
}
