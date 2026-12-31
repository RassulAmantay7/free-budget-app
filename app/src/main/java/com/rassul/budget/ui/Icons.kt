package com.rassul.budget.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

/** Свои значки: контуры в сетке 24×24 (SVG path), части разделены «|», «F:» — заливка. */
object Icons {
    private fun circle(x: Float, y: Float, r: Float) = "M${x - r} ${y}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0Z"
    private fun dot(x: Float, y: Float, r: Float = 1.6f) = "F:" + circle(x, y, r)

    val ui: Map<String, String> = mapOf(
        "home" to "M3 11 12 3.5 21 11|M5.5 9.5V20h13V9.5|M10 20v-5h4v5",
        "ops" to "M4 7.5 16 4v3.5|M4 7.5h15a1 1 0 0 1 1 1V19a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1Z|M20 11.5h-4.5a2 2 0 0 0 0 4H20",
        "wallets" to "M6 4h13v13|M4 7.5h12V20H4Z|M7.5 12h5",
        "budgets" to "M7.500 3.500H20.500V16.500|M4 7H17V20.500H4Z|M7 12h7|M7 16h4",
        "bell" to "M6 16V10a6 6 0 0 1 12 0v6l1.500 2h-15Z|M10 21h4",
        "clock" to circle(12f, 12f, 9f) + "|M12 7v5.500l3.500 2",
        "ffwd" to "F:M4 6l8 6-8 6Z|F:M12 6l8 6-8 6Z|M20.500 6v12",
        "purse" to "M5 6.500 15.500 3.500V6.500|M4 8a1.500 1.500 0 0 1 1.500-1.500H19V10|M4 8v11a1.500 1.500 0 0 0 1.500 1.500H19V17|M14 10h7v7h-7a3.500 3.500 0 0 1 0-7Z|" + dot(15f, 13.5f, 1.2f),
        "profile" to circle(12f, 8f, 3.8f) + "|M4.5 20.5c.5-4.5 3.5-6 7.500-6s7 1.5 7.500 6",
        "plus" to "M12 5v14|M5 12h14",
        "search" to circle(10.5f, 10.5f, 6.5f) + "|M15.5 15.5 21 21",
        "more" to dot(12f, 5f) + "|" + dot(12f, 12f) + "|" + dot(12f, 19f),
        "eye" to "F:M12 5.5C6.500 5.500 3 10 2 12c1 2 4.500 6.500 10 6.500s9-4.500 10-6.500c-1-2-4.500-6.500-10-6.500Zm0 10.500a4 4 0 1 1 0-8 4 4 0 0 1 0 8Z|" + dot(12f, 12f, 2f),
        "eyeoff" to "M3 4l18 16|M2.500 12c1.500-3 4.500-6 9.500-6s8 3 9.500 6c-1.500 3-4.500 6-9.500 6s-8-3-9.500-6Z",
        "back" to "M20 12H5|M11 5.500 4.500 12 11 18.500",
        "close" to "M6 6l12 12|M18 6 6 18",
        "check" to "M4.500 12.500l5 5L19.500 7",
        "left" to "M15 5l-7 7 7 7",
        "right" to "M9 5l7 7-7 7",
        "updown" to "M7.500 9 12 4.500 16.500 9|M7.500 15l4.500 4.500L16.500 15",
        "globe" to circle(12f, 12f, 9f) + "|M3 12h18|M12 3c-6 5-6 13 0 18|M12 3c6 5 6 13 0 18",
        "del" to "M8.500 5.500H21v13H8.500L2.500 12Z|M11.500 9l6 6|M17.500 9l-6 6",
        "date" to "M4 6h16v14H4Z|M4 10h16|M8 3.500v5|M16 3.500v5",
        "note" to "M4 6h16|M4 12h16|M4 18h10",
        "box" to "M12 3 20.500 7.500v9L12 21l-8.500-4.500v-9Z|M3.500 7.500 12 12l8.500-4.500|M12 12v9",
        "import" to "M12 3v11|M7.500 10 12 14.500 16.500 10|M4 16v4.500h16V16",
        "backup" to "M5 4h11l3 3v13H5Z|M8 4v5h7V4|M8 20v-6h8v6",
        "info" to circle(12f, 12f, 9f) + "|M12 11v6|" + dot(12f, 7.5f, 1.2f),
        "edit" to "M4 20l1-4.500L16 4.500 19.500 8 8.500 19Z|M13.500 7l3.500 3.500",
        "copy" to "M9 9h11v11H9Z|M5 15H4V4h11v1",
        "trash" to "M4 7h16|M9 7V4h6v3|M6.500 7l1 13h9l1-13",
    )

    val category: Map<String, String> = linkedMapOf(
        "food" to "M7 3v18|M4.500 3v5a2.500 2.500 0 0 0 5 0V3|M17 21V3c-2.500 1.500-3.500 4-3.500 9H17",
        "bill" to "M6 3h12v18l-2-1.500-2 1.500-2-1.500-2 1.500-2-1.500-2 1.500Z|M9 8h6|M9 12h6|M9 16h3",
        "home" to "M3.500 11 12 4l8.500 7|M6 9.500V20h12V9.500|M10 20v-5.500h4V20",
        "phone" to "M7.500 3h9v18h-9Z|M10.500 18h3",
        "net" to "M3 9.500c5-5 13-5 18 0|M6 13c3.500-3.500 8.500-3.500 12 0|M9 16.500c2-2 4-2 6 0|" + dot(12f, 19.5f, 1.3f),
        "power" to "M13.500 2.500 5 13.500h6l-1 8 9-11.500h-6Z",
        "water" to "M12 3c4 5 6.500 8 6.500 11.500a6.500 6.500 0 0 1-13 0C5.500 11 8 8 12 3Z|M9 15a3 3 0 0 0 2.500 2.800",
        "gas" to "M12 3c1 4 6 6 6 11.500a6 6 0 0 1-12 0c0-2.500 1-4 2.500-5.500.3 2 1.200 3 2.300 3.200C10 9 10.500 6 12 3Z",
        "tv" to "M3 7h18v12H3Z|M8 3l4 4 4-4",
        "cart" to "M2.500 4h3l2.300 11h10.700l2-8H6.500|" + dot(9.5f, 19f) + "|" + dot(17f, 19f),
        "cloth" to "M8 3.500 3 6.500l2 4.500 2-1V20.500h10V10l2 1 2-4.500-5-3c-1 3-7 3-8 0Z",
        "bag" to "M5 8h14l-1 13H6Z|M9 10V7a3 3 0 0 1 6 0v3",
        "family" to circle(8f, 7.5f, 2.8f) + "|" + circle(16.5f, 9.5f, 2.2f) + "|M3 20c0-8 10-8 10 0|M14.500 14.500c3.500-1.500 6.500 1 6.500 5.500",
        "pet" to dot(6f, 10f, 2f) + "|" + dot(10f, 6f, 2f) + "|" + dot(14.5f, 6f, 2f) + "|" + dot(18.5f, 10f, 2f) + "|M12 12c-3 0-5.500 4-4.500 6.500 1 2 3 .5 4.500.5s3.500 1.500 4.500-.5C17.500 16 15 12 12 12Z",
        "car" to "M4 17v-5l2-5.500h12l2 5.500v5Z|M4 12h16|M6.500 17v2.500|M17.500 17v2.500|" + dot(8f, 14.5f, 1.1f) + "|" + dot(16f, 14.5f, 1.1f),
        "health" to "M12 20C6 16 3 12.500 3 9a4.500 4.500 0 0 1 9-1.500A4.500 4.500 0 0 1 21 9c0 3.500-3 7-9 11Z|M7 12h3l1.500-2.500 2 4.500 1.200-2H17",
        "sport" to "M3 9.500v5|M6 7v10|M18 7v10|M21 9.500v5|M6 12h12",
        "study" to "M2 9 12 4.500 22 9l-10 4.500Z|M6 11v5c3 3 9 3 12 0v-5|M22 9v6",
        "fun" to "M3 8h18v3a2 2 0 0 0 0 4v3H3v-3a2 2 0 0 0 0-4Z|M14.500 8v2|M14.500 12v2|M14.500 16v2",
        "travel" to "M10.500 21l1.500-5 0-2-9 3v-2.500l9-5.500V4.500a1.500 1.500 0 0 1 3 0V9l6 5.500V17l-7.500-3v4l2 3Z",
        "gift" to "M4 10h16v11H4Z|M3 7h18v3H3Z|M12 7v14|M12 7C8 7 7 3 9.500 3S12 7 12 7s0-4 2.500-4S16 7 12 7",
        "shield" to "M12 3 20 6v6c0 5-4 8-8 9.500C8 20 4 17 4 12V6Z|M8.500 12l2.500 2.500 4.500-5",
        "invest" to "M3 20h18|M4 15l5-5 4 3 7-8|M15 5h5v5",
        "other" to dot(5f, 12f, 2f) + "|" + dot(12f, 12f, 2f) + "|" + dot(19f, 12f, 2f),
        "salary" to "M2.500 6.500h19v11h-19Z|" + circle(12f, 12f, 3f) + "|" + dot(5.5f, 12f, 1f) + "|" + dot(18.5f, 12f, 1f),
        "transfer" to "M4 8h15|M15 4l4.500 4-4.500 4|M20 16H5|M9 12l-4.500 4L9 20",
        "adjust" to "M4 7h16|M4 17h16|" + dot(9f, 7f, 2.6f) + "|" + dot(15f, 17f, 2.6f),
        "wallet" to "M4 6.500h14V9|M4 6.500V19h16V9H4|" + dot(16f, 14f, 1.4f),
        "coffee" to "M5 9h11v6a5.500 5.500 0 0 1-11 0Z|M16 10.500h1.500a2.500 2.500 0 0 1 0 5H16|M8 3v3|M12 3v3",
        "book" to "M12 6c-2-2-5-2-9-1v14c4-1 7-1 9 1 2-2 5-2 9-1V5c-4-1-7-1-9 1Z|M12 6v14",
        "music" to "M9 17V5l11-2v12|" + circle(6.5f, 17.5f, 2.5f) + "|" + circle(17.5f, 15.5f, 2.5f),
        "tool" to "M14 4a5 5 0 0 0-4 7L3.500 17.500l3 3L13 14a5 5 0 0 0 7-6l-3.500 3.500-4-4L16 4Z",
    )

    val categoryNames = mapOf(
        "food" to "Еда", "bill" to "Счёт", "home" to "Дом", "phone" to "Телефон", "net" to "Интернет", "power" to "Электричество",
        "water" to "Вода", "gas" to "Газ", "tv" to "Телевизор", "cart" to "Корзина", "cloth" to "Одежда", "bag" to "Сумка",
        "family" to "Семья", "pet" to "Питомец", "car" to "Машина", "health" to "Здоровье", "sport" to "Спорт", "study" to "Учёба",
        "fun" to "Билет", "travel" to "Самолёт", "gift" to "Подарок", "shield" to "Щит", "invest" to "Рост", "other" to "Прочее",
        "salary" to "Купюра", "transfer" to "Перевод", "adjust" to "Корректировка", "wallet" to "Кошелёк", "coffee" to "Кофе",
        "book" to "Книга", "music" to "Музыка", "tool" to "Ремонт",
    )

    val palette = longArrayOf(
        0xFFE8505B, 0xFF5B8DEF, 0xFFF2994A, 0xFFBB6BD9, 0xFF2D9CDB, 0xFF27AE60, 0xFF3FB6A8, 0xFFEB5FA0, 0xFF6C7BFF, 0xFFC9971C, 0xFF8A93A6, 0xFF4C6272,
    ).map { it.toInt() }

    /** Цвет 0 (у импортированных) заменяется устойчивым по id. */
    fun color(color: Int, id: Long): Int = if (color != 0) color else palette[(id % (palette.size - 1)).toInt()]
}

private fun Paint.drawParts(c: Canvas, spec: String) {
    for (part in spec.split('|')) {
        val fill = part.startsWith("F:")
        style = if (fill) Paint.Style.FILL else Paint.Style.STROKE
        c.drawPath(SvgPath.parse(if (fill) part.substring(2) else part), this)
    }
}

private fun linePaint(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    this.color = color
    strokeWidth = width
    strokeCap = Paint.Cap.ROUND
    strokeJoin = Paint.Join.ROUND
}

class IconDrawable(private val name: String, color: Int, private val size: Int) : Drawable() {
    private val paint = linePaint(color, 1.8f)
    init { setBounds(0, 0, size, size) }
    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size
    override fun draw(canvas: Canvas) {
        canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
        paint.drawParts(canvas, Icons.ui[name] ?: Icons.category[name] ?: Icons.category.getValue("other"))
        canvas.restore()
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** Значок на цветном круге: цветной из [Art], для прежних имён — белый контур; [badge] — маленький кошелёк в углу, как в списках операций. */
class CircleIcon(private val name: String, color: Int, private val size: Int, private val badge: Boolean = false, private val photo: android.graphics.Bitmap? = null) : Drawable() {
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val fg = linePaint(-1, 1.8f)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG)
    private var empty = false
    init { setBounds(0, 0, size, size) }
    /** Круг без значка: категория ещё не выбрана. */
    fun blank() = apply { empty = true }
    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size
    override fun draw(canvas: Canvas) {
        val s = bounds.width().toFloat()
        canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.drawCircle(s / 2, s / 2, s / 2, bg)
        val pic = Art.all[name]
        if (photo != null) {
            val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            fill.shader = android.graphics.BitmapShader(photo, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP).apply {
                setLocalMatrix(android.graphics.Matrix().apply { setScale(s / photo.width, s / photo.height) })
            }
            canvas.drawCircle(s / 2, s / 2, s / 2, fill)
        } else if (empty) Unit
        else if (pic != null) Art.draw(canvas, pic, s)
        else {
            canvas.save()
            canvas.translate(s * 0.2f, s * 0.2f)
            canvas.scale(s * 0.6f / 24f, s * 0.6f / 24f)
            fg.drawParts(canvas, Icons.category[name] ?: Icons.ui[name] ?: Icons.category.getValue("other"))
            canvas.restore()
        }
        if (badge) {
            val r = s * 0.2f
            val x = s - r * 0.8f
            ring.color = C.CARD
            canvas.drawCircle(x, x, r * 1.25f, ring)
            ring.color = 0xFFD9682A.toInt()
            canvas.drawCircle(x, x, r, ring)
            canvas.translate(x - r * 0.7f, x - r * 0.7f)
            canvas.scale(r * 1.4f / 24f, r * 1.4f / 24f)
            fg.drawParts(canvas, Icons.category.getValue("wallet"))
        }
        canvas.restore()
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
