package com.trnzdeus.reed.data

import android.content.Context
import com.trnzdeus.reed.data.db.ReedDatabase

/**
 * The front desk of the :data module. The app creates ONE of these and asks it for repositories.
 * The database (Room) stays hidden inside :data, so the rest of the app never depends on it directly.
 */
class ReedData(context: Context) {

    private val appContext = context.applicationContext

    // "by lazy" = only opened the first time something asks for it
    private val database: ReedDatabase by lazy { ReedDatabase.create(appContext) }

    val libraryRepository: LibraryRepository by lazy { RoomLibraryRepository(database.bookDao()) }
}
