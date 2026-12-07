package com.klakcodes.paneru

import android.app.Application
import com.klakcodes.paneru.detection.DetectionExport
import com.klakcodes.paneru.library.AutoBackups
import com.klakcodes.paneru.library.Backups
import com.klakcodes.paneru.library.BookStore
import com.klakcodes.paneru.library.ComicOpener
import com.klakcodes.paneru.library.Library
import com.klakcodes.paneru.library.LegacyStorage
import com.klakcodes.paneru.library.ReadingStore
import com.klakcodes.paneru.library.db.PaneruDatabase

/** Holds the app-wide objects, so every screen shares one database, one BookStore and one Library. */
class PaneruApp : Application() {
    val container by lazy { AppContainer(this) }
}

/** A small hand-rolled container (no DI framework). Everything is created on first use. */
class AppContainer(app: Application) {
    val readingStore = ReadingStore(app)
    val database = PaneruDatabase.getInstance(app)
    val books = BookStore(database.libraryDao(), LegacyStorage(app, readingStore))
    val library = Library(app, database.libraryDao(), books)
    val opener = ComicOpener(app, database.libraryDao())
    val backups = Backups(app, database.libraryDao(), books, readingStore)
    val autoBackups = AutoBackups(app, backups, readingStore, database.libraryDao())
    val detectionExport = DetectionExport(app, database.libraryDao(), opener, readingStore)
}

val Application.container: AppContainer get() = (this as PaneruApp).container
