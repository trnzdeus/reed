package com.trnzdeus.reed.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * The Timing offset (Step 35) for one kind of audio output ("speaker", "wired", "bluetooth"; Step 36 adds one key per
 * earphone): how many ms later (+) or earlier (−) the highlight is shown than the player's position says.
 */
@Entity(tableName = "output_offsets")
data class OutputOffsetEntity(
    @PrimaryKey val key: String,
    @ColumnInfo(name = "offset_ms") val offsetMs: Int,
)

@Dao
interface OutputOffsetDao {
    @Query("SELECT * FROM output_offsets")
    fun observe(): Flow<List<OutputOffsetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(offset: OutputOffsetEntity)
}
