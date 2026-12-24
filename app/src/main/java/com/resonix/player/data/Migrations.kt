package com.resonix.player.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Every schema change since the 0.1.0 baseline (database version 3) goes here, oldest first.
 *
 * Write the SQL by hand against the exported schema JSON (`app/schemas/`), not by copying what Room
 * generates, and keep column definitions identical to the entity so Room's schema validation passes.
 * Example, for a new nullable column on `tracks` (database version 6):
 *
 * ```
 * private val MIGRATION_5_6 = object : Migration(5, 6) {
 *     override fun migrate(db: SupportSQLiteDatabase) {
 *         db.execSQL("ALTER TABLE tracks ADD COLUMN genre TEXT")
 *     }
 * }
 * ```
 */
object Migrations {

    /**
     * 3 -> 4: playlists. Two new tables, nothing existing is touched. The statements are exactly what
     * Room generates for [Playlist] and [PlaylistEntry].
     */
    private val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `playlists` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`name` TEXT NOT NULL, " +
                    "`createdAtSec` INTEGER NOT NULL)"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `playlist_tracks` (" +
                    "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`playlistId` INTEGER NOT NULL, " +
                    "`trackUri` TEXT NOT NULL, " +
                    "`position` INTEGER NOT NULL)"
            )
        }
    }

    /**
     * 4 -> 5: the data the extra sort orders and the quick rescan need — track / disc number, file
     * name and path, the time a song was first seen, and the file's size. Six new columns on
     * `tracks`; nothing is removed. The defaults only fill the rows that already exist (the entity
     * has no default of its own, which Room accepts). The first start after the update scans every
     * folder once (SCANNER_VERSION in PlayerViewModel) and fills the real values in.
     *
     * `addedToLibrarySec` starts out as the file's own date, so "Date added to library" is already
     * in a sensible order before that scan has run.
     */
    private val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `tracks` ADD COLUMN `trackNumber` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `tracks` ADD COLUMN `discNumber` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `tracks` ADD COLUMN `fileName` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `tracks` ADD COLUMN `filePath` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `tracks` ADD COLUMN `addedToLibrarySec` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE `tracks` ADD COLUMN `fileSize` INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE `tracks` SET `addedToLibrarySec` = `dateAddedSec`")
        }
    }

    val ALL: Array<Migration> = arrayOf(MIGRATION_3_4, MIGRATION_4_5)
}
