package com.voidstack.fitness.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.RestaurantMenu
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.RestaurantMenu
import androidx.compose.material.icons.outlined.TrendingUp
import androidx.compose.ui.graphics.vector.ImageVector

/** The five primary destinations in the bottom bar. */
enum class TopLevelDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    DASHBOARD(
        route = Routes.DASHBOARD,
        label = "Dashboard",
        selectedIcon = Icons.Filled.Dashboard,
        unselectedIcon = Icons.Outlined.Dashboard,
    ),
    DIARY(
        route = Routes.DIARY,
        label = "Diary",
        selectedIcon = Icons.Filled.RestaurantMenu,
        unselectedIcon = Icons.Outlined.RestaurantMenu,
    ),
    PLANS(
        route = Routes.PLANS,
        label = "Plans",
        selectedIcon = Icons.Filled.Bookmark,
        unselectedIcon = Icons.Outlined.BookmarkBorder,
    ),
    PROGRESS(
        route = Routes.PROGRESS,
        label = "Progress",
        selectedIcon = Icons.Filled.TrendingUp,
        unselectedIcon = Icons.Outlined.TrendingUp,
    ),
    MORE(
        route = Routes.MORE,
        label = "More",
        selectedIcon = Icons.Filled.MoreHoriz,
        unselectedIcon = Icons.Outlined.MoreHoriz,
    ),
    ;

    companion object {
        fun fromRoute(route: String?): TopLevelDestination? =
            entries.firstOrNull { it.route == route }
    }
}

/**
 * Every navigation route in the app, in one place.
 *
 * Routes are plain strings rather than a serializable type graph because the
 * arguments here are all optional query parameters ("which meal did the user tap
 * Add on"), which the Navigation Compose string API handles cleanly and which
 * keeps deep links trivial to add later.
 */
object Routes {
    const val DASHBOARD = "dashboard"
    const val DIARY = "diary"
    const val PLANS = "plans"
    const val PROGRESS = "progress"
    const val MORE = "more"

    const val ONBOARDING = "onboarding"
    const val ONBOARDING_EDIT = "onboarding-edit"

    /** Full-text food search. */
    const val SEARCH = "search?meal={meal}&date={date}&mode={mode}"

    /** Food detail / serving picker. */
    const val FOOD_DETAIL = "food/{foodId}?meal={meal}&date={date}"

    /** Create or edit a custom food. */
    const val CUSTOM_FOOD = "custom-food?foodId={foodId}&prefill={prefill}"

    /** Recipe builder. */
    const val RECIPE = "recipe?recipeId={recipeId}"

    /** Saved meal editor. */
    const val SAVED_MEAL = "saved-meal?savedMealId={savedMealId}&date={date}&meal={meal}"

    const val BARCODE_SCAN = "scan/barcode?meal={meal}&date={date}"
    const val LABEL_SCAN = "scan/label"
    const val VOICE_LOG = "voice?date={date}&meal={meal}"

    const val QUICK_CALORIES = "quick-add/calories?date={date}&meal={meal}"
    const val QUICK_MACROS = "quick-add/macros?date={date}&meal={meal}"
    const val DAY_GOALS = "day-goals?date={date}"
    const val COPY_DAY = "copy-day"
    const val WEIGHT = "weight"

    const val EXERCISE = "exercise?date={date}"
    const val FASTING = "fasting"
    const val MEASUREMENTS = "measurements"
    const val PHOTOS = "photos"
    const val BACKUP = "backup"
    const val HEALTH_CONNECT = "health-connect"

    /** Optional BYOK AI. */
    const val AI_SETTINGS = "ai-settings"
    const val COACH = "coach"
    const val MEAL_PHOTO = "scan/meal"

    fun search(meal: String, date: String, mode: String = SearchMode.FOOD.name): String =
        "search?meal=$meal&date=$date&mode=$mode"

    fun foodDetail(foodId: String, meal: String, date: String): String =
        "food/$foodId?meal=$meal&date=$date"

    fun customFood(foodId: String? = null, prefill: String? = null): String =
        "custom-food?foodId=${foodId.orEmpty()}&prefill=${prefill.orEmpty()}"

    fun recipe(recipeId: String? = null): String = "recipe?recipeId=${recipeId.orEmpty()}"

    fun savedMeal(savedMealId: String? = null, date: String, meal: String): String =
        "saved-meal?savedMealId=${savedMealId.orEmpty()}&date=$date&meal=$meal"

    fun barcodeScan(meal: String, date: String): String = "scan/barcode?meal=$meal&date=$date"

    fun voiceLog(date: String, meal: String): String = "voice?date=$date&meal=$meal"

    fun quickCalories(date: String, meal: String): String =
        "quick-add/calories?date=$date&meal=$meal"

    fun quickMacros(date: String, meal: String): String =
        "quick-add/macros?date=$date&meal=$meal"

    fun dayGoals(date: String): String = "day-goals?date=$date"

    fun exercise(date: String): String = "exercise?date=$date"
}

/** Which tab of the search screen to open. */
enum class SearchMode { FOOD, RECENT, FREQUENT, CUSTOM, MEALS, RECIPES }
