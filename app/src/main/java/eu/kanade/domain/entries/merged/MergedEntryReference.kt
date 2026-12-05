package eu.kanade.domain.entries.merged

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import tachiyomi.data.handlers.anime.AnimeDatabaseHandler
import tachiyomi.data.handlers.manga.MangaDatabaseHandler
import tachiyomi.data.handlers.novel.NovelDatabaseHandler

@Immutable
data class MergedEntryReference(
    val id: Long,
    val mergeId: Long,
    val entryId: Long,
    val sourceId: Long,
    val entryUrl: String,
    val entryTitle: String,
    val priority: Int = 0,
    val getUpdates: Boolean = true,
)

class MangaMergedRepository(
    private val handler: MangaDatabaseHandler,
) {
    fun subscribe(mergeId: Long): Flow<List<MergedEntryReference>> {
        return handler.subscribeToList { db ->
            db.merged_manga_referencesQueries.getByMergeId(mergeId)
        }.map { rows ->
            rows.map { row ->
                MergedEntryReference(
                    id = row._id,
                    mergeId = row.merge_id,
                    entryId = row.entry_id,
                    sourceId = row.source_id,
                    entryUrl = row.entry_url,
                    entryTitle = row.entry_title,
                    priority = row.priority.toInt(),
                    getUpdates = row.get_updates,
                )
            }
        }
    }

    suspend fun getAll(mergeId: Long): List<MergedEntryReference> {
        return handler.awaitList { db ->
            db.merged_manga_referencesQueries.getByMergeId(mergeId)
        }.map { row ->
            MergedEntryReference(
                id = row._id,
                mergeId = row.merge_id,
                entryId = row.entry_id,
                sourceId = row.source_id,
                entryUrl = row.entry_url,
                entryTitle = row.entry_title,
                priority = row.priority.toInt(),
                getUpdates = row.get_updates,
            )
        }
    }

    suspend fun insert(
        mergeId: Long,
        entryId: Long,
        sourceId: Long,
        entryUrl: String,
        entryTitle: String,
        priority: Int = 0,
        getUpdates: Boolean = true,
    ) {
        handler.await { db ->
            db.merged_manga_referencesQueries.insert(
                mergeId = mergeId,
                entryId = entryId,
                sourceId = sourceId,
                entryUrl = entryUrl,
                entryTitle = entryTitle,
                priority = priority.toLong(),
                getUpdates = getUpdates,
            )
        }
    }

    suspend fun deleteById(id: Long) {
        handler.await { db ->
            db.merged_manga_referencesQueries.deleteById(id)
        }
    }
}

class AnimeMergedRepository(
    private val handler: AnimeDatabaseHandler,
) {
    fun subscribe(mergeId: Long): Flow<List<MergedEntryReference>> {
        return handler.subscribeToList { db ->
            db.merged_anime_referencesQueries.getByMergeId(mergeId)
        }.map { rows ->
            rows.map { row ->
                MergedEntryReference(
                    id = row._id,
                    mergeId = row.merge_id,
                    entryId = row.entry_id,
                    sourceId = row.source_id,
                    entryUrl = row.entry_url,
                    entryTitle = row.entry_title,
                    priority = row.priority.toInt(),
                    getUpdates = row.get_updates,
                )
            }
        }
    }

    suspend fun getAll(mergeId: Long): List<MergedEntryReference> {
        return handler.awaitList { db ->
            db.merged_anime_referencesQueries.getByMergeId(mergeId)
        }.map { row ->
            MergedEntryReference(
                id = row._id,
                mergeId = row.merge_id,
                entryId = row.entry_id,
                sourceId = row.source_id,
                entryUrl = row.entry_url,
                entryTitle = row.entry_title,
                priority = row.priority.toInt(),
                getUpdates = row.get_updates,
            )
        }
    }

    suspend fun insert(
        mergeId: Long,
        entryId: Long,
        sourceId: Long,
        entryUrl: String,
        entryTitle: String,
        priority: Int = 0,
        getUpdates: Boolean = true,
    ) {
        handler.await { db ->
            db.merged_anime_referencesQueries.insert(
                mergeId = mergeId,
                entryId = entryId,
                sourceId = sourceId,
                entryUrl = entryUrl,
                entryTitle = entryTitle,
                priority = priority.toLong(),
                getUpdates = getUpdates,
            )
        }
    }

    suspend fun deleteById(id: Long) {
        handler.await { db ->
            db.merged_anime_referencesQueries.deleteById(id)
        }
    }
}

class NovelMergedRepository(
    private val handler: NovelDatabaseHandler,
) {
    fun subscribe(mergeId: Long): Flow<List<MergedEntryReference>> {
        return handler.subscribeToList { db ->
            db.merged_novel_referencesQueries.getByMergeId(mergeId)
        }.map { rows ->
            rows.map { row ->
                MergedEntryReference(
                    id = row._id,
                    mergeId = row.merge_id,
                    entryId = row.entry_id,
                    sourceId = row.source_id,
                    entryUrl = row.entry_url,
                    entryTitle = row.entry_title,
                    priority = row.priority.toInt(),
                    getUpdates = row.get_updates,
                )
            }
        }
    }

    suspend fun getAll(mergeId: Long): List<MergedEntryReference> {
        return handler.awaitList { db ->
            db.merged_novel_referencesQueries.getByMergeId(mergeId)
        }.map { row ->
            MergedEntryReference(
                id = row._id,
                mergeId = row.merge_id,
                entryId = row.entry_id,
                sourceId = row.source_id,
                entryUrl = row.entry_url,
                entryTitle = row.entry_title,
                priority = row.priority.toInt(),
                getUpdates = row.get_updates,
            )
        }
    }

    suspend fun insert(
        mergeId: Long,
        entryId: Long,
        sourceId: Long,
        entryUrl: String,
        entryTitle: String,
        priority: Int = 0,
        getUpdates: Boolean = true,
    ) {
        handler.await { db ->
            db.merged_novel_referencesQueries.insert(
                mergeId = mergeId,
                entryId = entryId,
                sourceId = sourceId,
                entryUrl = entryUrl,
                entryTitle = entryTitle,
                priority = priority.toLong(),
                getUpdates = getUpdates,
            )
        }
    }

    suspend fun deleteById(id: Long) {
        handler.await { db ->
            db.merged_novel_referencesQueries.deleteById(id)
        }
    }
}
