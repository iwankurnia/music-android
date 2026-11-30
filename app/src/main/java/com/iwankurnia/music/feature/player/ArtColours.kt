package com.iwankurnia.music.feature.player

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Picks the colour Now Playing is tinted with from the album art's pixels (pure maths on ARGB
 * ints, so it is unit-tested without Android).
 */
object ArtColours {
    /**
     * The art's most characterful colour: pixels are grouped by hue and weighted by how vivid
     * they are; the heaviest hue's average wins. Grey or near-black art gives its average colour.
     * Null for no pixels.
     */
    fun pick(pixels: IntArray): Int? {
        if (pixels.isEmpty()) return null
        val buckets = 24
        val weight = DoubleArray(buckets)
        val sumR = DoubleArray(buckets); val sumG = DoubleArray(buckets); val sumB = DoubleArray(buckets)
        var allR = 0.0; var allG = 0.0; var allB = 0.0; var n = 0
        for (p in pixels) {
            if ((p ushr 24) < 0x80) continue
            val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
            allR += r; allG += g; allB += b; n++
            val hsl = hsl(p)
            val vivid = hsl[1] * (1f - abs(2f * hsl[2] - 1f))
            if (vivid < 0.12f) continue
            val k = ((hsl[0] / 360f) * buckets).toInt().coerceIn(0, buckets - 1)
            weight[k] += vivid.toDouble()
            sumR[k] += r * vivid.toDouble(); sumG[k] += g * vivid.toDouble(); sumB[k] += b * vivid.toDouble()
        }
        if (n == 0) return null
        val best = weight.indices.maxByOrNull { weight[it] } ?: 0
        // A hue that covers almost nothing of the picture does not speak for it.
        if (weight[best] < n * 0.02) return rgb((allR / n).toInt(), (allG / n).toInt(), (allB / n).toInt())
        val w = weight[best]
        return rgb((sumR[best] / w).toInt(), (sumG[best] / w).toInt(), (sumB[best] / w).toInt())
    }

    /** [h 0..360, s 0..1, l 0..1]. */
    fun hsl(argb: Int): FloatArray {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
        val l = (mx + mn) / 2f
        val d = mx - mn
        if (d == 0f) return floatArrayOf(0f, 0f, l)
        val s = d / (1f - abs(2f * l - 1f))
        val h = when (mx) {
            r -> 60f * (((g - b) / d) % 6f)
            g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }.let { if (it < 0) it + 360f else it }
        return floatArrayOf(h, s.coerceIn(0f, 1f), l)
    }

    fun fromHsl(h: Float, s: Float, l: Float): Int {
        val c = (1f - abs(2f * l - 1f)) * s
        val hh = ((h % 360f) + 360f) % 360f / 60f
        val x = c * (1f - abs(hh % 2f - 1f))
        val (r1, g1, b1) = when (hh.toInt()) {
            0 -> Triple(c, x, 0f); 1 -> Triple(x, c, 0f); 2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c); 4 -> Triple(x, 0f, c); else -> Triple(c, 0f, x)
        }
        val m = l - c / 2f
        return rgb(((r1 + m) * 255f).toInt(), ((g1 + m) * 255f).toInt(), ((b1 + m) * 255f).toInt())
    }

    /**
     * The three stops of the Now Playing glow for [seed]: top, middle (hue nudged), and the page
     * colour below. Dark pages get a deep tone, light pages a pale wash, as on the canvas.
     */
    fun glow(seed: Int, dark: Boolean): Pair<Int, Int> {
        val (h, s, _) = hsl(seed).let { Triple(it[0], it[1], it[2]) }
        return if (dark) {
            fromHsl(h, (s * 0.55f).coerceIn(0.18f, 0.5f), 0.34f) to fromHsl(h + 24f, (s * 0.4f).coerceIn(0.12f, 0.35f), 0.2f)
        } else {
            fromHsl(h, (s * 0.9f).coerceIn(0.35f, 0.9f), 0.87f) to fromHsl(h + 40f, (s * 0.5f).coerceIn(0.2f, 0.5f), 0.91f)
        }
    }

    private fun rgb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
}
