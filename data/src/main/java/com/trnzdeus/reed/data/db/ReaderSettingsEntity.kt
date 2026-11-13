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
 * Reed's settings: ONE row (id = 1). No row yet = the defaults. Added in version 4.
 * @param theme "PAPER", "SEPIA", "NIGHT", or null = follow the phone's light/dark mode
 * @param askedNotifications true once Reed has asked for the notification permission (asked only once). Version 6.
 * @param highlightStyle the listening highlight: "FLOW", "SENTENCE" or "OFF". Version 10.
 * @param importHelpSeen true once the "Which files work" import help has been shown (it opens by itself once). Version 11.
 * @param prepareMode the preparing mode for new books, "AUTOMATIC" or "PICK"; [prepareAsked] true once the ask-once panel
 *   was answered; [onlyWhileCharging] / [pauseBelow20] the battery switches for background preparing. Version 12.
 * @param askedBluetooth true once Reed has asked for "Nearby devices" (earphone names; asked only once). Version 17.
 */
@Entity(tableName = "reader_settings")
data class ReaderSettingsEntity(
    @PrimaryKey val id: Int = SINGLE_ROW,
    @ColumnInfo(name = "text_size_sp") val textSizeSp: Int,
    val theme: String?,
    @ColumnInfo(name = "asked_notifications", defaultValue = "0") val askedNotifications: Boolean = false,
    @ColumnInfo(name = "highlight_style", defaultValue = "FLOW") val highlightStyle: String = "FLOW",
    @ColumnInfo(name = "import_help_seen", defaultValue = "0") val importHelpSeen: Boolean = false,
    @ColumnInfo(name = "prepare_mode", defaultValue = "AUTOMATIC") val prepareMode: String = "AUTOMATIC",
    @ColumnInfo(name = "prepare_asked", defaultValue = "0") val prepareAsked: Boolean = false,
    @ColumnInfo(name = "only_while_charging", defaultValue = "0") val onlyWhileCharging: Boolean = false,
    @ColumnInfo(name = "pause_below_20", defaultValue = "1") val pauseBelow20: Boolean = true,
    @ColumnInfo(name = "asked_bluetooth", defaultValue = "0") val askedBluetooth: Boolean = false,
) {
    companion object {
        const val SINGLE_ROW = 1
    }
}

@Dao
interface ReaderSettingsDao {
    /** The settings row, as a stream (null until settings are first saved). */
    @Query("SELECT * FROM reader_settings WHERE id = 1")
    fun observe(): Flow<ReaderSettingsEntity?>

    @Query("SELECT * FROM reader_settings WHERE id = 1")
    suspend fun get(): ReaderSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(settings: ReaderSettingsEntity)
}
