package eu.kanade.tachiyomi.data.backup.create.creators

import eu.kanade.tachiyomi.data.backup.models.BackupReelsWatchHistory
import eu.kanade.tachiyomi.data.backup.models.toBackupReelsWatchHistory
import tachiyomi.domain.reels.anime.repository.ReelsWatchRepository
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class ReelsWatchHistoryBackupCreator(
    private val repository: ReelsWatchRepository = Injekt.get(),
) {
    suspend operator fun invoke(): List<BackupReelsWatchHistory> {
        return repository.getAll().map { it.toBackupReelsWatchHistory() }
    }
}
