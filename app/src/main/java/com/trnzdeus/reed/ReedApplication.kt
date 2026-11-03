package com.trnzdeus.reed

import android.app.Application
import com.trnzdeus.reed.data.LibraryRepository
import com.trnzdeus.reed.data.ReedData
import com.trnzdeus.reed.data.importing.BookImporter

/**
 * Created by Android once, before any screen, and lives as long as the app runs.
 * This is where the app's shared parts are built and connected ("wiring"), so every screen
 * uses the SAME database instead of each opening its own.
 */
class ReedApplication : Application() {

    private val data: ReedData by lazy { ReedData(this) }

    val libraryRepository: LibraryRepository get() = data.libraryRepository

    val bookImporter: BookImporter get() = data.bookImporter
}
