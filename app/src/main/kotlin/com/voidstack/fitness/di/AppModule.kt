package com.voidstack.fitness.di

import android.content.Context
import com.voidstack.fitness.catalog.CatalogRepository
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.data.DataStorePreferences
import com.voidstack.fitness.data.SettingsPreferences
import com.voidstack.fitness.data.SystemAppClock
import com.voidstack.fitness.data.UserSettingsRepository
import com.voidstack.fitness.data.off.OffRepository
import com.voidstack.fitness.data.off.OpenFoodFactsClient
import com.voidstack.fitness.data.search.FoodSearchRepository
import com.voidstack.fitness.database.DatabaseProvider
import com.voidstack.fitness.database.VoidFitDatabase
import com.voidstack.fitness.database.dao.BackupDao
import com.voidstack.fitness.database.dao.DiaryDao
import com.voidstack.fitness.database.dao.FastingDao
import com.voidstack.fitness.database.dao.FoodDao
import com.voidstack.fitness.database.dao.ProfileDao
import com.voidstack.fitness.database.dao.RecipeDao
import com.voidstack.fitness.database.dao.SyncMetadataDao
import com.voidstack.fitness.database.dao.TrackingDao
import com.voidstack.fitness.diary.DiaryRepository
import com.voidstack.fitness.exercise.ExerciseRepository
import com.voidstack.fitness.fasting.FastingRepository
import com.voidstack.fitness.goals.GoalsProvider
import com.voidstack.fitness.healthconnect.AndroidHealthConnectGateway
import com.voidstack.fitness.healthconnect.HealthConnectGateway
import com.voidstack.fitness.healthconnect.HealthConnectSyncManager
import com.voidstack.fitness.healthconnect.HealthConnectWriteHook
import com.voidstack.fitness.plans.GroceryListRepository
import com.voidstack.fitness.plans.MealPlanRepository
import com.voidstack.fitness.plans.StarterRecipeSeeder
import com.voidstack.fitness.tracking.TrackingRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

/**
 * The whole object graph for the app.
 *
 * The database is built from the bundled asset (see `scripts/build_food_db.py`)
 * so the food corpus is searchable on the very first launch with no network and
 * no seeding delay. [DatabaseProvider.seedAsync] still runs afterwards as a
 * repair step for a database restored from a backup that predates the asset.
 */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    /** Pre-populated asset that ships with the APK. */
    private const val ASSET_DATABASE = "db/food_core.db"

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): VoidFitDatabase =
        DatabaseProvider.create(
            context = context,
            assetDatabasePath = ASSET_DATABASE,
        )

    @Provides
    fun provideFoodDao(db: VoidFitDatabase): FoodDao = db.foodDao()

    @Provides
    fun provideDiaryDao(db: VoidFitDatabase): DiaryDao = db.diaryDao()

    @Provides
    fun provideProfileDao(db: VoidFitDatabase): ProfileDao = db.profileDao()

    @Provides
    fun provideTrackingDao(db: VoidFitDatabase): TrackingDao = db.trackingDao()

    @Provides
    fun provideFastingDao(db: VoidFitDatabase): FastingDao = db.fastingDao()

    @Provides
    fun provideRecipeDao(db: VoidFitDatabase): RecipeDao = db.recipeDao()

    @Provides
    fun provideSyncMetadataDao(db: VoidFitDatabase): SyncMetadataDao = db.syncMetadataDao()

    @Provides
    fun provideBackupDao(db: VoidFitDatabase): BackupDao = db.backupDao()

    @Provides
    @Singleton
    fun provideOffClient(): OpenFoodFactsClient = OpenFoodFactsClient()

    @Provides
    @Singleton
    fun provideOffRepository(
        client: OpenFoodFactsClient,
        foodDao: FoodDao,
    ): OffRepository = OffRepository(client = client, foodDao = foodDao)

    @Provides
    @Singleton
    fun provideFoodSearchRepository(
        foodDao: FoodDao,
        offRepository: OffRepository,
    ): FoodSearchRepository = FoodSearchRepository(
        foodDao = foodDao,
        offRepository = offRepository,
    )

    @Provides
    @Singleton
    fun provideSettingsPreferences(
        @ApplicationContext context: Context,
    ): SettingsPreferences = DataStorePreferences(context)

    @Provides
    @Singleton
    fun provideAppClock(): AppClock = SystemAppClock()

    @Provides
    @Singleton
    fun provideUserSettingsRepository(profileDao: ProfileDao): UserSettingsRepository =
        UserSettingsRepository(profileDao)

    @Provides
    @Singleton
    fun provideGoalsProvider(
        settingsRepository: UserSettingsRepository,
        profileDao: ProfileDao,
        preferences: SettingsPreferences,
    ): GoalsProvider = GoalsProvider(settingsRepository, profileDao, preferences)

    @Provides
    @Singleton
    fun provideHealthConnectGateway(
        @ApplicationContext context: Context,
    ): HealthConnectGateway = AndroidHealthConnectGateway(context)

    @Provides
    @Singleton
    fun provideHealthConnectSyncManager(
        @ApplicationContext context: Context,
        gateway: HealthConnectGateway,
        preferences: SettingsPreferences,
        diaryDao: DiaryDao,
        trackingDao: TrackingDao,
        profileDao: ProfileDao,
        syncMetadataDao: SyncMetadataDao,
        clock: AppClock,
    ): HealthConnectSyncManager = HealthConnectSyncManager(
        gateway = gateway,
        preferences = preferences,
        diaryDao = diaryDao,
        trackingDao = trackingDao,
        profileDao = profileDao,
        syncMetadataDao = syncMetadataDao,
        clock = clock,
        selfPackage = context.packageName,
    )

    @Provides
    @Singleton
    fun provideDiaryRepository(
        diaryDao: DiaryDao,
        fastingRepository: FastingRepository,
        writeHook: HealthConnectWriteHook,
    ): DiaryRepository = DiaryRepository(diaryDao, fastingRepository, writeHook)

    @Provides
    @Singleton
    fun provideFastingRepository(fastingDao: FastingDao): FastingRepository =
        FastingRepository(
            fastingDao = fastingDao,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )

    @Provides
    @Singleton
    fun provideExerciseRepository(trackingDao: TrackingDao): ExerciseRepository =
        ExerciseRepository(trackingDao)

    @Provides
    @Singleton
    fun provideTrackingRepository(
        trackingDao: TrackingDao,
        diaryDao: DiaryDao,
        writeHook: HealthConnectWriteHook,
    ): TrackingRepository = TrackingRepository(trackingDao, diaryDao, writeHook)

    @Provides
    @Singleton
    fun provideCatalogRepository(
        foodDao: FoodDao,
        recipeDao: RecipeDao,
    ): CatalogRepository = CatalogRepository(foodDao, recipeDao)

    @Provides
    @Singleton
    fun provideStarterRecipeSeeder(
        foodDao: FoodDao,
        recipeDao: RecipeDao,
        preferences: SettingsPreferences,
        clock: AppClock,
    ): StarterRecipeSeeder = StarterRecipeSeeder(
        foodDao = foodDao,
        recipeDao = recipeDao,
        preferences = preferences,
        clock = clock,
    )

    @Provides
    @Singleton
    fun provideMealPlanRepository(
        recipeDao: RecipeDao,
        diaryDao: DiaryDao,
        diaryRepository: DiaryRepository,
        goalsProvider: GoalsProvider,
        clock: AppClock,
    ): MealPlanRepository = MealPlanRepository(
        recipeDao = recipeDao,
        diaryDao = diaryDao,
        diaryRepository = diaryRepository,
        goalsProvider = goalsProvider,
        clock = clock,
    )

    @Provides
    @Singleton
    fun provideGroceryListRepository(
        recipeDao: RecipeDao,
        clock: AppClock,
    ): GroceryListRepository = GroceryListRepository(recipeDao, clock)
}
