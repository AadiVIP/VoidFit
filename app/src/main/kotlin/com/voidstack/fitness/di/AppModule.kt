package com.voidstack.fitness.di

import android.content.Context
import com.voidstack.fitness.ai.AiFoodResolver
import com.voidstack.fitness.ai.AiService
import com.voidstack.fitness.ai.AiSettingsRepository
import com.voidstack.fitness.ai.AndroidKeystoreSecretStore
import com.voidstack.fitness.ai.CoachLibrary
import com.voidstack.fitness.ai.SecureKeyStore
import com.voidstack.fitness.catalog.CatalogRepository
import com.voidstack.fitness.data.AppClock
import com.voidstack.fitness.data.DataStorePreferences
import com.voidstack.fitness.data.SettingsPreferences
import com.voidstack.fitness.data.SystemAppClock
import com.voidstack.fitness.data.UserSettingsRepository
import com.voidstack.fitness.data.ai.OpenAiCompatibleAiProvider
import com.voidstack.fitness.data.off.OffRepository
import com.voidstack.fitness.data.off.OpenFoodFactsClient
import com.voidstack.fitness.data.search.FoodSearchRepository
import com.voidstack.fitness.domain.ai.AiProvider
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
import com.voidstack.fitness.healthconnect.HealthConnectForegroundSync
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
    fun provideHealthConnectForegroundSync(
        preferences: SettingsPreferences,
        syncManager: HealthConnectSyncManager,
        clock: AppClock,
    ): HealthConnectForegroundSync = HealthConnectForegroundSync(
        preferences = preferences,
        syncManager = syncManager,
        clock = clock,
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

    // ------------------------------------------------------------------- AI

    /**
     * One shared provider for the whole process.
     *
     * It owns an OkHttp-backed client, so creating one per call would leak a
     * connection pool per request. Nothing in it is stateful, and it is built
     * lazily by Hilt on first use — a user who never enables AI never pays for
     * the client.
     */
    @Provides
    @Singleton
    fun provideAiProvider(): AiProvider = OpenAiCompatibleAiProvider()

    @Provides
    @Singleton
    fun provideSecureKeyStore(@ApplicationContext context: Context): SecureKeyStore =
        AndroidKeystoreSecretStore(context)

    @Provides
    @Singleton
    fun provideAiSettingsRepository(
        preferences: SettingsPreferences,
        secureStore: SecureKeyStore,
    ): AiSettingsRepository = AiSettingsRepository(preferences, secureStore)

    @Provides
    @Singleton
    fun provideAiFoodResolver(searchRepository: FoodSearchRepository): AiFoodResolver =
        AiFoodResolver(searchRepository)

    @Provides
    @Singleton
    fun provideAiService(
        settings: AiSettingsRepository,
        provider: AiProvider,
        resolver: AiFoodResolver,
    ): AiService = AiService(settings, provider, resolver)

    @Provides
    @Singleton
    fun provideCoachLibrary(
        diaryRepository: DiaryRepository,
        trackingRepository: TrackingRepository,
        goalsProvider: GoalsProvider,
        fastingRepository: FastingRepository,
        settingsRepository: UserSettingsRepository,
        aiSettings: AiSettingsRepository,
        clock: AppClock,
    ): CoachLibrary = CoachLibrary(
        diaryRepository = diaryRepository,
        trackingRepository = trackingRepository,
        goalsProvider = goalsProvider,
        fastingRepository = fastingRepository,
        settingsRepository = settingsRepository,
        aiSettings = aiSettings,
        clock = clock,
    )
}
