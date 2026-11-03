package com.trnzdeus.reed.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

/**
 * Reed's database: one file on the phone ("reed.db") holding all our tables.
 * Right now there's just one table (books). Sync maps, bookmarks and settings come later.
 *
 * version = 1: when we change a table later, this number goes up and we write a "migration"
 * that upgrades existing phones' data instead of losing it.
 */
@Database(entities = [BookEntity::class], version = 1, exportSchema = true)
@TypeConverters(Converters::class)
abstract class ReedDatabase : RoomDatabase() {

    abstract fun bookDao(): BookDao

    companion object {
        const val FILE_NAME = "reed.db"

        /** Opens (or creates and seeds) the real database. Call once per app run. */
        fun create(context: Context): ReedDatabase =
            Room.databaseBuilder(context.applicationContext, ReedDatabase::class.java, FILE_NAME)
                .addCallback(SeedCallback())
                .build()

        /** A throw-away database that lives only in memory, for automated tests. */
        fun createInMemory(context: Context, seed: Boolean): ReedDatabase =
            Room.inMemoryDatabaseBuilder(context, ReedDatabase::class.java)
                .apply { if (seed) addCallback(SeedCallback()) }
                .build()
    }
}
