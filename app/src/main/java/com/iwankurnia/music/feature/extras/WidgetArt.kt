package com.iwankurnia.music.feature.extras

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import java.io.File
import kotlin.math.abs

/** Artwork for the widgets: the cached file, cropped square, shrunk and rounded; or the album's gradient. */
object WidgetArt {
    /** The canvas's eight sample gradients, picked the same way as CoverArt's fallback. */
    private val Gradients = listOf(
        intArrayOf(0xFFF7C58A.toInt(), 0xFFEE8A5F.toInt(), 0xFF7A3B5C.toInt()),
        intArrayOf(0xFF9AD7F2.toInt(), 0xFF3F7FB0.toInt(), 0xFF1D2F52.toInt()),
        intArrayOf(0xFFC8EC9A.toInt(), 0xFF5FA548.toInt(), 0xFF24502A.toInt()),
        intArrayOf(0xFF2A2240.toInt(), 0xFF6B3B5A.toInt(), 0xFFFF8A5C.toInt()),
        intArrayOf(0xFFFFE0EC.toInt(), 0xFFFFB3CF.toInt(), 0xFFA2456E.toInt()),
        intArrayOf(0xFFF1DDB0.toInt(), 0xFFD9A85F.toInt(), 0xFF8A5A2B.toInt()),
        intArrayOf(0xFFD0D6DA.toInt(), 0xFF7D878D.toInt(), 0xFF3B4246.toInt()),
        intArrayOf(0xFFD6C2FF.toInt(), 0xFF7C5CC4.toInt(), 0xFF3A2D52.toInt()),
    )

    private data class Key(val path: String?, val seed: String, val size: Int, val radius: Float, val letter: String?)
    private val cache = object : LinkedHashMap<Key, Bitmap>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, Bitmap>?) = size > 8
    }

    /**
     * [size] px square; [radius] px corners, or a negative value for a circle. [letter] is drawn on
     * the gradient (stations).
     */
    @Synchronized
    fun get(path: String?, seed: String, size: Int, radius: Float, letter: String? = null): Bitmap {
        val key = Key(path, seed, size, radius, letter)
        cache[key]?.let { return it }
        val src = path?.let { decodeSquare(it, size) }
        val bmp = if (src != null) clip(src, size, radius) else gradient(seed, size, radius, letter)
        cache[key] = bmp
        return bmp
    }

    private fun decodeSquare(path: String, size: Int): Bitmap? = runCatching {
        val f = File(path)
        if (!f.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val shortSide = minOf(bounds.outWidth, bounds.outHeight)
        if (shortSide <= 0) return null
        var sample = 1
        while (shortSide / (sample * 2) >= size) sample *= 2
        val full = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val side = minOf(full.width, full.height)
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(
            full,
            Rect((full.width - side) / 2, (full.height - side) / 2, (full.width + side) / 2, (full.height + side) / 2),
            Rect(0, 0, size, size),
            Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG),
        )
        if (full !== out) full.recycle()
        out
    }.getOrNull()

    private fun clip(src: Bitmap, size: Int, radius: Float): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        shape(Canvas(out), size, radius, paint)
        return out
    }

    private fun gradient(seed: String, size: Int, radius: Float, letter: String?): Bitmap {
        val colours = Gradients[abs(seed.lowercase().hashCode()) % Gradients.size]
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), colours, null, Shader.TileMode.CLAMP)
        }
        shape(canvas, size, radius, paint)
        if (!letter.isNullOrBlank()) {
            val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFFFFFFF.toInt()
                textSize = size * 0.42f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
                setShadowLayer(size * 0.04f, 0f, size * 0.01f, 0x55000000)
            }
            val y = size / 2f - (text.descent() + text.ascent()) / 2f
            canvas.drawText(letter, size / 2f, y, text)
        }
        return out
    }

    private fun shape(canvas: Canvas, size: Int, radius: Float, paint: Paint) {
        val r = RectF(0f, 0f, size.toFloat(), size.toFloat())
        if (radius < 0) canvas.drawOval(r, paint) else canvas.drawRoundRect(r, radius, radius, paint)
    }

    /** First letter of a station's name for its button ("Kopi Jazz Radio" -> "K"). */
    fun initial(name: String): String = name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "♪"
}
