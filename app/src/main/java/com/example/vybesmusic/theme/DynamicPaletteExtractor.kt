package com.example.vybesmusic.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.ui.graphics.Color
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

data class DynamicArtworkColors(
    val primary: Color = MusicBrandColors.PrismViolet,
    val secondary: Color = MusicBrandColors.ElectricCyan
)

object DynamicPaletteExtractor {
    private val cache = ConcurrentHashMap<String, DynamicArtworkColors>()

    suspend fun extractFromUrl(context: Context, url: String): DynamicArtworkColors {
        if (url.isBlank()) return DynamicArtworkColors()
        cache[url]?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val loader = ImageLoader(context)
                val req = ImageRequest.Builder(context)
                    .data(url)
                    .allowHardware(false)
                    .size(48, 48)
                    .build()
                val res = loader.execute(req)
                val bmp = ((res as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
                if (bmp != null) {
                    val palette = sampleDominantColors(bmp)
                    cache[url] = palette
                    palette
                } else {
                    DynamicArtworkColors()
                }
            }.getOrDefault(DynamicArtworkColors())
        }
    }

    private fun sampleDominantColors(bitmap: Bitmap): DynamicArtworkColors {
        val buckets = mutableMapOf<Int, Int>()
        val w = bitmap.width
        val h = bitmap.height
        val stepX = (w / 12).coerceAtLeast(1)
        val stepY = (h / 12).coerceAtLeast(1)

        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val pixel = bitmap.getPixel(x, y)
                val a = android.graphics.Color.alpha(pixel)
                if (a > 128) {
                    val hsv = FloatArray(3)
                    android.graphics.Color.colorToHSV(pixel, hsv)
                    // Favor vibrant mid-bright hues over near-black or pure white
                    if (hsv[1] > 0.22f && hsv[2] > 0.20f && hsv[2] < 0.96f) {
                        val hueBucket = ((hsv[0] / 24f).toInt()) * 24
                        val weight = (hsv[1] * 10 + hsv[2] * 5).toInt().coerceAtLeast(1)
                        buckets[hueBucket] = (buckets[hueBucket] ?: 0) + weight
                    }
                }
                x += stepX
            }
            y += stepY
        }

        val sorted = buckets.entries.sortedByDescending { it.value }
        if (sorted.isEmpty()) {
            return DynamicArtworkColors(MusicBrandColors.PrismViolet, MusicBrandColors.ElectricCyan)
        }
        val firstHue = sorted.first().key.toFloat()
        val secondHue = sorted.firstOrNull { entry ->
            val diff = abs(entry.key - firstHue)
            val circular = minOf(diff, 360f - diff)
            circular >= 36f
        }?.key?.toFloat() ?: ((firstHue + 52f) % 360f)

        val primary = Color(android.graphics.Color.HSVToColor(floatArrayOf(firstHue, 0.72f, 0.88f)))
        val secondary = Color(android.graphics.Color.HSVToColor(floatArrayOf(secondHue, 0.68f, 0.84f)))
        return DynamicArtworkColors(primary, secondary)
    }
}
