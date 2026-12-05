package eu.kanade.tachiyomi.data.backup.restore.restorers

import eu.kanade.tachiyomi.data.backup.models.BackupReelsWatchHistory
import eu.kanade.tachiyomi.data.backup.models.toReelsWatchEntry
import tachiyomi.domain.reels.anime.repository.ReelsWatchRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class ReelsWatchHistoryRestorer(
    private val repository: ReelsWatchRepository = Injekt.get(),
) {
    /**
     * Merges backed-up Reels watch history per `(videoId, sourceId)`. Missing entries are inserted
     * unconditionally; existing rows are updated only when the backup's `watchedAt` is strictly newer.
     */
    suspend fun restoreReelsWatchHistory(backup: List<BackupReelsWatchHistory>) {
        if (backup.isEmpty()) return
        val existingByKey = repository.getAll().associateBy { it.videoId to it.sourceId }
        backup.forEach { item ->
            val restored = item.toReelsWatchEntry()
            val existing = existingByKey[restored.videoId to restored.sourceId]
            if (existing == null || restored.watchedAt.time > existing.watchedAt.time) {
                repository.upsert(restored)
            }
        }
    }
}
