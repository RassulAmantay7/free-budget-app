package com.rassul.budget.ui

import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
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

    override fun view(): View {
        val list = a.col()
        fun fill() {
            list.removeAllViews()
            val q = foldName(st.getString("q", ""))
            val all = cats(kind)
            val children = all.filter { it.parentId != null }.groupBy { it.parentId!! }
            var shown = 0
            for (p in all.filter { it.parentId == null }) {
                val self = q in foldName(p.name)
                val subs = children[p.id].orEmpty().filter { self || q in foldName(it.name) }
                if (!self && subs.isEmpty()) continue
                val block = a.col().apply { setBackgroundColor(C.CARD) }
                block.addView(row(p, false, false), lp())
                subs.forEachIndexed { i, c -> block.addView(row(c, true, i == subs.lastIndex), lp()) }
                list.addView(block, lp().margins(a, b = 8))
                shown++
            }
            if (shown == 0) list.addView(a.tv(if (all.isEmpty()) "Категорий пока нет. Нажмите «+»." else "Ничего не найдено", 15f, C.SUB).apply {
                gravity = Gravity.CENTER; setPadding(a.dp(24), a.dp(32), a.dp(24), a.dp(32))
            }, lp())
        }
        val head = a.col().apply { setBackgroundColor(C.CARD); setPadding(a.dp(16), 0, a.dp(16), a.dp(8)) }
        head.addView(a.chips(listOf("Расход", "Доход"), st.getInt("kind")) { st.putInt("kind", it); st.remove("sy"); a.render() }, lp())
        head.addView(a.input(st.getString("q", ""), "Поиск категории", InputType.TYPE_CLASS_TEXT) { st.putString("q", it); fill() }, lp())
        fill()
        return a.col().apply {
            addView(a.topBar(if (pick) "Выбор категории" else "Категории", { a.pop() },
                a.iconBtn("plus", "Новая категория") { a.push("cat") { putInt("kind", st.getInt("kind")) } }), lp())
            addView(head, lp())
            addView(scroll(list), lp(MATCH, 0, 1f))
        }
    }

    private fun row(c: Category, child: Boolean, last: Boolean): View = a.row().apply {
        minimumHeight = a.dp(56)
        setPadding(a.dp(16), 0, a.dp(16), 0)
        if (child) addView(TreeLine(a, last), lp(a.dp(36), MATCH))
        addView(a.image(catIcon(c, if (child) 30 else 36)), lp(WRAP, WRAP).margins(a, r = 14))
        addView(a.tv(c.name, if (child) 15f else 16f, bold = !child).apply { setPadding(0, a.dp(8), 0, a.dp(8)) }, lp(0, WRAP, 1f))
        if (pick && a.below()?.getLong("cat") == c.id) {
            addView(a.image(IconDrawable("check", C.GREEN, a.dp(22))))
            isSelected = true
        }
        contentDescription = if (child) "Подкатегория ${c.name}" else c.name
        click { if (pick) { a.below()?.putLong("cat", c.id); a.pop() } else a.push("cat") { putLong("id", c.id) } }
    }
}

private class TreeLine(a: MainActivity, val last: Boolean) : View(a) {
    private val p = android.graphics.Paint().apply { color = 0xFF55555A.toInt(); strokeWidth = a.dp(2).toFloat() }
    override fun onDraw(c: android.graphics.Canvas) {
        val x = context.dp(17).toFloat()
        c.drawLine(x, 0f, x, if (last) height / 2f else height.toFloat(), p)
        c.drawLine(x, height / 2f, width - context.dp(6).toFloat(), height / 2f, p)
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
        if (old == null) body.addView(a.chips(listOf("Расход", "Доход"), st.getInt("kind")) {
            st.putInt("kind", it); st.putLong("parent", 0); a.render()
        }, lp().margins(a, b = 12))

        val preview = a.image(CircleIcon(st.getString("icon")!!, st.getInt("color"), a.dp(56)))
        body.addView(preview, lp(a.dp(56), a.dp(56)).apply { gravity = Gravity.CENTER_HORIZONTAL })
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
        body.addView(a.tv("Значок", 13f, C.SUB), lp().margins(a, t = 16))
        body.addView(grid().apply {
            for (icon in Icons.category.keys) {
                val on = icon == st.getString("icon")
                addView(ImageView(a).apply {
                    setImageDrawable(CircleIcon(icon, if (on) st.getInt("color") else 0xFF48484A.toInt(), a.dp(38)))
                    scaleType = ImageView.ScaleType.CENTER
                    if (on) background = a.shape(0xFF5A5A5E.toInt(), 26)
                    contentDescription = "Значок: ${Icons.categoryNames[icon]}"
                    isSelected = on
                    click(26) { st.putString("icon", icon); a.render() }
                }, a.dp(52), a.dp(52))
            }
        }, lp())
        body.addView(a.tv("Цвет", 13f, C.SUB), lp().margins(a, t = 12))
        body.addView(grid().apply {
            Icons.palette.forEachIndexed { i, color ->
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
            if (old == null) a.below()?.takeIf { it.getString("r") == "edit" }?.let { it.putLong("cat", newId); a.pop() }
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
