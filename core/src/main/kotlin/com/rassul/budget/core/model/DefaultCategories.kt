package com.rassul.budget.core.model

/** Готовый набор категорий для первого запуска (FR-18). */
object DefaultCategories {
    private class D(val name: String, val icon: String, val color: Long, val sub: List<Pair<String, String>> = emptyList())

    private val expense = listOf(
        D("Питание вне дома", "food", 0xFFE8505B),
        D("Счета и коммунальные услуги", "bill", 0xFF5B8DEF, listOf("Арендные платы" to "home", "Счет за телефон" to "phone",
            "Мобильный Интернет" to "phone", "Домашний интернет" to "net", "Счет за электроэнергию" to "power", "Счет за воду" to "water",
            "Счет за газ" to "gas", "Счет за телевидение" to "tv", "Другие счета" to "bill")),
        D("Покупки", "cart", 0xFFF2994A, listOf("Продукты" to "cart", "Одежда" to "cloth", "Личные предметы" to "bag", "Предметы быта" to "bag")),
        D("Семья", "family", 0xFFBB6BD9, listOf("Обслуживание дома" to "home", "Домашние расходы" to "home", "Домашние животные" to "pet")),
        D("Транспорт", "car", 0xFF2D9CDB, listOf("Обслуживание транспорта" to "car")),
        D("Здоровье и фитнесс", "health", 0xFF27AE60, listOf("Медицинский осмотр" to "health", "Фитнес" to "sport")),
        D("Образование", "study", 0xFF3FB6A8),
        D("Развлечения", "fun", 0xFFEB5FA0),
        D("Путешествия", "travel", 0xFF56CCF2),
        D("Подарки и пожертвования", "gift", 0xFFFF7A8A),
        D("Страховки", "shield", 0xFF6C7BFF),
        D("Инвестиции", "invest", 0xFFE2B33C),
        D("Прочие расходы", "other", 0xFF8A93A6),
    )
    private val income = listOf(
        D("Зарплата", "salary", 0xFF27AE60), D("Входящий перевод", "transfer", 0xFF2D9CDB), D("Прочие поступления", "other", 0xFF8A93A6),
    )

    fun install(book: Book): Book {
        var b = book
        for ((kind, list) in listOf(Kind.EXPENSE to expense, Kind.INCOME to income)) for (d in list) {
            val pid = b.nextId
            b = b.addCategory(kind, d.name, null, d.icon, d.color.toInt())
            for ((n, icon) in d.sub) b = b.addCategory(kind, n, pid, icon, d.color.toInt())
        }
        return b
    }
}
