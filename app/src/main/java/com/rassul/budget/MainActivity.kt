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
        if (state == null) follow(intent)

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
        val stale = stack.last().getString("r") in LIVE // за время отсутствия могло наступить напоминание
        if (today != LocalDate.now() || runRules() || stale) render()
        // копия, если пора, и будильник: после обновления или сбоя он мог пропасть
        Thread { app.notices.schedule(); if (app.copies.run(LocalDate.now()) || app.copies.error != null) app.notices.push() }.start()
    }

    override fun onStop() {
        super.onStop()
        Thread { app.notices.push() }.start()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (busy == null && follow(intent)) render()
    }

    /** Переход из уведомления к его записи. */
    private fun follow(i: Intent?): Boolean {
        val name = i?.getStringExtra("route")?.takeIf { it in FROM_NOTICE } ?: return false
        i.removeExtra("route")
        stack = arrayListOf(tabStates.getBundle("home") ?: route("home").also { tabStates.putBundle("home", it) }, route(name) { putLong("id", i.getLongExtra("id", 0)) })
        return true
    }

    /** Первый раз — системный вопрос, дальше — настройки уведомлений телефона. */
    fun askNotices() {
        if (app.notices.allowed) return
        if (!prefs.getBoolean("askedNotices", false)) {
            prefs.edit().putBoolean("askedNotices", true).apply()
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        } else startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName))
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) = render()

    /** Записывает наступившие регулярные операции; true — что-то создано. */
    private fun runRules(allowed: Set<Long> = emptySet()): Boolean {
        val result = app.runRules(LocalDate.now(), allowed)
        if (result.created > 0) frame.postDelayed({ if (!isDestroyed) snackbar("Записано регулярных операций: ${result.created}") }, 100)
        val wait = result.issues.filter { it.ask > 0 }
        // спрашиваем один раз в день; отказ виден на экране правил
        if (wait.isNotEmpty() && app.askedRules != LocalDate.now()) {
            app.askedRules = LocalDate.now()
            frame.post {
                if (!isDestroyed) android.app.AlertDialog.Builder(this)
                    .setMessage("Создать операций: ${wait.sumOf { it.ask }}? Проверьте дату на телефоне")
                    .setNegativeButton("Нет", null)
                    .setPositiveButton("Да") { _, _ -> if (runRules(wait.mapTo(HashSet()) { it.ruleId })) render() }
                    .show()
            }
        }
        return result.created > 0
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
        if (app.ranRules != today) runRules()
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
        if (nav) content.addView(fab(), FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(16), dp(16)) })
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
        item("wallets", "purse", "Кошельки")
        item("budgets", "budgets", "Бюджеты")
        item("profile", "profile", "Профиль")
        return bar
    }

    private fun fab(): View = FrameLayout(this).apply {
        background = shape(C.GREEN, 28)
        elevation = dp(6).toFloat()
        addView(image(IconDrawable("plus", C.TEXT, dp(28))), FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER))
        contentDescription = "Добавить операцию"
        click(28) { push("edit") }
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
        val margin = dp(if (stack.lastOrNull()?.getString("r") in TABS) 144 else 84) + (bottom.layoutParams?.height?.coerceAtLeast(0) ?: 0)
        frame.addView(bar, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(dp(12), 0, dp(12), margin) })
        bar.postDelayed({ frame.removeView(bar) }, 5000)
    }

    // --- Выбор файлов ---
    fun pickPhoto(code: Int) = pick(
        if (android.os.Build.VERSION.SDK_INT >= 33) Intent(android.provider.MediaStore.ACTION_PICK_IMAGES)
        else Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), code)

    fun openFile(code: Int) = pick(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), code)

    fun createFile(name: String, code: Int) =
        pick(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, name), code)

    fun pickFolder(code: Int) = pick(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), code)

    private fun pick(i: Intent, code: Int) {
        try { startActivityForResult(i, code) } catch (e: android.content.ActivityNotFoundException) { message("На телефоне нет приложения для выбора файлов") }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri: Uri = data?.data ?: return
        if (resultCode == RESULT_OK) screen?.onFile(requestCode, uri)
    }

    companion object {
        val TABS = setOf("home", "ops", "wallets", "budgets", "profile")
        private val LIVE = setOf("home", "reminders", "backup")
        private val FROM_NOTICE = setOf("reminder", "rule", "budget", "backup")
    }
}
