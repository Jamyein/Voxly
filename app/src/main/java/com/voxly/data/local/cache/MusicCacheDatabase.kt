package com.voxly.data.local.cache

import android.content.Context
import android.content.SharedPreferences
import androidx.room.*
import androidx.room.migration.Migration
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Room Database for music library cache.
 * Provides fast access to cached audio files and album thumbnails.
 */
@Database(
    entities = [
        CachedAudioFileEntity::class,
        AlbumThumbnailEntity::class,
        ArtistLinkEntity::class,
        RecentEditEntity::class,
        EnrichmentJobEntity::class,
        DirectorySnapshotEntity::class,
        AlbumSortOrderEntity::class,
        AggregateSnapshotEntity::class,
    ],
    // v15: replaced the polymorphic `id` String primary key (MediaStore _ID at
    // scan time, `path.hashCode()` after the first save) with `path` itself on
    // `CachedAudioFileEntity` and `EnrichmentJobEntity`. See lesson.md #24 + #25
    // for the cross-workspace cache-collision bug this fixes. The migration is
    // intentionally destructive: cache data is rebuildable from MediaStore, and
    // the old `id` (32-bit hash) is meaningless under the new schema anyway.
    // v16: added pre-computed sortTitle/sortAlbum columns to eliminate
    // COALESCE in ORDER BY clauses so SQLite can use B-tree indices.
    // v17: added aggregate_snapshot — persisted album/artist structures so
    // cold start renders without re-running the pinyin-sort rebuild.
    // v18: removed the FTS4 `cached_audio_files_fts` virtual table + its sync
    // triggers. Search no longer uses FTS (the default `simple` tokenizer is
    // ASCII-only and silently returns nothing for CJK metadata, and it ignored
    // the library filters — lesson #36); the unified search filters the
    // already-materialized filtered library flow instead.
    // v19: clears album values that were fabricated by MediaStore (the parent
    // folder name is written when a file has no ALBUM tag). Those rows now render
    // as "Unknown album" and are re-read from the file on the next refresh.
    version = 19,
    exportSchema = false
)
/**
 * Cache database uses destructive migration (fallbackToDestructiveMigration) and exportSchema = false
 * because:
 * 1. Data is expendable - can be re-scanned from MediaStore
 * 2. No external schema validation needed
 * 3. Simplifies migration management for cache data
 */
@TypeConverters(RoomTypeConverters::class)
abstract class MusicCacheDatabase : RoomDatabase() {
    abstract fun audioFileDao(): CachedAudioFileDao
    abstract fun albumThumbnailDao(): AlbumThumbnailDao
    abstract fun artistLinkDao(): ArtistLinkDao
    abstract fun albumSummaryDao(): AlbumSummaryDao
    abstract fun recentEditDao(): RecentEditDao
    abstract fun enrichmentJobDao(): EnrichmentJobDao
    abstract fun directorySnapshotDao(): DirectorySnapshotDao
    abstract fun aggregateSnapshotDao(): AggregateSnapshotDao

    companion object {
        const val DATABASE_NAME = "music_cache.db"
    }
}

/**
 * Type converters for complex data types.
 * Uses Kotlinx Serialization instead of Gson TypeToken to avoid obfuscation issues.
 */
class RoomTypeConverters {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    // Map<String, String> for customFields
    @TypeConverter
    fun fromStringMap(value: Map<String, String>?): String? {
        return value?.let {
            json.encodeToString(it)
        }
    }

    @TypeConverter
    fun toStringMap(value: String?): Map<String, String>? {
        return value?.let {
            try {
                json.decodeFromString<Map<String, String>>(it)
            } catch (e: Exception) {
                emptyMap()
            }
        }
    }
}

/**
 * Database provider using Hilt dependency injection.
 * Uses SharedPreferences to track data format version for smart migration.
 */
@Singleton
class MusicCacheDatabaseProvider @Inject constructor(
    @ApplicationContext private val context: Context
) {
    @Volatile
    private var instance: MusicCacheDatabase? = null

    private val prefs: SharedPreferences by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun getDatabase(): MusicCacheDatabase {
        if (instance != null) return instance!!
        return synchronized(this) {
            if (instance != null) return instance!!
            val builder = Room.databaseBuilder(
                context.applicationContext,
                MusicCacheDatabase::class.java,
                MusicCacheDatabase.DATABASE_NAME
            )
                // Enable WAL mode for better concurrent performance
                .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                // Destructive migration for cache database - data can be re-scanned
                .fallbackToDestructiveMigration(dropAllTables = true)
                // Migration from version 2 to 3: adds year index
                .addMigrations(object : Migration(2, 3) {
                    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        // Create index on year column for faster year-based filtering
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_cached_audio_files_year` ON `cached_audio_files` (`year`)")
                    }
                })
                // Migration from version 3 to 5: skip v4 (album_art_file_cache table was removed)
                .addMigrations(object : Migration(3, 5) {
                    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        // Create album_info table
                        db.execSQL("""
                            CREATE TABLE IF NOT EXISTS `album_info` (
                                `id` TEXT PRIMARY KEY NOT NULL,
                                `albumName` TEXT NOT NULL,
                                `albumArtist` TEXT,
                                `year` TEXT,
                                `yearHash` TEXT NOT NULL,
                                `sampleRate` INTEGER NOT NULL DEFAULT 0,
                                `bitrate` INTEGER NOT NULL DEFAULT 0,
                                `contentHash` TEXT NOT NULL,
                                `songCount` INTEGER NOT NULL DEFAULT 0,
                                `lastUpdatedAt` INTEGER NOT NULL
                            )
                        """)
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_album_info_name_artist` ON `album_info` (`albumName`, `albumArtist`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_album_info_year` ON `album_info` (`year`)")
                    }
                })
                // Migration from version 5 to 6: adds artistId, mimeType, dateAdded columns to cached_audio_files
                .addMigrations(object : Migration(5, 6) {
                    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL("ALTER TABLE `cached_audio_files` ADD COLUMN `mimeType` TEXT")
                        db.execSQL("ALTER TABLE `cached_audio_files` ADD COLUMN `artistId` INTEGER")
                        db.execSQL("ALTER TABLE `cached_audio_files` ADD COLUMN `dateAdded` INTEGER NOT NULL DEFAULT 0")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_cached_audio_files_artistId` ON `cached_audio_files` (`artistId`)")
                    }
                })
                // Migration from version 6 to 7: adds album_sort_order table for cached sort orders
                .addMigrations(object : Migration(6, 7) {
                    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL("""
                            CREATE TABLE IF NOT EXISTS `album_sort_order` (
                                `sortOption` TEXT PRIMARY KEY NOT NULL,
                                `albumIds` TEXT NOT NULL,
                                `contentHash` TEXT NOT NULL,
                                `lastUpdatedAt` INTEGER NOT NULL
                            )
                        """)
                    }
                })
                // Migration from version 7 to 8: adds artist_links table and album_summary_view
                .addMigrations(object : Migration(7, 8) {
                    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        // Create artist_links table
                        db.execSQL("""
                            CREATE TABLE IF NOT EXISTS `artist_links` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `trackId` TEXT NOT NULL,
                                `artistName` TEXT NOT NULL
                            )
                        """)
                        // Create indices for artist_links
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_artist_links_artistName` ON `artist_links` (`artistName`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_artist_links_trackId` ON `artist_links` (`trackId`)")
                        
                        // Create album_summary_view
                        db.execSQL("""
                            CREATE VIEW IF NOT EXISTS `album_summary_view` AS
                            SELECT 
                                SUBSTR(MD5(album_artist || album), 1, 16) AS albumKey,
                                album AS albumTitle,
                                album_artist AS albumArtist,
                                COUNT(*) AS songCount,
                                MAX(year) AS year,
                                MAX(sample_rate) AS maxSampleRate,
                                MAX(id) AS coverId
                            FROM cached_audio_files
                            WHERE album IS NOT NULL AND album != ''
                            GROUP BY album_artist, album
                        """)
                    }
                })
                // Migration from version 9 to 10: adds FTS4 table for full-text search
                .addMigrations(object : Migration(9, 10) {
                    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        // Create FTS4 virtual table for full-text search on title, artist, album
                        db.execSQL("""
                            CREATE VIRTUAL TABLE IF NOT EXISTS `cached_audio_files_fts` 
                            USING fts4(content='cached_audio_files', title, artist, album)
                        """)
                        // Populate FTS table with existing data
                        db.execSQL("""
                            INSERT INTO cached_audio_files_fts(rowid, title, artist, album)
                            SELECT rowid, title, artist, album FROM cached_audio_files
                        """)
                    }
                })
                // Migration from version 10 to 11: adds enrichment_jobs table
                .addMigrations(object : Migration(10, 11) {
                    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL("""
                            CREATE TABLE IF NOT EXISTS `enrichment_jobs` (
                                `id` TEXT PRIMARY KEY NOT NULL,
                                `filePath` TEXT NOT NULL,
                                `status` INTEGER NOT NULL,
                                `attemptCount` INTEGER NOT NULL DEFAULT 0,
                                `createdAt` INTEGER NOT NULL,
                                `updatedAt` INTEGER NOT NULL
                            )
                        """)
                        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_enrichment_jobs_filePath` ON `enrichment_jobs` (`filePath`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_enrichment_jobs_status` ON `enrichment_jobs` (`status`)")
                    }
                })
                // Migration from version 11 to 12: adds lastEditedByUserAt column
                .addMigrations(object : Migration(11, 12) {
                    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL("ALTER TABLE `cached_audio_files` ADD COLUMN `lastEditedByUserAt` INTEGER")
                    }
                })
                // Migration from version 12 to 13: adds ReplayGain 2.0 columns and registers
                // AlbumSortOrderEntity. Missing column → destructive is acceptable per current
                // policy, but a no-op explicit migration keeps the chain auditable.
                .addMigrations(object : Migration(12, 13) {
                    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL("ALTER TABLE `cached_audio_files` ADD COLUMN `replayGainTruePeak` REAL")
                        db.execSQL("ALTER TABLE `cached_audio_files` ADD COLUMN `replayGainTrackLoudness` REAL")
                        db.execSQL("ALTER TABLE `cached_audio_files` ADD COLUMN `replayGainAlbumLoudness` REAL")
                        db.execSQL("ALTER TABLE `cached_audio_files` ADD COLUMN `replayGainTrackRange` REAL")
                        db.execSQL("ALTER TABLE `cached_audio_files` ADD COLUMN `replayGainAlbumRange` REAL")
                        db.execSQL("ALTER TABLE `cached_audio_files` ADD COLUMN `replayGainReferenceLoudness` REAL")
                    }
                })
                // Migration from version 15 to 16: adds pre-computed sortTitle/sortAlbum
                // columns to eliminate COALESCE in ORDER BY (COALESCE prevents B-tree
                // index usage, forcing full-table scan + sort on every query).
                .addMigrations(object : Migration(15, 16) {
                    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL("ALTER TABLE `cached_audio_files` ADD COLUMN `sortTitle` TEXT NOT NULL DEFAULT ''")
                        db.execSQL("ALTER TABLE `cached_audio_files` ADD COLUMN `sortAlbum` TEXT NOT NULL DEFAULT ''")
                        // Populate from existing data
                        db.execSQL("UPDATE `cached_audio_files` SET `sortTitle` = COALESCE(`title`, `name`), `sortAlbum` = COALESCE(`album`, '')")
                        // Create indices for the new sort columns
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_cached_audio_files_sortTitle` ON `cached_audio_files` (`sortTitle`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_cached_audio_files_sortAlbum` ON `cached_audio_files` (`sortAlbum`)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_cached_audio_files_artist_sort` ON `cached_audio_files` (`artist`, `sortAlbum`, `trackNumber`, `sortTitle`)")
                    }
                })
                // Migration from version 16 to 17: adds aggregate_snapshot table
                // (persisted album/artist structures for instant cold start).
                .addMigrations(object : Migration(16, 17) {
                    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL("""
                            CREATE TABLE IF NOT EXISTS `aggregate_snapshot` (
                                `id` INTEGER PRIMARY KEY NOT NULL,
                                `fingerprint` TEXT NOT NULL,
                                `albumsJson` TEXT NOT NULL,
                                `artistsJson` TEXT NOT NULL,
                                `savedAt` INTEGER NOT NULL
                            )
                        """)
                    }
                })
                // Migration from version 17 to 18: drops the FTS4 virtual table
                // and its sync triggers. Search no longer uses FTS (lesson #36);
                // the unified search filters the materialized filtered-library
                // flow. DROP TABLE on the virtual table also removes its shadow
                // tables; the triggers reference it from cached_audio_files and
                // would error on the next write, so drop them explicitly.
                .addMigrations(object : Migration(17, 18) {
                    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        db.execSQL("DROP TRIGGER IF EXISTS `room_fts_content_sync_cached_audio_files_fts_BEFORE_UPDATE`")
                        db.execSQL("DROP TRIGGER IF EXISTS `room_fts_content_sync_cached_audio_files_fts_BEFORE_DELETE`")
                        db.execSQL("DROP TRIGGER IF EXISTS `room_fts_content_sync_cached_audio_files_fts_AFTER_UPDATE`")
                        db.execSQL("DROP TRIGGER IF EXISTS `room_fts_content_sync_cached_audio_files_fts_AFTER_INSERT`")
                        db.execSQL("DROP TABLE IF EXISTS `cached_audio_files_fts`")
                    }
                })
                // Migration from version 18 to 19: rows whose album equals the parent
                // folder name may carry MediaStore's synthesized ALBUM (the scanner writes
                // the folder name when a file has no tag). Mark them for a one-time re-read
                // (fileLastModifiedAt = 0) instead of clearing the value: a file whose real
                // tag happens to equal its folder name must keep it, and only reading the
                // file can tell the two cases apart. [AudioFileScanner.reReadStaleMetadata]
                // repairs the rows at the next app start.
                .addMigrations(object : Migration(18, 19) {
                    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                        val markedPaths = ArrayList<String>()
                        db.query(
                            "SELECT path, album FROM cached_audio_files " +
                                "WHERE album IS NOT NULL AND album != ''"
                        ).use { cursor ->
                            val pathIndex = cursor.getColumnIndexOrThrow("path")
                            val albumIndex = cursor.getColumnIndexOrThrow("album")
                            while (cursor.moveToNext()) {
                                val path = cursor.getString(pathIndex) ?: continue
                                val album = cursor.getString(albumIndex) ?: continue
                                val folderName = path.trimEnd('/').substringAfterLast('/')
                                if (folderName.isNotEmpty() && album == folderName) {
                                    markedPaths.add(path)
                                }
                            }
                        }
                        markedPaths.chunked(500).forEach { chunk ->
                            val placeholders = chunk.joinToString(",") { "?" }
                            db.execSQL(
                                "UPDATE cached_audio_files SET fileLastModifiedAt = 0 " +
                                    "WHERE path IN ($placeholders)",
                                chunk.toTypedArray()
                            )
                        }
                        // Group content changes while the rows are repaired.
                        db.execSQL("DELETE FROM aggregate_snapshot")
                    }
                })

            val newInstance = builder.build()
            prefs.edit().putInt(KEY_DATA_FORMAT_VERSION, CURRENT_DATA_FORMAT_VERSION).apply()
            instance = newInstance
            newInstance
        }
    }

    /**
     * Get current data format version.
     */
    fun getDataFormatVersion(): Int = prefs.getInt(KEY_DATA_FORMAT_VERSION, 1)

    /**
     * Clear all data from the database and reset data format version.
     */
    suspend fun clearAllData() {
        getDatabase().clearAllTables()
        prefs.edit().putInt(KEY_DATA_FORMAT_VERSION, CURRENT_DATA_FORMAT_VERSION).apply()
    }

    companion object {
        private const val PREFS_NAME = "music_cache_meta"
        private const val KEY_DATA_FORMAT_VERSION = "data_format_version"
        // MUST match the Room @Database(version = ...) annotation above.
        // Bump this whenever you add a new migration or change the version.
        private const val CURRENT_DATA_FORMAT_VERSION = 19
    }
}
