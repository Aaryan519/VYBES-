package com.example.music

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.drawable.BitmapDrawable
import androidx.compose.ui.graphics.Color
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.ui.theme.ElectricPurple
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object ArtworkColorExtractor {
    suspend fun extractDominantColor(context: Context, imageUrl: String): Color =
        withContext(Dispatchers.IO) {
            if (imageUrl.isBlank()) return@withContext ElectricPurple
            runCatching {
                val loader = ImageLoader(context)
                val request = ImageRequest.Builder(context)
                    .data(imageUrl)
                    .size(48, 48)
                    .allowHardware(false)
                    .build()
                val result = loader.execute(request)
                val drawable = (result as? SuccessResult)?.drawable ?: return@withContext ElectricPurple
                val bitmap = (drawable as? BitmapDrawable)?.bitmap ?: return@withContext ElectricPurple
                sampleVibrantColor(bitmap)
            }.getOrDefault(ElectricPurple)
        }

    private fun sampleVibrantColor(bitmap: Bitmap): Color {
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var count = 0L
        val hsv = FloatArray(3)

        val stepX = (bitmap.width / 12).coerceAtLeast(1)
        val stepY = (bitmap.height / 12).coerceAtLeast(1)
        for (x in 0 until bitmap.width step stepX) {
            for (y in 0 until bitmap.height step stepY) {
                val px = bitmap.getPixel(x, y)
                AndroidColor.colorToHSV(px, hsv)
                val sat = hsv[1]
                val valB = hsv[2]
                // Prefer colorful, non-black, non-white pixels
                if (sat > 0.25f && valB > 0.18f && valB < 0.92f) {
                    val weight = (sat * 3f).toInt().coerceAtLeast(1)
                    rSum += AndroidColor.red(px) * weight
                    gSum += AndroidColor.green(px) * weight
                    bSum += AndroidColor.blue(px) * weight
                    count += weight
                }
            }
        }
        if (count == 0L) return ElectricPurple
        val avgR = (rSum / count).toInt()
        val avgG = (gSum / count).toInt()
        val avgB = (bSum / count).toInt()
        AndroidColor.RGBToHSV(avgR, avgG, avgB, hsv)
        hsv[1] = hsv[1].coerceIn(0.45f, 0.85f)
        hsv[2] = hsv[2].coerceIn(0.42f, 0.78f)
        return Color(AndroidColor.HSVToColor(hsv))
    }
}
