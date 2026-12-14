package tachiyomi.data

import android.util.Log
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * Test-only repair for databases left at schema version 22 by an older test/all build.
 *
 * That build used version 22 for the custom metadata columns before upstream's Tachiyomix 1.7
 * migration was rebased in as version 22. The old database therefore has the old schema plus
 * custom columns, so the real migration 23 failed with a duplicate column. This rebuilds the
 * tables with migration 22, applies migration 23, and keeps the old custom metadata values.
 */
internal object LegacyTestMigration {
    private const val OLD_TEST_VERSION = 22L
    private const val CURRENT_VERSION = 23L

    @Synchronized
    fun repair(connection: SQLiteConnection) {
        val version = connection.queryLong("PRAGMA user_version")
        val hasNewSchema =
            connection.queryLong("SELECT count(*) FROM pragma_table_info('manga') WHERE name = 'remote_alt_titles'") !=
                0L
        val hasCustomColumns =
            connection.queryLong("SELECT count(*) FROM pragma_table_info('manga') WHERE name = 'user_custom_title'") !=
                0L
        Log.i("LegacyTestMigration", "version=$version newSchema=$hasNewSchema custom=$hasCustomColumns")
        if (version != OLD_TEST_VERSION || hasNewSchema || !hasCustomColumns) return
        Log.i("LegacyTestMigration", "repairing old test database")

        connection.execSQL("PRAGMA foreign_keys = OFF")
        connection.execSQL("BEGIN IMMEDIATE")
        try {
            connection.execSQL("DROP TABLE IF EXISTS legacy_custom_metadata")
            connection.execSQL(
                "CREATE TABLE legacy_custom_metadata AS SELECT id, user_custom_title, user_custom_author, user_custom_artist, user_custom_description, user_custom_genre, user_custom_status FROM manga",
            )
            migration22.forEach(connection::execSQL)
            migration23.forEach(connection::execSQL)
            connection.execSQL(
                """
                UPDATE manga SET
                    user_custom_title = (SELECT legacy_custom_metadata.user_custom_title FROM legacy_custom_metadata WHERE legacy_custom_metadata.id = manga.id),
                user_custom_author = (SELECT legacy_custom_metadata.user_custom_author FROM legacy_custom_metadata WHERE legacy_custom_metadata.id = manga.id),
                user_custom_artist = (SELECT legacy_custom_metadata.user_custom_artist FROM legacy_custom_metadata WHERE legacy_custom_metadata.id = manga.id),
                user_custom_description = (SELECT legacy_custom_metadata.user_custom_description FROM legacy_custom_metadata WHERE legacy_custom_metadata.id = manga.id),
                user_custom_genre = (SELECT legacy_custom_metadata.user_custom_genre FROM legacy_custom_metadata WHERE legacy_custom_metadata.id = manga.id),
                user_custom_status = (SELECT legacy_custom_metadata.user_custom_status FROM legacy_custom_metadata WHERE legacy_custom_metadata.id = manga.id)
                WHERE id IN (SELECT id FROM legacy_custom_metadata)
                """.trimIndent(),
            )
            connection.execSQL("DROP TABLE legacy_custom_metadata")
            connection.execSQL("PRAGMA user_version = $CURRENT_VERSION")
            connection.execSQL("COMMIT")
        } catch (e: Throwable) {
            runCatching { connection.execSQL("ROLLBACK") }
            throw e
        } finally {
            connection.execSQL("PRAGMA foreign_keys = ON")
        }
    }

    private fun SQLiteConnection.queryLong(sql: String): Long {
        val statement = prepare(sql)
        return try {
            check(statement.step())
            statement.getLong(0)
        } finally {
            statement.close()
        }
    }

    private val migration22 = listOf(
        """
UPDATE source
SET language = CASE language WHEN 'all' THEN 'mul' ELSE 'und' END
WHERE language IN ('all', 'other')
""",
        """
UPDATE manga
SET remote_genre = (
    WITH RECURSIVE split(genre, rest) AS (
        SELECT NULL, manga.remote_genre || ', '
        UNION ALL
        SELECT substr(rest, 1, instr(rest, ', ') - 1), substr(rest, instr(rest, ', ') + 2)
        FROM split
        WHERE rest != ''
    )
    SELECT json_group_array(genre) FROM split WHERE genre != ''
)
WHERE remote_genre IS NOT NULL
""",
        """
DROP VIEW historyView
""",
        """
DROP VIEW libraryView
""",
        """
DROP VIEW updatesView
""",
        """
PRAGMA legacy_alter_table = 1
""",
        """
ALTER TABLE manga RENAME TO manga_temp
""",
        """
CREATE TABLE manga(
    id INTEGER NOT NULL PRIMARY KEY,
    source_id INTEGER NOT NULL,
    remote_url TEXT NOT NULL,
    remote_title TEXT NOT NULL,
    remote_author TEXT,
    remote_artist TEXT,
    remote_description TEXT,
    remote_genre TEXT,
    remote_status INTEGER NOT NULL,
    remote_cover TEXT,
    remote_update_strategy INTEGER NOT NULL,
    remote_memo BLOB NOT NULL,
    remote_alt_titles TEXT NOT NULL,
    remote_banner TEXT,
    remote_language TEXT,
    remote_original_language TEXT,
    remote_content_rating INTEGER,
    remote_rating TEXT,
    remote_reading_mode INTEGER,
    remote_external_links TEXT NOT NULL,
    remote_extra_info TEXT NOT NULL,
    remote_trackers TEXT NOT NULL,
    remote_stats TEXT NOT NULL,
    user_favorite_at INTEGER,
    user_notes TEXT NOT NULL,
    user_reader_flags INTEGER NOT NULL,
    user_chapter_flags INTEGER NOT NULL,
    state_chapter_last_update INTEGER,
    state_chapter_next_update INTEGER,
    state_chapter_fetch_interval INTEGER NOT NULL,
    state_cover_last_modified INTEGER,
    state_initialized INTEGER NOT NULL,
    UNIQUE(source_id, remote_url)
)
""",
        """
INSERT INTO manga(
    id, source_id, remote_url, remote_title, remote_author, remote_artist, remote_description, remote_genre,
    remote_status, remote_cover, remote_update_strategy, remote_memo, user_favorite_at, user_notes,
    user_reader_flags, user_chapter_flags, state_chapter_last_update, state_chapter_next_update,
    state_chapter_fetch_interval, state_cover_last_modified, state_initialized, remote_alt_titles, remote_language,
    remote_external_links, remote_extra_info, remote_trackers, remote_stats
)
SELECT
    id, source_id, remote_url, remote_title, remote_author, remote_artist, remote_description, remote_genre,
    remote_status, remote_cover, remote_update_strategy, remote_memo, user_favorite_at, user_notes,
    user_reader_flags, user_chapter_flags, state_chapter_last_update, state_chapter_next_update,
    state_chapter_fetch_interval, state_cover_last_modified, state_initialized,
    '[]',
    coalesce(
        (
            SELECT CASE source.language
                WHEN 'all' THEN 'mul'
                WHEN '' THEN 'und'
                WHEN 'other' THEN 'und'
                ELSE lower(source.language)
            END
            FROM source
            WHERE source.id = manga_temp.source_id
        ),
        'und'
    ),
    '[]',
    '[]',
    '{}',
    '{}'
FROM manga_temp
""",
        """
DROP TABLE manga_temp
""",
        """
CREATE INDEX manga_user_favorite_at_index ON manga(user_favorite_at) WHERE user_favorite_at IS NOT NULL
""",
        """
ALTER TABLE chapter RENAME TO chapter_temp
""",
        """
CREATE TABLE chapter(
    id INTEGER NOT NULL PRIMARY KEY,
    manga_id INTEGER NOT NULL,
    remote_url TEXT NOT NULL,
    remote_name TEXT NOT NULL,
    remote_scanlators TEXT NOT NULL,
    remote_volume TEXT,
    remote_number TEXT,
    remote_date_upload INTEGER,
    remote_order INTEGER NOT NULL,
    remote_memo BLOB NOT NULL,
    remote_language TEXT,
    remote_content_access INTEGER NOT NULL,
    remote_unlock_at INTEGER,
    remote_note TEXT,
    remote_thumbnail TEXT,
    remote_stats TEXT NOT NULL,
    remote_has_music INTEGER NOT NULL,
    user_read INTEGER NOT NULL,
    user_bookmark INTEGER NOT NULL,
    user_last_page_read INTEGER NOT NULL,
    state_date_fetch INTEGER NOT NULL,
    UNIQUE(manga_id, remote_url),
    FOREIGN KEY(manga_id) REFERENCES manga (id)
    ON DELETE CASCADE
)
""",
        """
INSERT INTO chapter(
    id, manga_id, remote_url, remote_name, remote_date_upload, remote_order, remote_memo, user_read, user_bookmark,
    user_last_page_read, state_date_fetch, remote_scanlators, remote_number, remote_language, remote_content_access,
    remote_stats, remote_has_music
)
SELECT
    id, manga_id, remote_url, remote_name, remote_date_upload, remote_order, remote_memo, user_read, user_bookmark,
    user_last_page_read, state_date_fetch,
    CASE WHEN trim(remote_scanlator) != '' THEN json_array(trim(remote_scanlator)) ELSE '[]' END,
    nullif(
        CASE
            WHEN remote_chapter_number <= -1 AND remote_chapter_number != -2 THEN ''
            WHEN round(remote_chapter_number, 3) = CAST(round(remote_chapter_number, 3) AS INTEGER)
            THEN CAST(CAST(round(remote_chapter_number, 3) AS INTEGER) AS TEXT)
            ELSE CAST(round(remote_chapter_number, 3) AS TEXT)
        END,
        ''
    ),
    (SELECT manga.remote_language FROM manga WHERE manga.id = chapter_temp.manga_id),
    0,
    '{}',
    0
FROM chapter_temp
""",
        """
DROP TABLE chapter_temp
""",
        """
CREATE INDEX chapter_state_date_fetch_index ON chapter(state_date_fetch)
""",
        """
CREATE INDEX chapter_unread_state_date_fetch_index ON chapter(state_date_fetch) WHERE user_read = 0
""",
        """
PRAGMA legacy_alter_table = 0
""",
        """
CREATE VIEW historyView AS
SELECT
    history.id AS id,
    manga.id AS mangaId,
    chapter.id AS chapterId,
    manga.remote_title AS title,
    manga.remote_cover AS thumbnailUrl,
    manga.source_id AS sourceId,
    manga.user_favorite_at IS NOT NULL AS favorite,
    manga.state_cover_last_modified AS coverLastModified,
    chapter.remote_number AS chapterNumber,
    history.read_at AS readAt,
    history.read_duration AS readDuration,
    max_read.read_at AS maxReadAt,
    max_read.chapter_id AS maxReadAtChapterId
FROM manga
JOIN chapter
ON manga.id = chapter.manga_id
JOIN history
ON chapter.id = history.chapter_id
JOIN (
    SELECT manga_id, chapter_id, MAX(read_at) AS read_at
    FROM history
    GROUP BY manga_id
) AS max_read
ON chapter.manga_id = max_read.manga_id
""",
        """
CREATE VIEW libraryView AS
SELECT
    M.*,
    coalesce(C.total, 0) AS totalCount,
    coalesce(C.readCount, 0) AS readCount,
    C.latestUpload AS latestUpload,
    C.fetchedAt AS chapterFetchedAt,


    CASE WHEN EXISTS (SELECT 0 FROM excluded_scanlator WHERE excluded_scanlator.manga_id = M.id)
    THEN (
        SELECT max(history.read_at)
        FROM history
        JOIN chapter
        ON chapter.id = history.chapter_id
        WHERE history.manga_id = M.id
        AND EXISTS (
            SELECT 1
            FROM chapter EC
            JOIN json_each(iif(json_array_length(EC.remote_scanlators) = 0, '[""]', EC.remote_scanlators)) S
            WHERE EC.id = chapter.id
            AND S.value NOT IN (SELECT scanlator FROM excluded_scanlator ES WHERE ES.manga_id = EC.manga_id)
        )
    )
    ELSE (SELECT max(history.read_at) FROM history WHERE history.manga_id = M.id)
    END AS lastRead,
    coalesce(C.bookmarkCount, 0) AS bookmarkCount,
    coalesce(MC.categories, '0') AS categories
FROM manga M
LEFT JOIN (
    SELECT
        chapter.manga_id,
        count(*) AS total,
        sum(user_read) AS readCount,
        max(chapter.remote_date_upload) AS latestUpload,
        max(chapter.state_date_fetch) AS fetchedAt,
        sum(chapter.user_bookmark) AS bookmarkCount
    FROM chapter
    WHERE EXISTS (
        SELECT 1
        FROM chapter EC
        JOIN json_each(iif(json_array_length(EC.remote_scanlators) = 0, '[""]', EC.remote_scanlators)) S
        WHERE EC.id = chapter.id
        AND S.value NOT IN (SELECT scanlator FROM excluded_scanlator ES WHERE ES.manga_id = EC.manga_id)
    )
    AND chapter.manga_id IN (SELECT id FROM manga WHERE user_favorite_at IS NOT NULL)
    GROUP BY chapter.manga_id
) AS C
ON M.id = C.manga_id
LEFT JOIN (
    SELECT manga_id, group_concat(category_id) AS categories
    FROM manga_category
    WHERE manga_id IN (SELECT id FROM manga WHERE user_favorite_at IS NOT NULL)
    GROUP BY manga_id
) AS MC
ON MC.manga_id = M.id
WHERE M.user_favorite_at IS NOT NULL
""",
        """
CREATE VIEW updatesView AS
SELECT
    manga.id AS mangaId,
    manga.remote_title AS mangaTitle,
    chapter.id AS chapterId,
    chapter.remote_name AS chapterName,
    chapter.remote_scanlators AS scanlators,
    chapter.remote_url AS chapterUrl,
    chapter.user_read AS read,
    chapter.user_bookmark AS bookmark,
    chapter.user_last_page_read AS lastPageRead,
    manga.source_id AS sourceId,
    manga.user_favorite_at IS NOT NULL AS favorite,
    manga.remote_cover AS thumbnailUrl,
    manga.state_cover_last_modified AS coverLastModified,
    chapter.remote_date_upload AS dateUpload,
    chapter.state_date_fetch AS dateFetch,

    (
        SELECT min(ES.scanlator)
        FROM chapter EC
        JOIN json_each(iif(json_array_length(EC.remote_scanlators) = 0, '[""]', EC.remote_scanlators)) S
        JOIN excluded_scanlator ES ON ES.manga_id = EC.manga_id AND ES.scanlator = S.value
        WHERE EC.id = chapter.id
        HAVING count(*) = max(1, json_array_length(EC.remote_scanlators))
    ) AS excludedScanlator
FROM manga JOIN chapter
ON manga.id = chapter.manga_id
WHERE user_favorite_at IS NOT NULL
AND state_date_fetch > user_favorite_at
ORDER BY state_date_fetch DESC
""",
    )

    private val migration23 = listOf(
        """
ALTER TABLE manga ADD COLUMN user_custom_title TEXT
""",
        """
ALTER TABLE manga ADD COLUMN user_custom_author TEXT
""",
        """
ALTER TABLE manga ADD COLUMN user_custom_artist TEXT
""",
        """
ALTER TABLE manga ADD COLUMN user_custom_description TEXT
""",
        """
ALTER TABLE manga ADD COLUMN user_custom_genre TEXT
""",
        """
ALTER TABLE manga ADD COLUMN user_custom_status INTEGER
""",
        """
DROP VIEW historyView
""",
        """
CREATE VIEW historyView AS
SELECT
    history.id AS id,
    manga.id AS mangaId,
    chapter.id AS chapterId,
    manga.remote_title AS title,
    manga.user_custom_title AS customTitle,
    manga.remote_cover AS thumbnailUrl,
    manga.source_id AS sourceId,
    manga.user_favorite_at IS NOT NULL AS favorite,
    manga.state_cover_last_modified AS coverLastModified,
    chapter.remote_number AS chapterNumber,
    history.read_at AS readAt,
    history.read_duration AS readDuration,
    max_read.read_at AS maxReadAt,
    max_read.chapter_id AS maxReadAtChapterId
FROM manga
JOIN chapter
ON manga.id = chapter.manga_id
JOIN history
ON chapter.id = history.chapter_id
JOIN (
    SELECT manga_id, chapter_id, MAX(read_at) AS read_at
    FROM history
    GROUP BY manga_id
) AS max_read
ON chapter.manga_id = max_read.manga_id
""",
        """
DROP VIEW updatesView
""",
        """
CREATE VIEW updatesView AS
SELECT
    manga.id AS mangaId,
    COALESCE(NULLIF(TRIM(manga.user_custom_title), ''), manga.remote_title) AS mangaTitle,
    chapter.id AS chapterId,
    chapter.remote_name AS chapterName,
    chapter.remote_scanlators AS scanlators,
    chapter.remote_url AS chapterUrl,
    chapter.user_read AS read,
    chapter.user_bookmark AS bookmark,
    chapter.user_last_page_read AS lastPageRead,
    manga.source_id AS sourceId,
    manga.user_favorite_at IS NOT NULL AS favorite,
    manga.remote_cover AS thumbnailUrl,
    manga.state_cover_last_modified AS coverLastModified,
    chapter.remote_date_upload AS dateUpload,
    chapter.state_date_fetch AS dateFetch,

    (
        SELECT min(ES.scanlator)
        FROM chapter EC
        JOIN json_each(iif(json_array_length(EC.remote_scanlators) = 0, '[""]', EC.remote_scanlators)) S
        JOIN excluded_scanlator ES ON ES.manga_id = EC.manga_id AND ES.scanlator = S.value
        WHERE EC.id = chapter.id
        HAVING count(*) = max(1, json_array_length(EC.remote_scanlators))
    ) AS excludedScanlator
FROM manga JOIN chapter
ON manga.id = chapter.manga_id
WHERE user_favorite_at IS NOT NULL
AND state_date_fetch > user_favorite_at
ORDER BY state_date_fetch DESC
""",
        """
DROP VIEW libraryView
""",
        """
CREATE VIEW libraryView AS
SELECT
    M.*,
    coalesce(C.total, 0) AS totalCount,
    coalesce(C.readCount, 0) AS readCount,
    C.latestUpload AS latestUpload,
    C.fetchedAt AS chapterFetchedAt,


    CASE WHEN EXISTS (SELECT 0 FROM excluded_scanlator WHERE excluded_scanlator.manga_id = M.id)
    THEN (
        SELECT max(history.read_at)
        FROM history
        JOIN chapter
        ON chapter.id = history.chapter_id
        WHERE history.manga_id = M.id
        AND EXISTS (
            SELECT 1
            FROM chapter EC
            JOIN json_each(iif(json_array_length(EC.remote_scanlators) = 0, '[""]', EC.remote_scanlators)) S
            WHERE EC.id = chapter.id
            AND S.value NOT IN (SELECT scanlator FROM excluded_scanlator ES WHERE ES.manga_id = EC.manga_id)
        )
    )
    ELSE (SELECT max(history.read_at) FROM history WHERE history.manga_id = M.id)
    END AS lastRead,
    coalesce(C.bookmarkCount, 0) AS bookmarkCount,
    coalesce(MC.categories, '0') AS categories
FROM manga M
LEFT JOIN (
    SELECT
        chapter.manga_id,
        count(*) AS total,
        sum(user_read) AS readCount,
        max(chapter.remote_date_upload) AS latestUpload,
        max(chapter.state_date_fetch) AS fetchedAt,
        sum(chapter.user_bookmark) AS bookmarkCount
    FROM chapter
    WHERE EXISTS (
        SELECT 1
        FROM chapter EC
        JOIN json_each(iif(json_array_length(EC.remote_scanlators) = 0, '[""]', EC.remote_scanlators)) S
        WHERE EC.id = chapter.id
        AND S.value NOT IN (SELECT scanlator FROM excluded_scanlator ES WHERE ES.manga_id = EC.manga_id)
    )
    AND chapter.manga_id IN (SELECT id FROM manga WHERE user_favorite_at IS NOT NULL)
    GROUP BY chapter.manga_id
) AS C
ON M.id = C.manga_id
LEFT JOIN (
    SELECT manga_id, group_concat(category_id) AS categories
    FROM manga_category
    WHERE manga_id IN (SELECT id FROM manga WHERE user_favorite_at IS NOT NULL)
    GROUP BY manga_id
) AS MC
ON MC.manga_id = M.id
WHERE M.user_favorite_at IS NOT NULL
""",
    )
}
