package com.rassul.budget.ui

import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.GridLayout
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import com.rassul.budget.MainActivity
import com.rassul.budget.core.model.BookError
import com.rassul.budget.core.model.Category
import com.rassul.budget.core.model.Kind
import com.rassul.budget.core.model.foldName

private fun Screen.cats(kind: Kind): List<Category> =
    book.categories.values.filter { it.kind == kind && it.systemKey == null }.sortedWith(compareBy<Category> { it.sort }.thenBy { it.id })

/** Выбор категории ([st] pick) и экран «Категории». */
class CategoriesScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    private val pick get() = st.getBoolean("pick")
    private val kind get() = if (st.getInt("kind") == 1) Kind.INCOME else Kind.EXPENSE
    private val finding get() = st.getBoolean("find")
    /** Выбор для бюджета: только расходы и строка «Все расходы». */
    private val expensesOnly get() = st.getBoolean("only")

    override fun view(): View {
        val list = a.col()
        fun fill() {
            list.removeAllViews()
            val q = if (finding) foldName(st.getString("q", "")) else ""
            val all = cats(kind)
            val children = all.filter { it.parentId != null }.groupBy { it.parentId!! }
            if (!finding) list.addView(newRow(), lp().margins(a, b = 8))
            if (!finding && expensesOnly) list.addView(allRow(), lp().margins(a, b = 8))
            var shown = 0
            for (p in all.filter { it.parentId == null }) {
                val self = q in foldName(p.name)
                val subs = children[p.id].orEmpty().filter { self || q in foldName(it.name) }
                if (!self && subs.isEmpty()) continue
                val block = a.col().apply { setBackgroundColor(C.CARD) }
                block.addView(a.line(65))
                block.addView(row(p, false, false), lp())
                subs.forEachIndexed { i, c -> block.addView(row(c, true, i == subs.lastIndex), lp()) }
                list.addView(block, lp().margins(a, b = 8))
                shown++
            }
            if (shown == 0) list.addView(a.tv(if (all.isEmpty()) "Категорий пока нет." else "Ничего не найдено", 15f, C.SUB).apply {
                gravity = Gravity.CENTER; setPadding(a.dp(24), a.dp(32), a.dp(24), a.dp(32))
            }, lp())
        }
        fill()
        return a.col().apply {
            addView(if (finding) searchBar(::fill) else a.topBar(if (pick) "Выберите категорию" else "Категории", { a.pop() },
                a.iconBtn("search", "Поиск") { st.putBoolean("find", true); st.remove("sy"); a.render() }), lp())
            if (!expensesOnly) addView(tabs(), lp())
            addView(scroll(list), lp(MATCH, 0, 1f))
        }
    }

    override fun onBack(): Boolean {
        if (!finding) return false
        closeSearch()
        return true
    }

    private fun closeSearch() {
        st.putBoolean("find", false); st.remove("q"); st.remove("sy")
        a.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(a.window.decorView.windowToken, 0)
        a.render()
    }

    private fun searchBar(fill: () -> Unit): View = a.row().apply {
        setBackgroundColor(C.CARD)
        minimumHeight = a.dp(56)
        setPadding(a.dp(4), 0, a.dp(4), 0)
        addView(a.iconBtn("back", "Закрыть поиск") { closeSearch() })
        val field = a.input(st.getString("q", ""), "Поиск категории", InputType.TYPE_CLASS_TEXT) { st.putString("q", it); fill() }
        field.background = null
        addView(field, lp(0, WRAP, 1f).margins(a, l = 8))
        if (st.getString("q", "").isEmpty()) field.post {
            field.requestFocus()
            a.getSystemService(InputMethodManager::class.java)?.showSoftInput(field, 0)
        }
    }

    private fun tabs(): View = a.col().apply {
        setBackgroundColor(C.CARD)
        addView(a.line())
        addView(a.row().apply {
            listOf("Расход", "Доход").forEachIndexed { i, text ->
                val on = i == st.getInt("kind")
                addView(FrameLayout(a).apply {
                    addView(a.tv(text.uppercase(), 14f, if (on) C.TEXT else C.SUB, true).apply {
                        gravity = Gravity.CENTER
                        minHeight = a.dp(48)
                    }, FrameLayout.LayoutParams(MATCH, WRAP))
                    if (on) addView(View(a).apply { background = a.shape(C.TEXT, 2) }, FrameLayout.LayoutParams(a.dp(48), a.dp(3), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
                    contentDescription = text
                    isSelected = on
                    click { st.putInt("kind", i); st.remove("sy"); a.render() }
                }, lp(0, WRAP, 1f))
            }
        })
        addView(a.line())
    }

    private fun allRow(): View = a.row().apply {
        setBackgroundColor(C.CARD)
        minimumHeight = a.dp(56)
        setPadding(a.dp(16), 0, a.dp(16), 0)
        addView(a.image(walletIcon(null, 32)), lp(WRAP, WRAP).margins(a, r = 17))
        addView(a.tv("Все расходы", 16f), lp(0, WRAP, 1f))
        if (a.below()?.let { it.containsKey("cat") && it.getLong("cat") == 0L } == true) {
            addView(a.image(IconDrawable("check", C.GREEN, a.dp(22))))
            isSelected = true
        }
        click { a.below()?.putLong("cat", 0); a.pop() }
    }

    private fun newRow(): View = a.row().apply {
        setBackgroundColor(C.CARD)
        minimumHeight = a.dp(52)
        setPadding(a.dp(21), 0, a.dp(16), 0)
        addView(FrameLayout(a).apply {
            addView(View(a).apply { background = a.shape(C.GREEN, 9) }, FrameLayout.LayoutParams(a.dp(18), a.dp(18), Gravity.CENTER))
            addView(a.image(IconDrawable("plus", C.CARD, a.dp(14))), FrameLayout.LayoutParams(a.dp(14), a.dp(14), Gravity.CENTER))
        }, lp(a.dp(18), a.dp(18)).margins(a, r = 26))
        addView(a.tv("НОВАЯ КАТЕГОРИЯ", 14f, C.GREEN, true), lp(0, WRAP, 1f))
        contentDescription = "Новая категория"
        click { a.push("cat") { putInt("kind", st.getInt("kind")); putBoolean("only", expensesOnly) } }
    }

    private fun row(c: Category, child: Boolean, last: Boolean): View = a.row().apply {
        minimumHeight = a.dp(52)
        setPadding(a.dp(16), 0, a.dp(16), 0)
        // значки: родитель 32 dp с центром 32 dp, подкатегория 26 dp с центром 43 dp, названия вровень
        if (child) addView(TreeLine(a, last), lp(a.dp(14), MATCH))
        addView(a.image(catIcon(c, if (child) 26 else 32)), lp(WRAP, WRAP).margins(a, r = if (child) 9 else 17))
        addView(a.tv(c.name, 16f).apply { setPadding(0, a.dp(8), 0, a.dp(8)) }, lp(0, WRAP, 1f))
        if (pick && a.below()?.getLong("cat") == c.id) {
            addView(a.image(IconDrawable("check", C.GREEN, a.dp(22))))
            isSelected = true
        }
        contentDescription = if (child) "Подкатегория ${c.name}" else c.name
        click { if (pick) { a.below()?.putLong("cat", c.id); a.pop() } else a.push("cat") { putLong("id", c.id) } }
    }
}

private class TreeLine(a: MainActivity, val last: Boolean) : View(a) {
    private val p = android.graphics.Paint().apply { color = 0xFF55555A.toInt(); strokeWidth = a.dp(1).toFloat() }
    override fun onDraw(c: android.graphics.Canvas) {
        val x = context.dp(1).toFloat()
        c.drawLine(x, 0f, x, if (last) height / 2f else height.toFloat(), p)
        c.drawLine(x, height / 2f, x + context.dp(10), height / 2f, p)
    }
}

/** «Выбор иконки»: сетка по 6; выбранный значок и его цвет круга уходят в правку категории под этим экраном. */
class IconPickerScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    override fun view(): View {
        val current = a.below()?.getString("icon")
        val body = a.col().apply { setBackgroundColor(C.CARD); setPadding(a.dp(8), a.dp(8), a.dp(8), a.dp(8)) }
        for (line in Art.all.entries.chunked(6)) body.addView(a.row().apply {
            for ((id, pic) in line) addView(FrameLayout(a).apply {
                val on = id == current
                if (on) addView(View(a).apply { background = a.shape(C.TEXT, 26) }, FrameLayout.LayoutParams(a.dp(50), a.dp(50), Gravity.CENTER))
                addView(a.image(CircleIcon(id, pic.color, a.dp(44))), FrameLayout.LayoutParams(a.dp(44), a.dp(44), Gravity.CENTER))
                contentDescription = "Значок: ${pic.title}"
                isSelected = on
                click(26) {
                    a.below()?.apply { putString("icon", id); putInt("color", pic.color); remove("photo") }
                    a.pop()
                }
            }, lp(0, a.dp(70), 1f))
            repeat(6 - line.size) { addView(View(a), lp(0, 1, 1f)) }
        }, lp())
        return page(a.topBar("Выбор иконки", { a.pop() }), body)
    }
}

/** Создание и правка категории, удаление и объединение. */
class CategoryScreen(a: MainActivity, st: Bundle) : Screen(a, st) {
    private val id get() = st.getLong("id")

    private fun init() {
        if (st.containsKey("name")) return
        val c = book.categories[id]
        st.putString("name", c?.name ?: "")
        st.putLong("parent", c?.parentId ?: 0)
        st.putString("icon", c?.icon ?: "other")
        st.putInt("color", c?.let { Icons.color(it.color, it.id) } ?: Icons.palette[0])
        if (c != null) st.putInt("kind", if (c.kind == Kind.INCOME) 1 else 0)
    }

    override fun view(): View {
        init()
        val kind = if (st.getInt("kind") == 1) Kind.INCOME else Kind.EXPENSE
        val old = book.categories[id]
        val body = a.col().apply { setBackgroundColor(C.CARD); setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(24)) }
        if (old == null && !st.getBoolean("only")) body.addView(a.chips(listOf("Расход", "Доход"), st.getInt("kind")) {
            st.putInt("kind", it); st.putLong("parent", 0); a.render()
        }, lp().margins(a, b = 12))

        val icon = st.getString("icon")!!
        body.addView(a.col().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            addView(a.image(CircleIcon(icon, st.getInt("color"), a.dp(72))), lp(a.dp(72), a.dp(72)))
            addView(a.tv("Сменить значок", 14f, C.GREEN, true), lp(WRAP, WRAP).margins(a, t = 6))
            contentDescription = "Значок: ${Art.all[icon]?.title ?: Icons.categoryNames[icon]}. Сменить значок"
            click(8) { a.push("icons") }
        }, lp(WRAP, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL })
        val name = Field(a, "Название", st.getString("name")!!, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) { st.putString("name", it) }
        body.addView(name.view, lp().margins(a, t = 8))

        val parent = book.categories[st.getLong("parent")]
        body.addView(a.tv("Родительская категория", 13f, C.SUB), lp().margins(a, t = 8))
        body.addView(a.link(parent?.name ?: "Нет (верхний уровень)", C.TEXT) {
            a.sheet("Родительская категория", listOf(Item("Нет (верхний уровень)", checked = parent == null) { st.putLong("parent", 0); a.render() }) +
                cats(kind).filter { it.parentId == null && it.id != id }.map { p ->
                    Item(p.name, catIcon(p, 30), checked = p.id == parent?.id) { st.putLong("parent", p.id); a.render() }
                })
        }.apply { gravity = Gravity.CENTER_VERTICAL; background = a.shape(C.PRESS, 10); setPadding(a.dp(12), 0, a.dp(12), 0) }, lp())

        val columns = (minOf(a.resources.configuration.screenWidthDp, 600) - 32) / 52
        fun grid() = GridLayout(a).apply { columnCount = columns }
        body.addView(a.tv("Цвет", 13f, C.SUB), lp().margins(a, t = 12))
        body.addView(grid().apply {
            val own = Art.all[st.getString("icon")]?.color
            (Icons.palette.toList() + listOfNotNull(own)).distinct().forEachIndexed { i, color ->
                val on = color == st.getInt("color")
                addView(FrameLayout(a).apply {
                    addView(View(a).apply { background = a.shape(color, 18) }, FrameLayout.LayoutParams(a.dp(36), a.dp(36), Gravity.CENTER))
                    if (on) addView(a.image(IconDrawable("check", C.TEXT, a.dp(20))), FrameLayout.LayoutParams(a.dp(20), a.dp(20), Gravity.CENTER))
                    contentDescription = "Цвет ${i + 1}"
                    isSelected = on
                    click(26) { st.putInt("color", color); a.render() }
                }, a.dp(52), a.dp(52))
            }
        }, lp())

        fun save() {
            val n = st.getString("name")!!
            val p = st.getLong("parent").takeIf { it != 0L }
            val icon = st.getString("icon")!!
            val color = st.getInt("color")
            val newId = book.nextId
            try {
                a.app.change {
                    if (old == null) it.addCategory(kind, n, p, icon, color)
                    else it.editCategory(old.copy(name = n, parentId = p, icon = icon, color = color))
                }
            } catch (e: BookError) { name.error(e.message); return }
            // созданная из выбора категория сразу выбирается в форме операции
            a.pop()
            if (old == null) a.below()?.takeIf { it.getString("r") in setOf("edit", "budget", "rule") }?.let { it.putLong("cat", newId); a.pop() }
        }
        body.addView(a.button("Сохранить") { save() }, lp().margins(a, t = 20))
        if (old != null) {
            body.addView(a.button("Объединить с другой", false) { merge(old, "Объединить «${old.name}» с…") }, lp().margins(a, t = 12))
            body.addView(a.button("Удалить категорию", false, C.RED) { delete(old) }, lp().margins(a, t = 12))
        }
        return page(a.topBar(if (old == null) "Новая категория" else "Категория", { a.pop() }), body)
    }

    private fun subtree(c: Category) = book.categories.values.filter { it.id == c.id || it.parentId == c.id }.mapTo(HashSet()) { it.id }

    private fun merge(c: Category, title: String) {
        val gone = subtree(c)
        val targets = cats(c.kind).filter { it.id !in gone }
        if (targets.isEmpty()) return a.message("Нет другой категории того же вида")
        val count = book.txns.values.count { it.categoryId in gone }
        a.sheet(title, targets.map { t ->
            Item(t.name, catIcon(t, 30), t.parentId?.let { book.categories[it]?.name }) {
                a.ask("Перенести в «${t.name}»?", "Будет перенесено: ${ops(count)}. Категория «${c.name}»" +
                    (if (gone.size > 1) " и её подкатегории" else "") + " исчезнет.", "Перенести") {
                    try { a.app.change { it.mergeCategory(c.id, t.id) }; a.pop() } catch (e: BookError) { a.message(e.message!!) }
                }
            }
        })
    }

    private fun delete(c: Category) {
        val gone = subtree(c)
        val count = book.txns.values.count { it.categoryId in gone }
        fun drop() {
            try { a.app.change { it.deleteCategoryWithTxns(c.id) }; a.pop() } catch (e: BookError) { a.message(e.message!!) }
        }
        val subs = if (gone.size > 1) " Вместе с ней удалятся подкатегории (${gone.size - 1})." else ""
        if (count == 0) a.ask("Удалить «${c.name}»?", "Операций в ней нет.$subs", "Удалить", ::drop)
        else a.sheet("«${c.name}»: ${ops(count)}", listOf(
            Item("Перенести в другую категорию", IconDrawable("transfer", C.TEXT, a.dp(24))) { merge(c, "Перенести операции в…") },
            Item("Удалить вместе с операциями", IconDrawable("trash", C.RED, a.dp(24)), "Удалится: ${ops(count)}") {
                a.ask("Удалить категорию и операции?", "Будет удалено: ${ops(count)}. Отменить это нельзя.$subs", "Удалить", ::drop)
            },
        ))
    }
}
