package com.voidstack.fitness.database

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.voidstack.fitness.database.dao.BackupDao
import com.voidstack.fitness.database.dao.DiaryDao
import com.voidstack.fitness.database.dao.FastingDao
import com.voidstack.fitness.database.dao.FoodDao
import com.voidstack.fitness.database.dao.ProfileDao
import com.voidstack.fitness.database.dao.RecipeDao
import com.voidstack.fitness.database.dao.SyncMetadataDao
import com.voidstack.fitness.database.dao.TrackingDao
import com.voidstack.fitness.database.entity.BodyMeasurementEntity
import com.voidstack.fitness.database.entity.DayGoalOverrideEntity
import com.voidstack.fitness.database.entity.DiaryEntryEntity
import com.voidstack.fitness.database.entity.ExerciseLogEntity
import com.voidstack.fitness.database.entity.FastingSessionEntity
import com.voidstack.fitness.database.entity.FoodEntity
import com.voidstack.fitness.database.entity.GroceryItemEntity
import com.voidstack.fitness.database.entity.MealGoalTargetEntity
import com.voidstack.fitness.database.entity.MealPlanEntity
import com.voidstack.fitness.database.entity.ProgressPhotoEntity
import com.voidstack.fitness.database.entity.RecipeEntity
import com.voidstack.fitness.database.entity.RecipeIngredientEntity
import com.voidstack.fitness.database.entity.SavedMealEntity
import com.voidstack.fitness.database.entity.SavedMealItemEntity
import com.voidstack.fitness.database.entity.SyncMetadataEntity
import com.voidstack.fitness.database.entity.UserProfileEntity
import com.voidstack.fitness.database.entity.WaterLogEntity
import com.voidstack.fitness.database.entity.WeightLogEntity
import com.voidstack.fitness.database.fts.FtsSchema

/**
 * The single Room database for VoidFit.
 *
 * Version 1 ships the full Phase 2 schema. The FTS4 index is created outside
 * Room's entity model (see [FtsSchema]) because Room has no annotation for
 * virtual tables; [FtsBootstrapCallback] installs it on create and re-asserts it
 * on open, which also repairs a database restored from an older backup or a
 * partially-populated asset file.
 */
@Database(
    entities = [
        FoodEntity::class,
        RecipeEntity::class,
        RecipeIngredientEntity::class,
        SavedMealEntity::class,
        SavedMealItemEntity::class,
        DiaryEntryEntity::class,
        UserProfileEntity::class,
        DayGoalOverrideEntity::class,
        MealGoalTargetEntity::class,
        WaterLogEntity::class,
        ExerciseLogEntity::class,
        WeightLogEntity::class,
        BodyMeasurementEntity::class,
        ProgressPhotoEntity::class,
        FastingSessionEntity::class,
        MealPlanEntity::class,
        GroceryItemEntity::class,
        SyncMetadataEntity::class,
    ],
    version = VoidFitDatabase.VERSION,
    exportSchema = true,
)
abstract class VoidFitDatabase : RoomDatabase() {

    abstract fun foodDao(): FoodDao
    abstract fun diaryDao(): DiaryDao
    abstract fun profileDao(): ProfileDao
    abstract fun trackingDao(): TrackingDao
    abstract fun fastingDao(): FastingDao
    abstract fun recipeDao(): RecipeDao
    abstract fun syncMetadataDao(): SyncMetadataDao
    abstract fun backupDao(): BackupDao

    companion object {
        const val VERSION = 1
        const val NAME = "voidfit.db"

        /**
         * Creates the FTS4 virtual table and its triggers. Idempotent: every
         * statement uses `IF NOT EXISTS`, so calling this on an already-correct
         * database is a no-op rather than an error.
         */
        fun ensureFts(db: SupportSQLiteDatabase) {
            FtsSchema.allStatements.forEach(db::execSQL)
        }

        /** Runs on create and on every open, repairing a missing index. */
        class FtsBootstrapCallback : Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                ensureFts(db)
            }

            override fun onOpen(db: SupportSQLiteDatabase) {
                ensureFts(db)
            }

            /**
             * Rebinds the FTS index after a destructive migration, which drops
             * and recreates the entity tables but cannot know about the virtual
             * table that lived beside them.
             */
            override fun onDestructiveMigration(db: SupportSQLiteDatabase) {
                ensureFts(db)
                // The index may now reference rowids that no longer exist.
                db.execSQL("DELETE FROM ${FtsSchema.FTS_TABLE}")
                db.execSQL(FtsSchema.REBUILD_SQL)
            }
        }
    }
}
