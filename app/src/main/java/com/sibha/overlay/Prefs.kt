package com.sibha.overlay

import android.content.Context

object Prefs {
    private const val NAME = "sibha"
    private const val KEY_COUNT = "count"
    private const val KEY_TARGET = "target"
    private const val KEY_POS_X = "pos_x"
    private const val KEY_POS_Y = "pos_y"

    private fun sp(context: Context) =
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun count(context: Context): Int = sp(context).getInt(KEY_COUNT, 0)

    fun setCount(context: Context, value: Int) {
        sp(context).edit().putInt(KEY_COUNT, value).apply()
    }

    fun target(context: Context): Int = sp(context).getInt(KEY_TARGET, 33)

    fun setTarget(context: Context, value: Int) {
        sp(context).edit().putInt(KEY_TARGET, value).apply()
    }

    fun posX(context: Context): Int = sp(context).getInt(KEY_POS_X, Int.MIN_VALUE)

    fun posY(context: Context): Int = sp(context).getInt(KEY_POS_Y, Int.MIN_VALUE)

    fun setPos(context: Context, x: Int, y: Int) {
        sp(context).edit().putInt(KEY_POS_X, x).putInt(KEY_POS_Y, y).apply()
    }
}
