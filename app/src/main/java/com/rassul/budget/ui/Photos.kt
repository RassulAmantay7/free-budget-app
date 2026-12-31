package com.rassul.budget.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import android.util.Base64
import com.rassul.budget.core.model.BookError
import com.rassul.budget.core.model.Photo

/** Своя картинка кошелька: квадрат 256×256, JPEG в Base64. */
object Photos {
    private const val SIZE = 256
    private val cache = HashMap<Long, Pair<String, Bitmap?>>()

    fun bitmap(data: String): Bitmap? = try {
        val bytes = Base64.decode(data, Base64.NO_WRAP)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    } catch (e: IllegalArgumentException) { null }

    fun bitmap(p: Photo): Bitmap? {
        cache[p.id]?.let { if (it.first == p.data) return it.second }
        return bitmap(p.data).also { cache[p.id] = p.data to it }
    }

    /** Читает выбранную картинку: поворот по EXIF, уменьшение, обрезка по центру. Вызывать не из главного потока. */
    fun encode(resolver: android.content.ContentResolver, uri: Uri): String {
        val bitmap = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { d, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val short = minOf(w, h).coerceAtLeast(1)
                val tw = maxOf(SIZE, (w.toLong() * SIZE / short).toInt())
                val th = maxOf(SIZE, (h.toLong() * SIZE / short).toInt())
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                d.setTargetSize(tw, th)
                d.crop = Rect((tw - SIZE) / 2, (th - SIZE) / 2, (tw - SIZE) / 2 + SIZE, (th - SIZE) / 2 + SIZE)
            }
        } catch (e: Exception) {
            throw BookError("Не удалось открыть картинку. Выберите другой файл.")
        }
        // прозрачные места — на белом: JPEG без прозрачности
        val flat = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        Canvas(flat).apply { drawColor(Color.WHITE); drawBitmap(bitmap, 0f, 0f, null) }
        val out = java.io.ByteArrayOutputStream()
        flat.compress(Bitmap.CompressFormat.JPEG, 85, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
}
