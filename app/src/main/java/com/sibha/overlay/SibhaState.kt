package com.sibha.overlay

import android.content.Context
import java.util.concurrent.CopyOnWriteArraySet

object SibhaState {
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    fun count(context: Context): Int = Prefs.count(context)

    fun target(context: Context): Int = Prefs.target(context)

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun setCount(context: Context, value: Int) {
        Prefs.setCount(context, value.coerceAtLeast(0))
        notifyChanged()
    }

    fun increment(context: Context): Boolean {
        val next = Prefs.count(context) + 1
        setCount(context, next)
        val t = Prefs.target(context)
        return t > 0 && next % t == 0
    }

    fun decrement(context: Context) {
        setCount(context, Prefs.count(context) - 1)
    }

    fun reset(context: Context) {
        setCount(context, 0)
    }

    fun setTarget(context: Context, value: Int) {
        Prefs.setTarget(context, value)
        notifyChanged()
    }

    private fun notifyChanged() {
        listeners.forEach { it() }
    }
}
