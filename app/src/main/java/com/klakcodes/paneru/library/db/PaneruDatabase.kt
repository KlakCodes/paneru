package com.klakcodes.paneru.library.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [BookEntity::class, PageLayoutEntity::class, LayoutPanelEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class PaneruDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao

    companion object {
        @Volatile private var instance: PaneruDatabase? = null

        fun getInstance(context: Context): PaneruDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(context.applicationContext, PaneruDatabase::class.java, "paneru.db")
                    // No destructive fallback: a missing migration should crash, never silently wipe reading data.
                    .build()
                    .also { instance = it }
            }
    }
}
