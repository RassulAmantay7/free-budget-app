package com.rassul.budget.core.model

/**
 * Готовый набор категорий (FR-18) и подсказки для известных названий: значок, цвет, место в дереве.
 * В файле Money Lover нет ни значков, ни вложенности, поэтому импорт берёт их отсюда.
 */
object DefaultCategories {
    /** [install] = false — в готовый набор не входит, но при импорте узнаётся. */
    private class D(val name: String, val icon: String, val color: Long, val install: Boolean = true, val sub: List<D> = emptyList())
    private class Known(val d: D, val parent: String?, val rank: Int)

    private val expense = listOf(
        D("Покупки", "basket", 0xFF2F6F8F, sub = listOf(
            D("Продукты", "groceries", 0xFFE8505B), D("Личные предметы", "gadgets", 0xFF3FB6A8), D("Одежда", "shirt", 0xFFF2C12E),
            D("Макияж", "lipstick", 0xFFF7A6C4), D("Мед товары", "pills", 0xFF5B8DEF, false), D("Предметы быта", "washer", 0xFF7E8CA0))),
        D("Подарки и пожертвования", "giftbox", 0xFF00A98F),
        D("Питание вне дома", "burger", 0xFF6B4E9B),
        D("Здоровье и фитнесс", "medkit", 0xFFFFD9D6, sub = listOf(D("Фитнес", "dumbbell", 0xFFF2994A), D("Медицинский осмотр", "stethoscope", 0xFF8ED8E0))),
        D("Образование", "gradcap", 0xFF45B39C),
        D("Счета и коммунальные услуги", "receipt", 0xFF4A5560, sub = listOf(
            D("Арендные платы", "keys", 0xFF1F3A5F), D("Стирка", "laundry", 0xFFB9E3F5, false), D("Домашний интернет", "router", 0xFF8E6FD8),
            D("Другие счета", "papers", 0xFFF2C12E), D("Мобильный Интернет", "sim", 0xFF2D9CDB), D("Счет за воду", "drop", 0xFFD7F0FB),
            D("Счет за газ", "flame", 0xFF24506B), D("Счет за интернет", "globe", 0xFFBFE8D4), D("Счет за телевидение", "tvset", 0xFFE77FA8),
            D("Счет за телефон", "handset", 0xFFA5453B), D("Счет за электроэнергию", "bolt", 0xFF3B3F8C))),
        D("Инвестиции", "chart", 0xFFFFE3A3),
        D("Страховки", "umbrella", 0xFF16324A),
        D("Долги", "iou", 0xFFF0883E, false),
        D("Исходящий перевод", "wallet_out", 0xFFF9C9C2),
        D("Перерасчет", "calc", 0xFFF2C94C, false),
        D("Проценты по долгам", "percent", 0xFFC0392B, false),
        D("Прочие расходы", "boxes", 0xFF5D6D7E),
        D("Развлечения", "gamepad", 0xFF2AA5DE, sub = listOf(
            D("Коллекция", "gem", 0xFF27496D, false), D("Музыка", "vinyl", 0xFFF25B5B, false), D("Подписки", "heart", 0xFFFBD3DC, false),
            D("Путешествия", "suitcase", 0xFF56CCF2), D("Стриминговый сервис", "clapper", 0xFF7B5CD6))),
        D("Семья", "people", 0xFF9BD3A5, sub = listOf(
            D("Домашние животные", "dog", 0xFFA8DDE8), D("Домашние расходы", "broom", 0xFFEFA9D0), D("Обслуживание дома", "roller", 0xFFF5D06B))),
        D("Транспорт", "bus", 0xFFF2B63C, sub = listOf(D("Обслуживание транспорта", "wrench", 0xFF34495E))),
    )
    private val income = listOf(
        D("Зарплата", "banknotes", 0xFFF2C94C), D("Пересчитался", "calc", 0xFF45B39C, false), D("Прочие поступления", "parcel", 0xFF34607F),
        D("Беру в долг", "handcoin", 0xFF6FCF97, false), D("Возврат долга", "coinback", 0xFFE07A3F, false), D("Входящий перевод", "wallet_in", 0xFFCDE9F7),
    )

    private val known: Map<Pair<Kind, String>, Known> = HashMap<Pair<Kind, String>, Known>().apply {
        var rank = 0
        for ((kind, list) in listOf(Kind.EXPENSE to expense, Kind.INCOME to income)) for (d in list) {
            put(kind to foldName(d.name), Known(d, null, rank++))
            for (s in d.sub) put(kind to foldName(s.name), Known(s, d.name, rank++))
        }
    }

    /** Значки сборки 0.1: по ним видно, что пользователь вид категории не менял. */
    private val oldIcons = setOf("food", "bill", "home", "phone", "net", "power", "water", "gas", "tv", "cart", "cloth", "bag", "family", "pet",
        "car", "health", "sport", "study", "fun", "travel", "gift", "shield", "invest", "other", "salary", "transfer")

    fun install(book: Book): Book {
        var b = book
        for ((kind, list) in listOf(Kind.EXPENSE to expense, Kind.INCOME to income)) for (d in list) if (d.install) {
            val pid = b.nextId
            b = b.addCategory(kind, d.name, null, d.icon, d.color.toInt())
            for (s in d.sub) if (s.install) b = b.addCategory(kind, s.name, pid, s.icon, s.color.toInt())
        }
        return ranked(b)
    }

    /** Вид для категории по названию; незнакомое название — null. */
    private fun find(kind: Kind, name: String): Known? = foldName(name).let { n ->
        known[kind to n] ?: if (kind == Kind.EXPENSE && n.startsWith("подпис")) Known(D(name, "heart", 0xFFFBD3DC), null, Int.MAX_VALUE) else null
    }

    /**
     * Даёт известным категориям цветной значок и место в дереве, если пользователь их ещё не трогал:
     * новым из импорта (значок и цвет не заданы) и категориям сборки 0.1. Повторный вызов ничего не меняет.
     */
    fun refresh(book: Book): Book {
        var b = book
        for (c in book.categories.values) {
            if (c.systemKey != null || c.icon !in oldIcons) continue
            val k = find(c.kind, c.name) ?: continue
            val n = c.copy(icon = k.d.icon, color = k.d.color.toInt())
            val parent = k.parent?.let { p -> b.categories.values.firstOrNull { it.kind == c.kind && it.parentId == null && it.id != c.id && foldName(it.name) == foldName(p) } }
            if (c.parentId == null && parent != null) {
                val moved = n.copy(parentId = parent.id)
                b = try { b.editCategory(moved) } catch (e: BookError) { b.editCategory(n) } // есть свои подкатегории или занято название
            } else b = b.editCategory(n)
        }
        return if (b === book) book else ranked(b)
    }

    /** Порядок как в готовом наборе; свои категории — после знакомых. */
    private fun ranked(b: Book): Book {
        val order = b.categories.values.sortedWith(compareBy({ find(it.kind, it.name)?.rank ?: Int.MAX_VALUE }, { it.sort }, { it.id }))
        return b.copy(categories = b.categories + order.mapIndexed { i, c -> c.id to c.copy(sort = i) })
    }
}
