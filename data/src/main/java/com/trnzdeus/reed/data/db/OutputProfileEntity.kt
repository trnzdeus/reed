package com.trnzdeus.reed.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/**
 * An earphone profile (Step 36; Step 35's per-kind offsets, version 16, became the first rows): the Timing offset for
 * one audio output. [key]: "speaker", "wired", "bluetooth" (all Bluetooth devices, when Android hides which one) or
 * "bt:<address>" (one Bluetooth device). [offsetMs]: how many ms later (+) or earlier (−) the highlight is shown than
 * the player's position says. [name]: shown in Aa and Settings. [lastUsedAt]: when it was last in use (ms since 1970;
 * 0 = never).
 */
@Entity(tableName = "output_profiles")
data class OutputProfileEntity(
    @PrimaryKey val key: String,
    @ColumnInfo(name = "offset_ms") val offsetMs: Int,
    val name: String?,
    @ColumnInfo(name = "last_used_at", defaultValue = "0") val lastUsedAt: Long = 0,
)

@Dao
abstract class OutputProfileDao {
    @Query("SELECT * FROM output_profiles")
    abstract fun observe(): Flow<List<OutputProfileEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertIfNew(profile: OutputProfileEntity)

    @Query("UPDATE output_profiles SET offset_ms = :offsetMs, name = COALESCE(:name, name) WHERE `key` = :key")
    protected abstract suspend fun updateOffset(key: String, offsetMs: Int, name: String?)

    @Query("UPDATE output_profiles SET last_used_at = :at, name = COALESCE(:name, name) WHERE `key` = :key")
    protected abstract suspend fun updateUsed(key: String, name: String?, at: Long)

    /** Sets a profile's offset (creating the profile if it's new), keeping when it was last used. */
    @Transaction
    open suspend fun saveOffset(key: String, name: String?, offsetMs: Int) {
        insertIfNew(OutputProfileEntity(key, offsetMs, name))
        updateOffset(key, offsetMs, name)
    }

    /** Notes that a profile is in use now (creating it at 0 if it's new). */
    @Transaction
    open suspend fun markUsed(key: String, name: String?, at: Long) {
        insertIfNew(OutputProfileEntity(key, 0, name, at))
        updateUsed(key, name, at)
    }

    @Query("DELETE FROM output_profiles WHERE `key` = :key")
    abstract suspend fun delete(key: String)
}
