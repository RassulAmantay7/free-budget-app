package com.rassul.budget.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Горизонтальный листатель без androidx: страница едет за пальцем, соседняя видна через тёмный промежуток.
 * Держит не больше трёх страниц; соседние строятся после показа текущей. [onSelect] — куда начали листать.
 */
class Pager(context: Context, private val count: Int, start: Int, private val make: (Int) -> View, private val onSelect: (Int) -> Unit) : FrameLayout(context) {
    var current = start
        private set
    private val pages = HashMap<Int, View>()
    private val gap = context.dp(8)
    // чуть больше порога графиков: вложенный горизонтальный жест успевает забрать касание себе
    private val slop = ViewConfiguration.get(context).scaledTouchSlop * 3 / 2
    private var shift = 0f
    private var target = -1
    private var side = 0
    private var anim: ValueAnimator? = null
    private var downX = 0f
    private var downY = 0f
    private var anchor = 0f
    private var dragging = false
    private var velocity: VelocityTracker? = null

    private val prefetch = Runnable {
        if (anim != null) return@Runnable
        keep(current - 1, current, current + 1)
        for (i in intArrayOf(current - 1, current + 1)) if (i in 0 until count) page(i)
        place()
    }

    init {
        setBackgroundColor(0xFF161618.toInt())
        page(current)
        place()
        postDelayed(prefetch, 32)
    }

    private fun page(i: Int): View = pages.getOrPut(i) {
        make(i).also {
            if (it.background == null) it.setBackgroundColor(C.BG)
            it.visibility = INVISIBLE
            addView(it, LayoutParams(MATCH, MATCH))
        }
    }

    private fun keep(vararg which: Int) {
        pages.keys.filter { it !in which }.forEach { removeView(pages.remove(it)) }
    }

    private fun place() {
        for ((i, v) in pages) {
            val slot = when {
                i == current -> 0
                i == target -> side
                target < 0 && shift != 0f && i == current + 1 -> 1
                target < 0 && shift != 0f && i == current - 1 -> -1
                else -> null
            }
            v.visibility = if (slot == null) INVISIBLE else VISIBLE
            v.translationX = if (slot == null) 0f else slot * (width + gap) + shift
        }
    }

    /** Переход по нажатию на вкладку: с анимацией, даже если страница далеко. */
    fun go(i: Int) {
        anim?.end()
        if (i == current || i !in 0 until count) return
        settle(i)
    }

    private fun settle(to: Int) {
        var end = 0f
        if (to != current) {
            target = to
            side = if (to > current) 1 else -1
            keep(current, to)
            page(to)
            end = -side * (width + gap).toFloat()
            onSelect(to)
        }
        if (width == 0) { commit(); return }
        place()
        anim = ValueAnimator.ofFloat(shift, end).apply {
            duration = 250
            interpolator = DecelerateInterpolator()
            addUpdateListener { shift = it.animatedValue as Float; place() }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) = commit()
            })
            start()
        }
    }

    private fun commit() {
        if (target >= 0) current = target
        target = -1
        side = 0
        shift = 0f
        anim = null
        place()
        removeCallbacks(prefetch)
        postDelayed(prefetch, 32)
    }

    override fun dispatchTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            anim?.end()
            velocity?.recycle()
            velocity = VelocityTracker.obtain()
            downX = e.x
            downY = e.y
            dragging = false
        }
        velocity?.addMovement(e)
        return super.dispatchTouchEvent(e)
    }

    private fun detect(e: MotionEvent) {
        val dx = e.x - downX
        if (abs(dx) > slop && abs(dx) > 1.2f * abs(e.y - downY)) {
            dragging = true
            anchor = downX + if (dx > 0) slop else -slop
            parent?.requestDisallowInterceptTouchEvent(true)
        }
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_MOVE && !dragging) detect(e)
        return dragging
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) detect(e)
                if (dragging) {
                    val d = e.x - anchor
                    val next = if (d < 0) current + 1 else current - 1
                    if (next in 0 until count) { page(next); shift = d } else shift = d * 0.25f
                    place()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                var dir = 0
                if (e.actionMasked == MotionEvent.ACTION_UP) {
                    velocity?.computeCurrentVelocity(1000)
                    val v = velocity?.xVelocity ?: 0f
                    dir = if (abs(v) > context.dp(400)) {
                        if (v < 0 && shift < 0) 1 else if (v > 0 && shift > 0) -1 else 0
                    } else if (abs(shift) > width / 2f) { if (shift < 0) 1 else -1 } else 0
                }
                settle(if (current + dir in 0 until count) current + dir else current)
            }
        }
        return true
    }
}
