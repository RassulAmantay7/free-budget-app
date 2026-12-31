package com.rassul.budget

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.rassul.budget.core.model.BookError
import com.rassul.budget.ui.*
import java.time.LocalDate

/**
 * Окно приложения: стек экранов и нижняя панель. Всё состояние экранов (в том числе введённое
 * в формах) лежит в их Bundle — он переживает поворот и гибель процесса.
 */
class MainActivity : Activity() {
    val app get() = application as App
    val prefs by lazy { getSharedPreferences("ui", MODE_PRIVATE) }
    var today: LocalDate = LocalDate.now()
        private set

    private var stack = ArrayList<Bundle>()
    private var tabStates = Bundle()
    private var screen: Screen? = null

    private lateinit var frame: FrameLayout
    private lateinit var content: FrameLayout
    private lateinit var navHolder: FrameLayout
    private lateinit var bottom: View
    private var busy: View? = null
    private var snack: View? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        state?.getParcelableArrayList("stack", Bundle::class.java)?.let { stack = it }
        state?.getBundle("tabs")?.let { tabStates = it }
        if (stack.isEmpty()) stack.add(route("home"))

        val root = col().apply { setBackgroundColor(C.CARD) }
        content = FrameLayout(this)
        navHolder = FrameLayout(this)
        bottom = View(this)
        root.addView(content, lp(MATCH, 0, 1f))
        root.addView(navHolder, lp())
        root.addView(bottom, lp(MATCH, 0))
        frame = FrameLayout(this).apply { addView(root) }
        window.isNavigationBarContrastEnforced = false
        window.decorView.setBackgroundColor(C.CARD)
        frame.setOnApplyWindowInsetsListener { _, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val ime = insets.getInsets(WindowInsets.Type.ime())
            root.setPadding(bars.left, bars.top, bars.right, 0)
            bottom.layoutParams = bottom.layoutParams.apply { height = maxOf(bars.bottom, ime.bottom) }
            insets
        }
        setContentView(frame)
        render()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putParcelableArrayList("stack", stack)
        out.putBundle("tabs", tabStates)
    }

    override fun onResume() {
        super.onResume()
        if (today != LocalDate.now()) render()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        render()
    }

    fun route(name: String, fill: Bundle.() -> Unit = {}) = Bundle().apply { putString("r", name); fill() }

    fun push(name: String, fill: Bundle.() -> Unit = {}) { stack.add(route(name, fill)); hideKeyboard(); render() }

    fun replace(name: String, fill: Bundle.() -> Unit = {}) { stack[stack.lastIndex] = route(name, fill); hideKeyboard(); render() }

    fun pop() {
        if (stack.size > 1) stack.removeAt(stack.lastIndex)
        hideKeyboard()
        render()
    }

    /** Переход на вкладку нижней панели. */
    fun tab(name: String, fill: Bundle.() -> Unit = {}) {
        val st = tabStates.getBundle(name) ?: route(name).also { tabStates.putBundle(name, it) }
        st.fill()
        stack = arrayListOf(st)
        hideKeyboard()
        render()
    }

    /** Состояние экрана под текущим — туда пишет свой выбор экран-«диалог». */
    fun below(): Bundle? = stack.getOrNull(stack.size - 2)

    fun render() {
        today = LocalDate.now()
        var st = stack.last()
        val name = st.getString("r")!!
        if (app.book.wallets.isEmpty() && name in TABS) st = tabStates.getBundle("first") ?: route("first").also { tabStates.putBundle("first", it) }
        val s = createScreen(this, st)
        screen = s
        content.removeAllViews()
        content.setBackgroundColor(s.background)
        content.addView(s.view())
        navHolder.removeAllViews()
        val nav = st.getString("r") in TABS
        if (nav) navHolder.addView(navBar(st.getString("r")!!))
        bottom.setBackgroundColor(if (nav) C.NAV else C.BG)
    }

    private fun navBar(current: String): View {
        val bar = row().apply { setBackgroundColor(C.NAV); minimumHeight = dp(64) }
        fun item(id: String, icon: String, label: String) {
            val on = id == current
            val color = if (on) C.TEXT else C.SUB
            bar.addView(col().apply {
                gravity = Gravity.CENTER
                minimumHeight = dp(56)
                addView(image(IconDrawable(icon, color, dp(24))), lp(dp(24), dp(24)))
                addView(tv(label, 12f, color, on).apply {
                    // Подписи панели растут вместе со шрифтом, но не шире своей пятой части.
                    setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 11.5f * minOf(resources.configuration.fontScale, 1.15f))
                    maxLines = 1
                    gravity = Gravity.CENTER
                }, lp())
                contentDescription = label
                isSelected = on
                click { tab(id) }
            }, lp(0, WRAP, 1f))
        }
        item("home", "home", "Обзор")
        item("ops", "ops", "Операции")
        bar.addView(FrameLayout(this).apply {
            addView(View(context).apply {
                background = shape(C.GREEN, 26)
                elevation = dp(4).toFloat()
            }, FrameLayout.LayoutParams(dp(50), dp(50), Gravity.CENTER))
            addView(image(IconDrawable("plus", C.TEXT, dp(26))).apply { elevation = dp(5).toFloat() }, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
            contentDescription = "Добавить операцию"
            click(32) { push("edit") }
        }, lp(0, dp(60), 1f))
        item("wallets", "wallets", "Кошельки")
        item("profile", "profile", "Профиль")
        return bar
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (busy != null) return
        when {
            screen?.onBack() == true -> {}
            stack.size > 1 -> pop()
            stack.last().getString("r") != "home" -> tab("home")
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    private fun hideKeyboard() {
        currentFocus?.let {
            getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.hideSoftInputFromWindow(it.windowToken, 0)
            it.clearFocus()
        }
    }

    // --- Работа в фоне и сообщения ---

    /** [work] идёт в отдельном потоке, экран на это время закрыт заглушкой. */
    fun <T> background(label: String, work: () -> T, fail: (String) -> Unit = { message(it) }, done: (T) -> Unit) {
        busy?.let { frame.removeView(it) }
        val veil = col().apply {
            gravity = Gravity.CENTER
            setBackgroundColor(0xCC000000.toInt())
            isClickable = true
            addView(ProgressBar(context), lp(WRAP, WRAP))
            addView(tv(label).apply { setPadding(0, dp(12), 0, 0) }, lp(WRAP, WRAP))
        }
        busy = veil
        frame.addView(veil)
        Thread {
            var result: T? = null
            var error: String? = null
            try {
                result = work()
            } catch (e: Exception) {
                error = if (e is BookError || e is com.rassul.budget.core.importer.Csv.FormatError) e.message else "Не получилось: ${e.message ?: e.javaClass.simpleName}"
            } catch (e: OutOfMemoryError) {
                error = "Файл слишком большой"
            }
            runOnUiThread {
                if (!isDestroyed) {
                    frame.removeView(veil)
                    if (busy === veil) busy = null
                    @Suppress("UNCHECKED_CAST")
                    if (error == null) done(result as T) else fail(error)
                }
            }
        }.start()
    }

    fun message(text: String) {
        android.app.AlertDialog.Builder(this).setMessage(text).setPositiveButton("Понятно", null).show()
    }

    fun snackbar(text: String, action: String? = null, onAction: () -> Unit = {}) {
        snack?.let { frame.removeView(it) }
        val bar = row().apply {
            background = shape(0xFF3A3A3C.toInt(), 10)
            elevation = dp(8).toFloat()
            setPadding(dp(16), dp(4), dp(8), dp(4))
            minimumHeight = dp(56)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        bar.addView(tv(text, 15f), lp(0, WRAP, 1f))
        if (action != null) bar.addView(link(action) { frame.removeView(bar); onAction() }.apply { setPadding(dp(12), 0, dp(12), 0) })
        snack = bar
        val margin = dp(84) + (bottom.layoutParams?.height?.coerceAtLeast(0) ?: 0)
        frame.addView(bar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(dp(12), 0, dp(12), margin) })
        bar.postDelayed({ frame.removeView(bar) }, 5000)
    }

    // --- Выбор файлов ---
    fun openFile(code: Int) = pick(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), code)

    fun createFile(name: String, code: Int) =
        pick(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, name), code)

    private fun pick(i: Intent, code: Int) {
        try { startActivityForResult(i, code) } catch (e: android.content.ActivityNotFoundException) { message("На телефоне нет приложения для выбора файлов") }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri: Uri = data?.data ?: return
        if (resultCode == RESULT_OK) screen?.onFile(requestCode, uri)
    }

    companion object { private val TABS = setOf("home", "ops", "wallets", "profile") }
}
