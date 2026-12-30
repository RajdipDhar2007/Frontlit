package com.rajdipdhar.frontlit.face

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Keeps finished art for the filters used lately, and draws the rest in the background. */
object ArtStore {
    private const val LIMIT_BYTES = 40 shl 20
    private val finished = object : LruCache<Art, Bitmap>(LIMIT_BYTES) {
        override fun sizeOf(key: Art, value: Bitmap) = value.byteCount
    }
    private val wanted = ConcurrentHashMap.newKeySet<Art>()
    private val painter = Executors.newSingleThreadExecutor { Thread(it, "frontlit-art").apply { priority = Thread.MIN_PRIORITY + 2 } }

    /** The art, drawn now if it has to be. */
    fun get(context: Context, art: Art): Bitmap =
        finished.get(art) ?: art.draw(FaceMesh.get(context)).also { finished.put(art, it) }

    /** The art if it is ready; otherwise it is started, so ask again in a moment. */
    fun poll(context: Context, art: Art): Bitmap? {
        finished.get(art)?.let { return it }
        val app = context.applicationContext
        if (wanted.add(art)) {
            painter.execute {
                try {
                    get(app, art)
                } finally {
                    wanted.remove(art)
                }
            }
        }
        return null
    }
}

val FaceFilter.art: Set<Art>
    get() = buildSet {
        props.forEach { add(it.art) }
        makeup?.let(::add)
        if (softness > 0f) add(Art.Skin)
    }
