package com.voidstack.fitness.diary

/**
 * Side-effect hook fired after a successful food log.
 *
 * The fasting tracker uses it to offer "end the fast" without every logging
 * screen knowing fasting exists. A no-op default keeps repository tests and
 * non-fasting builds free of the dependency.
 */
fun interface FoodLogListener {
    fun onFoodLogged(nowMillis: Long)

    companion object {
        val NONE = FoodLogListener { }
    }
}
