package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ProjectEntity::class,
        LibraryAssetEntity::class,
        SavedPoseEntity::class,
        SavedMaterialEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class StudioDatabase : RoomDatabase() {
    abstract fun studioDao(): StudioDao

    companion object {
        @Volatile
        private var INSTANCE: StudioDatabase? = null

        /**
         * Preserves all existing projects, assets, and saved poses when upgrading from v2 to v3.
         */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `saved_materials` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `shaderStyle` TEXT NOT NULL,
                        `baseColorHex` INTEGER NOT NULL,
                        `roughness` REAL NOT NULL,
                        `metallic` REAL NOT NULL,
                        `opacity` REAL NOT NULL,
                        `subsurface` REAL NOT NULL,
                        `emissionColorHex` INTEGER NOT NULL,
                        `emissionStrength` REAL NOT NULL,
                        `uvScale` REAL NOT NULL,
                        `normalStrength` REAL NOT NULL,
                        `skinPreset` TEXT,
                        `albedoMapPath` TEXT,
                        `metallicMapPath` TEXT,
                        `roughnessMapPath` TEXT,
                        `normalMapPath` TEXT,
                        `isBuiltIn` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): StudioDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    StudioDatabase::class.java,
                    "draftrig3d_studio.db"
                ).addMigrations(MIGRATION_2_3)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
