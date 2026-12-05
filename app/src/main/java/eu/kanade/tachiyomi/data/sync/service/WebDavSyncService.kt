package eu.kanade.tachiyomi.data.sync.service

import android.content.Context
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.sync.SyncData
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Sync service backed by any WebDAV / Nextcloud / OwnCloud server.
 * Uses the same gzipped Backup protobuf payload as [GoogleDriveSyncService] plus
 * a small `.meta.json` descriptor with ETag optimistic concurrency control.
 */
class WebDavSyncService(context: Context) : SyncService(
    context,
    Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    },
    Injekt.get<SyncPreferences>(),
) {
    @Serializable
    private data class RemoteMeta(
        val deviceId: String = "",
        val syncTimestamp: Long = 0L,
        val contentHash: String = "",
    )

    private data class RemoteSyncData(
        val syncData: SyncData,
        val payloadEtag: String?,
        val metaEtag: String?,
    )

    enum class DeleteStatus {
        NOT_CONFIGURED,
        NO_FILES,
        SUCCESS,
        ERROR,
    }

    private val networkHelper: NetworkHelper = Injekt.get()
    private val protoBuf: ProtoBuf = Injekt.get()

    private val payloadFileName = "${context.packageName}_sync.proto.gz"
    private val metaFileName = "${context.packageName}_sync.meta.json"

    private fun buildClient(): WebDavClient {
        val url = syncPreferences.webDavServerUrl().get().trim()
        require(url.isNotBlank()) { "WebDAV server URL is not configured" }
        return WebDavClient(
            client = networkHelper.client,
            rawServerUrl = url,
            rawRemotePath = syncPreferences.webDavRemotePath().get(),
            username = syncPreferences.webDavUsername().get(),
            password = syncPreferences.webDavPassword().get(),
        )
    }

    suspend fun testConnection(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            buildClient().testConnection()
        }
    }

    override suspend fun doSync(syncData: SyncData): Backup? = withContext(Dispatchers.IO) {
        val client = buildClient()
        client.ensureFolderExists()
        val localDeviceId = syncPreferences.uniqueDeviceID()
        var lastError: Exception? = null

        repeat(MAX_SYNC_RETRIES) { attempt ->
            try {
                val remote = pullRemoteSyncData(client)
                val dataToPush = if (remote != null) {
                    val lastDeviceId = remote.syncData.deviceId
                    if (lastDeviceId == localDeviceId) {
                        syncData
                    } else {
                        mergeSyncData(syncData, remote.syncData)
                    }
                } else {
                    syncData
                }

                pushRemoteSyncData(client, dataToPush, remote)
                return@withContext dataToPush.backup
            } catch (e: WebDavClient.PreconditionFailedException) {
                lastError = e
                logcat(LogPriority.WARN) { "WebDAV remote changed concurrently; retrying (${attempt + 1}/$MAX_SYNC_RETRIES)" }
            }
        }

        throw lastError ?: IllegalStateException("WebDAV sync failed after $MAX_SYNC_RETRIES attempts")
    }

    private fun pullRemoteSyncData(client: WebDavClient): RemoteSyncData? {
        val payloadObj = client.getFileOrNull(payloadFileName) ?: return null
        val backup = GZIPInputStream(payloadObj.bytes.inputStream()).use { gzip ->
            protoBuf.decodeFromByteArray(Backup.serializer(), gzip.readBytes())
        }
        val metaObj = client.getFileOrNull(metaFileName)
        val meta = metaObj?.let {
            runCatching {
                json.decodeFromString(RemoteMeta.serializer(), it.bytes.decodeToString())
            }.getOrNull()
        } ?: RemoteMeta()

        return RemoteSyncData(
            syncData = SyncData(deviceId = meta.deviceId, backup = backup),
            payloadEtag = payloadObj.eTag,
            metaEtag = metaObj?.eTag,
        )
    }

    private fun pushRemoteSyncData(
        client: WebDavClient,
        syncData: SyncData,
        expectedRemote: RemoteSyncData?,
    ) {
        val backup = syncData.backup ?: return
        val backupBytes = protoBuf.encodeToByteArray(Backup.serializer(), backup)
        if (backupBytes.isEmpty()) throw IllegalStateException("Empty backup data")

        val gzipped = gzip(backupBytes)
        val metaJson = json.encodeToString(
            RemoteMeta.serializer(),
            RemoteMeta(
                deviceId = syncData.deviceId,
                syncTimestamp = System.currentTimeMillis(),
                contentHash = sha256(backupBytes),
            ),
        ).encodeToByteArray()

        client.putFile(
            fileName = payloadFileName,
            bytes = gzipped,
            contentType = "application/x-gzip",
            expectedEtag = expectedRemote?.payloadEtag,
            requireAbsent = expectedRemote == null,
        )
        client.putFile(
            fileName = metaFileName,
            bytes = metaJson,
            contentType = "application/json; charset=utf-8",
            expectedEtag = expectedRemote?.metaEtag,
            requireAbsent = false,
        )
    }

    suspend fun deleteRemoteSyncData(): DeleteStatus = withContext(Dispatchers.IO) {
        if (!syncPreferences.isWebDavConfigured()) return@withContext DeleteStatus.NOT_CONFIGURED
        try {
            val client = buildClient()
            val deletedPayload = client.deleteFileIfExists(payloadFileName)
            val deletedMeta = client.deleteFileIfExists(metaFileName)
            if (deletedPayload || deletedMeta) DeleteStatus.SUCCESS else DeleteStatus.NO_FILES
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to delete WebDAV sync data" }
            DeleteStatus.ERROR
        }
    }

    private fun gzip(data: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(data) }
        return bos.toByteArray()
    }

    private fun sha256(data: ByteArray): String {
        return MessageDigest.getInstance("SHA-256")
            .digest(data)
            .joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val MAX_SYNC_RETRIES = 3
    }
}
