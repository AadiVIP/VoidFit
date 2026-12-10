package com.voidstack.fitness.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.voidstack.fitness.catalog.CustomFoodScreen
import com.voidstack.fitness.catalog.RecipeBuilderScreen
import com.voidstack.fitness.catalog.SavedMealsScreen
import com.voidstack.fitness.ai.AiSettingsScreen
import com.voidstack.fitness.ai.CoachScreen
import com.voidstack.fitness.ai.MealPhotoScreen
import com.voidstack.fitness.dashboard.DashboardScreen
import com.voidstack.fitness.diary.CopyDayScreen
import com.voidstack.fitness.diary.DayGoalsScreen
import com.voidstack.fitness.diary.DiaryScreen
import com.voidstack.fitness.food.FoodDetailScreen
import com.voidstack.fitness.healthconnect.HealthConnectSyncScreen
import com.voidstack.fitness.more.MoreScreen
import com.voidstack.fitness.plans.PlansScreen
import com.voidstack.fitness.backup.BackupScreen
import com.voidstack.fitness.exercise.ExerciseScreen
import com.voidstack.fitness.fasting.FastPromptViewModel
import com.voidstack.fitness.fasting.FastingScreen
import com.voidstack.fitness.measure.MeasurementsScreen
import com.voidstack.fitness.photos.PhotosScreen
import com.voidstack.fitness.progress.ProgressScreen
import com.voidstack.fitness.quickadd.QuickAddScreen
import com.voidstack.fitness.scanner.BarcodeScannerScreen
import com.voidstack.fitness.scanner.LabelScannerScreen
import com.voidstack.fitness.search.SearchScreen
import com.voidstack.fitness.tracking.WeightScreen
import com.voidstack.fitness.ui.navigation.Routes
import com.voidstack.fitness.ui.navigation.SearchMode
import com.voidstack.fitness.ui.navigation.TopLevelDestination
import com.voidstack.fitness.voicelog.VoiceLogScreen

/**
 * The app shell: five tabs, one global add button, one nav graph.
 *
 * The bottom bar is present only on the five top-level destinations. Pushed
 * screens (search, food detail, scanners) own the full viewport because they are
 * focused tasks — a scanner with a bottom bar is a scanner you cannot see.
 */
@Composable
fun VoidFitApp(
    shellViewModel: ShellViewModel = hiltViewModel(),
) {
    val shell by shellViewModel.state.collectAsStateWithLifecycle()
    val visionReady by shellViewModel.visionReady.collectAsStateWithLifecycle()
    val fastingPromptViewModel: FastPromptViewModel = hiltViewModel()
    val fastPrompt by fastingPromptViewModel.prompt.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val snackbarHost = remember { SnackbarHostState() }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val currentTab = TopLevelDestination.fromRoute(currentRoute)
    val showChrome = currentTab != null

    LaunchedEffect(shell.message) {
        shell.message?.let { message ->
            snackbarHost.showSnackbar(message.text)
            shellViewModel.consumeMessage()
        }
    }

    fun navigate(route: String) {
        navController.navigate(route) { launchSingleTop = true }
    }

    val meal = shellViewModel.defaultMeal()
    val date = shellViewModel.today().toString()

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHost) },
        bottomBar = {
            if (showChrome) {
                NavigationBar {
                    TopLevelDestination.entries.forEach { destination ->
                        val selected = currentTab == destination
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                if (!selected) {
                                    navController.navigate(destination.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },
                            icon = {
                                Icon(
                                    if (selected) destination.selectedIcon
                                    else destination.unselectedIcon,
                                    contentDescription = destination.label,
                                )
                            },
                            label = { Text(destination.label) },
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            if (showChrome) {
                androidx.compose.material3.ExtendedFloatingActionButton(
                    onClick = shellViewModel::openSheet,
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("Add") },
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            AppNavHost(
                navController = navController,
                defaultMeal = meal,
                today = date,
                onAddWater = { shellViewModel.addWater(250) },
            )
        }
    }

    if (shell.sheetOpen) {
        QuickAddSheet(
            onDismiss = shellViewModel::closeSheet,
            onSearch = { shellViewModel.closeSheet(); navigate(Routes.search(meal, date)) },
            onScanBarcode = {
                shellViewModel.closeSheet(); navigate(Routes.barcodeScan(meal, date))
            },
            onScanLabel = { shellViewModel.closeSheet(); navigate(Routes.LABEL_SCAN) },
            showMealPhoto = visionReady,
            onScanMeal = { shellViewModel.closeSheet(); navigate(Routes.MEAL_PHOTO) },
            onVoice = { shellViewModel.closeSheet(); navigate(Routes.voiceLog(date, meal)) },
            onQuickCalories = {
                shellViewModel.closeSheet(); navigate(Routes.quickCalories(date, meal))
            },
            onQuickMacros = {
                shellViewModel.closeSheet(); navigate(Routes.quickMacros(date, meal))
            },
            onAddWater = { shellViewModel.closeSheet(); shellViewModel.addWater(250) },
            onLogWeight = { shellViewModel.closeSheet(); navigate(Routes.WEIGHT) },
            onLogExercise = { shellViewModel.closeSheet(); navigate(Routes.exercise(date)) },
            onStartFasting = { shellViewModel.closeSheet(); navigate(Routes.FASTING) },
        )
    }

    fastPrompt?.let { prompt ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = fastingPromptViewModel::keepFasting,
            title = { Text("You're fasting") },
            text = {
                Text(
                    "${prompt.protocolName} fast · ${prompt.elapsedMinutes / 60}h " +
                        "${prompt.elapsedMinutes % 60}m elapsed. " +
                        "Logging food does not stop the timer.",
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = fastingPromptViewModel::endFastNow,
                ) { Text("End active fast now") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(
                    onClick = fastingPromptViewModel::keepFasting,
                ) { Text("Log anyway (keep fast running)") }
            },
        )
    }
}

@Composable
private fun AppNavHost(
    navController: NavHostController,
    defaultMeal: String,
    today: String,
    onAddWater: () -> Unit,
) {
    NavHost(
        navController = navController,
        startDestination = Routes.DASHBOARD,
    ) {
        composable(Routes.DASHBOARD) {
            DashboardScreen(
                onOpenDiary = { navController.navigate(Routes.DIARY) },
                onAddWeight = { navController.navigate(Routes.WEIGHT) },
                onOpenExercise = { navController.navigate(Routes.exercise(today)) },
                onOpenFasting = { navController.navigate(Routes.FASTING) },
            )
        }

        composable(Routes.DIARY) {
            DiaryScreen(
                onAddFood = { meal, date ->
                    navController.navigate(Routes.search(meal, date))
                },
                onQuickAdd = { meal, date ->
                    navController.navigate(Routes.quickCalories(date, meal))
                },
                onScanBarcode = { meal, date ->
                    navController.navigate(Routes.barcodeScan(meal, date))
                },
                onOpenDayGoals = { date -> navController.navigate(Routes.dayGoals(date)) },
                onCopyDay = { navController.navigate(Routes.COPY_DAY) },
                onOpenExercise = { date -> navController.navigate(Routes.exercise(date)) },
            )
        }

        composable(Routes.PLANS) {
            PlansScreen(
                onOpenSavedMeals = {
                    navController.navigate(Routes.savedMeal(null, today, defaultMeal))
                },
                onOpenRecipes = {
                    navController.navigate(Routes.search(defaultMeal, today, SearchMode.RECIPES.name))
                },
            )
        }

        composable(Routes.PROGRESS) {
            ProgressScreen(
                onLogWeight = { navController.navigate(Routes.WEIGHT) },
                onOpenMeasurements = { navController.navigate(Routes.MEASUREMENTS) },
                onOpenPhotos = { navController.navigate(Routes.PHOTOS) },
                onOpenFasting = { navController.navigate(Routes.FASTING) },
                onOpenCoach = { navController.navigate(Routes.COACH) },
            )
        }

        composable(Routes.MORE) {
            MoreScreen(
                onEditProfile = { navController.navigate(Routes.ONBOARDING_EDIT) },
                onEditGoals = { navController.navigate(Routes.ONBOARDING_EDIT) },
                onOpenSavedMeals = {
                    navController.navigate(Routes.savedMeal(null, today, defaultMeal))
                },
                onOpenRecipes = {
                    navController.navigate(Routes.search(defaultMeal, today, SearchMode.RECIPES.name))
                },
                onOpenCustomFoods = {
                    navController.navigate(Routes.search(defaultMeal, today, SearchMode.CUSTOM.name))
                },
                onOpenDayGoals = { navController.navigate(Routes.dayGoals(today)) },
                onOpenMeasurements = { navController.navigate(Routes.MEASUREMENTS) },
                onOpenPhotos = { navController.navigate(Routes.PHOTOS) },
                onOpenFasting = { navController.navigate(Routes.FASTING) },
                onOpenBackup = { navController.navigate(Routes.BACKUP) },
                onOpenHealthConnect = { navController.navigate(Routes.HEALTH_CONNECT) },
                onOpenAiSettings = { navController.navigate(Routes.AI_SETTINGS) },
                onOpenCoach = { navController.navigate(Routes.COACH) },
            )
        }

        composable(Routes.AI_SETTINGS) {
            AiSettingsScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.COACH) {
            CoachScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.MEAL_PHOTO) {
            MealPhotoScreen(
                onBack = { navController.popBackStack() },
                onLogged = { navController.popBackStack() },
            )
        }

        composable(Routes.HEALTH_CONNECT) {
            HealthConnectSyncScreen(onBack = { navController.popBackStack() })
        }

        composable(
            route = Routes.SEARCH,
            arguments = listOf(
                navArgument("meal") { type = NavType.StringType; defaultValue = "" },
                navArgument("date") { type = NavType.StringType; defaultValue = "" },
                navArgument("mode") {
                    type = NavType.StringType; defaultValue = SearchMode.FOOD.name
                },
            ),
        ) { entry ->
            val routeMeal = entry.arguments?.getString("meal")?.takeIf { it.isNotBlank() }
                ?: defaultMeal
            val routeDate = entry.arguments?.getString("date")?.takeIf { it.isNotBlank() }
                ?: today
            SearchScreen(
                onOpenFood = { foodId ->
                    navController.navigate(Routes.foodDetail(foodId, routeMeal, routeDate))
                },
                onOpenRecipe = { recipeId -> navController.navigate(Routes.recipe(recipeId)) },
                onOpenSavedMeal = { savedMealId ->
                    navController.navigate(Routes.savedMeal(savedMealId, routeDate, routeMeal))
                },
                onCreateCustomFood = { navController.navigate(Routes.customFood()) },
                onScanBarcode = { navController.navigate(Routes.barcodeScan(routeMeal, routeDate)) },
                onBack = { navController.popBackStack() },
            )
        }

        composable(
            route = Routes.FOOD_DETAIL,
            arguments = listOf(
                navArgument("foodId") { type = NavType.StringType },
                navArgument("meal") { type = NavType.StringType; defaultValue = "" },
                navArgument("date") { type = NavType.StringType; defaultValue = "" },
            ),
        ) {
            FoodDetailScreen(
                onBack = { navController.popBackStack() },
                onLogged = { navController.popBackStack() },
            )
        }

        composable(
            route = Routes.CUSTOM_FOOD,
            arguments = listOf(
                navArgument("foodId") { type = NavType.StringType; defaultValue = "" },
                navArgument("prefill") { type = NavType.StringType; defaultValue = "" },
            ),
        ) {
            CustomFoodScreen(
                onBack = { navController.popBackStack() },
                onSaved = { navController.popBackStack() },
            )
        }

        composable(
            route = Routes.RECIPE,
            arguments = listOf(
                navArgument("recipeId") { type = NavType.StringType; defaultValue = "" },
            ),
        ) {
            RecipeBuilderScreen(
                onBack = { navController.popBackStack() },
                onSaved = { navController.popBackStack() },
            )
        }

        composable(
            route = Routes.SAVED_MEAL,
            arguments = listOf(
                navArgument("savedMealId") { type = NavType.StringType; defaultValue = "" },
                navArgument("date") { type = NavType.StringType; defaultValue = "" },
                navArgument("meal") { type = NavType.StringType; defaultValue = "" },
            ),
        ) {
            SavedMealsScreen(
                onBack = { navController.popBackStack() },
                onLogged = { navController.popBackStack() },
                onCreate = { navController.navigate(Routes.DIARY) },
            )
        }

        composable(
            route = Routes.BARCODE_SCAN,
            arguments = listOf(
                navArgument("meal") { type = NavType.StringType; defaultValue = "" },
                navArgument("date") { type = NavType.StringType; defaultValue = "" },
            ),
        ) { entry ->
            val routeMeal = entry.arguments?.getString("meal")?.takeIf { it.isNotBlank() }
                ?: defaultMeal
            val routeDate = entry.arguments?.getString("date")?.takeIf { it.isNotBlank() }
                ?: today
            BarcodeScannerScreen(
                onBack = { navController.popBackStack() },
                onFoodFound = { foodId ->
                    navController.navigate(Routes.foodDetail(foodId, routeMeal, routeDate)) {
                        popUpTo(Routes.BARCODE_SCAN) { inclusive = true }
                    }
                },
            )
        }

        composable(Routes.LABEL_SCAN) {
            LabelScannerScreen(
                onBack = { navController.popBackStack() },
                onUseValues = { prefill ->
                    navController.navigate(Routes.customFood(prefill = prefill)) {
                        popUpTo(Routes.LABEL_SCAN) { inclusive = true }
                    }
                },
            )
        }

        composable(
            route = Routes.VOICE_LOG,
            arguments = listOf(
                navArgument("date") { type = NavType.StringType; defaultValue = "" },
                navArgument("meal") { type = NavType.StringType; defaultValue = "" },
            ),
        ) {
            VoiceLogScreen(
                onBack = { navController.popBackStack() },
                onLogged = { navController.popBackStack() },
            )
        }

        composable(
            route = Routes.QUICK_CALORIES,
            arguments = listOf(
                navArgument("date") { type = NavType.StringType; defaultValue = "" },
                navArgument("meal") { type = NavType.StringType; defaultValue = "" },
            ),
        ) {
            QuickAddScreen(
                onBack = { navController.popBackStack() },
                onSaved = { navController.popBackStack() },
            )
        }

        composable(
            route = Routes.QUICK_MACROS,
            arguments = listOf(
                navArgument("date") { type = NavType.StringType; defaultValue = "" },
                navArgument("meal") { type = NavType.StringType; defaultValue = "" },
            ),
        ) {
            QuickAddScreen(
                onBack = { navController.popBackStack() },
                onSaved = { navController.popBackStack() },
            )
        }

        composable(
            route = Routes.DAY_GOALS,
            arguments = listOf(
                navArgument("date") { type = NavType.StringType; defaultValue = "" },
            ),
        ) {
            DayGoalsScreen(
                onBack = { navController.popBackStack() },
                onSaved = { navController.popBackStack() },
            )
        }

        composable(Routes.COPY_DAY) {
            CopyDayScreen(
                onBack = { navController.popBackStack() },
                onDone = { navController.popBackStack() },
            )
        }

        composable(Routes.WEIGHT) {
            WeightScreen(
                onBack = { navController.popBackStack() },
                onSaved = { navController.popBackStack() },
            )
        }

        composable(
            route = Routes.EXERCISE,
            arguments = listOf(
                navArgument("date") { type = NavType.StringType; defaultValue = "" },
            ),
        ) {
            ExerciseScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.FASTING) {
            FastingScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.MEASUREMENTS) {
            MeasurementsScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.PHOTOS) {
            PhotosScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.BACKUP) {
            BackupScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.ONBOARDING_EDIT) {
            com.voidstack.fitness.onboarding.OnboardingScreen(
                onFinished = { navController.popBackStack() },
                onCancel = { navController.popBackStack() },
            )
        }
    }
}
