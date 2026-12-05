package tachiyomi.data.metadata

import android.util.LruCache
import tachiyomi.data.anilist.AnilistMetadataCache
import tachiyomi.data.shikimori.ShikimoriMetadataCache
import tachiyomi.domain.anilist.model.AnilistMetadata
import tachiyomi.domain.metadata.cache.ExternalMetadataCache
import tachiyomi.domain.metadata.model.ExternalMetadata
import tachiyomi.domain.metadata.model.MetadataContentType
import tachiyomi.domain.metadata.model.MetadataSource
import tachiyomi.domain.shikimori.model.ShikimoriMetadata

private data class AnimeMetadataCacheKey(
    val mediaId: Long,
    val source: MetadataSource,
)

private class CachedAnimeMetadataEntry(
    val value: ExternalMetadata?,
)

class AnimeExternalMetadataCache(
    private val anilistCache: AnilistMetadataCache,
    private val shikimoriCache: ShikimoriMetadataCache,
) : ExternalMetadataCache {

    private val memoryCache = LruCache<AnimeMetadataCacheKey, CachedAnimeMetadataEntry>(256)

    override suspend fun get(
        contentType: MetadataContentType,
        mediaId: Long,
        source: MetadataSource,
    ): ExternalMetadata? {
        if (contentType != MetadataContentType.ANIME) return null
        if (source == MetadataSource.NONE) return null

        val key = AnimeMetadataCacheKey(mediaId, source)
        memoryCache.get(key)?.let { return it.value }

        val result = when (source) {
            MetadataSource.ANILIST -> anilistCache.get(mediaId)?.toExternalMetadata()
            MetadataSource.SHIKIMORI -> shikimoriCache.get(mediaId)?.toExternalMetadata()
            MetadataSource.NONE -> null
        }
        memoryCache.put(key, CachedAnimeMetadataEntry(result))
        return result
    }

    override suspend fun upsert(metadata: ExternalMetadata) {
        if (metadata.contentType != MetadataContentType.ANIME) return

        when (metadata.source) {
            MetadataSource.ANILIST -> anilistCache.upsert(metadata.toAnilistMetadata())
            MetadataSource.SHIKIMORI -> shikimoriCache.upsert(metadata.toShikimoriMetadata())
            MetadataSource.NONE -> Unit
        }
        if (metadata.source != MetadataSource.NONE) {
            memoryCache.put(
                AnimeMetadataCacheKey(metadata.mediaId, metadata.source),
                CachedAnimeMetadataEntry(metadata),
            )
        }
    }

    override suspend fun delete(
        contentType: MetadataContentType,
        mediaId: Long,
        source: MetadataSource,
    ) {
        if (contentType != MetadataContentType.ANIME) return
        if (source != MetadataSource.NONE) {
            memoryCache.remove(AnimeMetadataCacheKey(mediaId, source))
        }

        when (source) {
            MetadataSource.ANILIST -> anilistCache.delete(mediaId)
            MetadataSource.SHIKIMORI -> shikimoriCache.delete(mediaId)
            MetadataSource.NONE -> Unit
        }
    }

    override suspend fun clearAll() {
        memoryCache.evictAll()
        anilistCache.clearAll()
        shikimoriCache.clearAll()
    }

    override suspend fun deleteStaleEntries() {
        memoryCache.evictAll()
        anilistCache.deleteStaleEntries()
        shikimoriCache.deleteStaleEntries()
    }
}

private fun AnilistMetadata.toExternalMetadata(): ExternalMetadata {
    return ExternalMetadata(
        contentType = MetadataContentType.ANIME,
        source = MetadataSource.ANILIST,
        mediaId = animeId,
        remoteId = anilistId,
        score = score,
        format = format,
        status = status,
        coverUrl = coverUrl,
        coverUrlFallback = coverUrlFallback,
        searchQuery = searchQuery,
        updatedAt = updatedAt,
        isManualMatch = isManualMatch,
    )
}

private fun ShikimoriMetadata.toExternalMetadata(): ExternalMetadata {
    return ExternalMetadata(
        contentType = MetadataContentType.ANIME,
        source = MetadataSource.SHIKIMORI,
        mediaId = animeId,
        remoteId = shikimoriId,
        score = score,
        format = kind,
        status = status,
        coverUrl = coverUrl,
        coverUrlFallback = coverUrl,
        searchQuery = searchQuery,
        updatedAt = updatedAt,
        isManualMatch = isManualMatch,
    )
}

private fun ExternalMetadata.toAnilistMetadata(): AnilistMetadata {
    return AnilistMetadata(
        animeId = mediaId,
        anilistId = remoteId,
        score = score,
        format = format,
        status = status,
        coverUrl = coverUrl,
        coverUrlFallback = coverUrlFallback,
        searchQuery = searchQuery,
        updatedAt = updatedAt,
        isManualMatch = isManualMatch,
    )
}

private fun ExternalMetadata.toShikimoriMetadata(): ShikimoriMetadata {
    return ShikimoriMetadata(
        animeId = mediaId,
        shikimoriId = remoteId,
        score = score,
        kind = format,
        status = status,
        coverUrl = coverUrl,
        searchQuery = searchQuery,
        updatedAt = updatedAt,
        isManualMatch = isManualMatch,
    )
}
