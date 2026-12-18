package com.sliver.gamepanel.service

import android.content.Context

/**
 * Gives each button with no standard name its own number, so its circle reads "Unknown 1",
 * "Unknown 2", and so on, and two such buttons can be told apart. Numbers go in the order the
 * buttons are first mapped and are saved, so a button keeps its number across profiles and
 * restarts. One list for the whole app.
 *
 * [load] is called once when the placing screen opens. Not thread-safe by design: only used on the
 * main thread.
 */
object UnknownButtonNumbers {

    private const val PREFS_NAME = "unknown_buttons"
    private const val KEY_ORDER = "order"

    private val order = mutableListOf<Int>()
    private var appContext: Context? = null

    /** Reads the saved order. Safe to call more than once. */
    fun load(context: Context) {
        val app = context.applicationContext
        appContext = app
        val saved = runCatching {
            app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_ORDER, "") ?: ""
        }.getOrDefault("")
        order.clear()
        saved.split(",").mapNotNullTo(order) { it.trim().toIntOrNull() }
    }

    /** The number for [keyCode], starting at 1. A button seen for the first time gets the next one. */
    fun numberFor(keyCode: Int): Int {
        val index = order.indexOf(keyCode)
        if (index >= 0) return index + 1
        order.add(keyCode)
        save()
        return order.size
    }

    private fun save() {
        val app = appContext ?: return
        runCatching {
            app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_ORDER, order.joinToString(","))
                .apply()
        }
    }
}
