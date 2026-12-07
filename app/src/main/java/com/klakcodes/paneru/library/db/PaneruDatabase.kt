package com.klakcodes.paneru.library.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        BookEntity::class,
        PageLayoutEntity::class,
        LayoutPanelEntity::class,
        FolderEntity::class,
        LibraryFileEntity::class,
        FolderSortEntity::class,
    ],
    version = 5,
    exportSchema = true,
)
abstract class PaneruDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao

    companion object {
        /** The library: linked folders, the comic files in them, and each comic's page count. SQL matches schemas/.../2.json. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `books` ADD COLUMN `pageCount` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `folders` (`uri` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                        "`addedAt` INTEGER NOT NULL, PRIMARY KEY(`uri`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `library_files` (`uri` TEXT NOT NULL, `folderUri` TEXT, " +
                        "`name` TEXT NOT NULL, `size` INTEGER NOT NULL, `lastModified` INTEGER NOT NULL, `bookId` TEXT, " +
                        "`hidden` INTEGER NOT NULL, PRIMARY KEY(`uri`), FOREIGN KEY(`folderUri`) REFERENCES `folders`(`uri`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_files_folderUri` ON `library_files` (`folderUri`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_files_bookId` ON `library_files` (`bookId`)")
            }
        }

        /** When each page layout was edited, and comics to hide when found (from a restored backup). */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `books` ADD COLUMN `hideWhenFound` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `page_layouts` ADD COLUMN `editedAt` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * Folders in the library: each file's folder path (filled in by the next scan, without reading the
         * comics again) and when it was found; finished comics; and each folder's sort order.
         *
         * Files already known count as found when their folder was linked (comics added on their own: now).
         * A comic left on its last page counts as finished, as the library already showed it.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `books` ADD COLUMN `finished` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE `books` SET `finished` = 1 WHERE `lastOpenedAt` > 0 AND `pageCount` > 0 AND `page` >= `pageCount` - 1")
                db.execSQL("ALTER TABLE `library_files` ADD COLUMN `path` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `library_files` ADD COLUMN `addedAt` INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "UPDATE `library_files` SET `addedAt` = " +
                        "COALESCE((SELECT `addedAt` FROM `folders` WHERE `folders`.`uri` = `library_files`.`folderUri`), ?)",
                    arrayOf<Any>(System.currentTimeMillis()),
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `folder_sorts` (`folderUri` TEXT NOT NULL, `path` TEXT NOT NULL, " +
                        "`mode` TEXT NOT NULL, `descending` INTEGER NOT NULL, PRIMARY KEY(`folderUri`, `path`))",
                )
            }
        }

        /** Two-page view, and its pairing, per comic. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `books` ADD COLUMN `twoPage` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `books` ADD COLUMN `shiftPairs` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val ALL_MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)

        @Volatile private var instance: PaneruDatabase? = null

        fun getInstance(context: Context): PaneruDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(context.applicationContext, PaneruDatabase::class.java, "paneru.db")
                    // No destructive fallback: a missing migration should crash, never silently wipe reading data.
                    .addMigrations(*ALL_MIGRATIONS)
                    .build()
                    .also { instance = it }
            }
    }
}
