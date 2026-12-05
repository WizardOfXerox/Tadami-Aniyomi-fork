package eu.kanade.tachiyomi.data.sync.service

import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.ByteString.Companion.toByteString

/**
 * Lightweight OkHttp-based WebDAV client compatible with Nextcloud, OwnCloud, Synology NAS,
 * and standard RFC 4918 WebDAV endpoints without adding external dependencies.
 */
internal class WebDavClient(
    private val client: OkHttpClient,
    rawServerUrl: String,
    rawRemotePath: String,
    private val username: String,
    private val password: String,
) {
    data class RemoteObject(
        val bytes: ByteArray,
        val eTag: String?,
    )

    class PreconditionFailedException(message: String) : Exception(message)
    class NotFoundException(message: String) : Exception(message)

    private val baseUrl: HttpUrl
    private val folderSegments: List<String>

    init {
        val parsed = rawServerUrl.trim().trimEnd('/').toHttpUrlOrNull()
            ?: throw IllegalArgumentException("Invalid WebDAV server URL")
        require(parsed.scheme == "http" || parsed.scheme == "https") {
            "WebDAV URL must start with http:// or https://"
        }
        baseUrl = parsed
        folderSegments = rawRemotePath
            .trim()
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
    }

    fun folderUrl(): HttpUrl {
        val builder = baseUrl.newBuilder()
        folderSegments.forEach { builder.addPathSegment(it) }
        return builder.build()
    }

    fun fileUrl(fileName: String): HttpUrl {
        return folderUrl().newBuilder().addPathSegment(fileName).build()
    }

    fun testConnection() {
        val target = folderUrl()
        val propfindRequest = newRequestBuilder(target)
            .method("PROPFIND", PROPFIND_BODY.toRequestBody("application/xml; charset=utf-8".toMediaType()))
            .header("Depth", "0")
            .build()
        client.newCall(propfindRequest).execute().use { response ->
            if (response.code == 404) {
                ensureFolderExists()
                return
            }
            if (response.code == 405 || response.code == 501) {
                val headReq = newRequestBuilder(target).head().build()
                client.newCall(headReq).execute().use { headResp ->
                    if (!headResp.isSuccessful && headResp.code != 404) {
                        throw IllegalStateException("WebDAV test failed: HTTP ${headResp.code}")
                    }
                }
                return
            }
            if (!response.isSuccessful && response.code != 207) {
                throw IllegalStateException("WebDAV test failed: HTTP ${response.code} ${response.message}")
            }
        }
    }

    fun ensureFolderExists() {
        var currentBuilder = baseUrl.newBuilder()
        folderSegments.forEach { segment ->
            currentBuilder = currentBuilder.addPathSegment(segment)
            val currentUrl = currentBuilder.build()
            val checkRequest = newRequestBuilder(currentUrl)
                .method("PROPFIND", PROPFIND_BODY.toRequestBody("application/xml; charset=utf-8".toMediaType()))
                .header("Depth", "0")
                .build()
            val exists = client.newCall(checkRequest).execute().use { response ->
                response.isSuccessful || response.code == 207
            }
            if (!exists) {
                val mkcolRequest = newRequestBuilder(currentUrl)
                    .method("MKCOL", EMPTY_BODY)
                    .build()
                client.newCall(mkcolRequest).execute().use { response ->
                    // 201 Created, 200 OK, or 405 Already Exists (race/root parent) are non-fatal
                    if (!response.isSuccessful && response.code != 405) {
                        throw IllegalStateException(
                            "Failed creating WebDAV folder '$currentUrl': HTTP ${response.code} ${response.message}",
                        )
                    }
                }
            }
        }
    }

    fun getFileOrNull(fileName: String): RemoteObject? {
        val request = newRequestBuilder(fileUrl(fileName)).get().build()
        client.newCall(request).execute().use { response ->
            if (response.code == 404) return null
            if (!response.isSuccessful) {
                throw IllegalStateException("WebDAV GET '$fileName' failed: HTTP ${response.code} ${response.message}")
            }
            val bytes = response.body.bytes()
            val etag = response.header("ETag")
            return RemoteObject(bytes = bytes, eTag = etag)
        }
    }

    fun putFile(
        fileName: String,
        bytes: ByteArray,
        contentType: String,
        expectedEtag: String? = null,
        requireAbsent: Boolean = false,
    ): String? {
        val url = fileUrl(fileName)
        val builder = newRequestBuilder(url)
            .put(bytes.toByteString().toRequestBody(contentType.toMediaType()))
        if (!expectedEtag.isNullOrBlank()) {
            builder.header("If-Match", expectedEtag)
        } else if (requireAbsent) {
            builder.header("If-None-Match", "*")
        }

        client.newCall(builder.build()).execute().use { response ->
            if (response.code == 412) {
                throw PreconditionFailedException("Remote WebDAV file '$fileName' changed concurrently")
            }
            if (!response.isSuccessful) {
                throw IllegalStateException("WebDAV PUT '$fileName' failed: HTTP ${response.code} ${response.message}")
            }
            return response.header("ETag")
        }
    }

    fun deleteFileIfExists(fileName: String): Boolean {
        val request = newRequestBuilder(fileUrl(fileName)).delete().build()
        client.newCall(request).execute().use { response ->
            if (response.code == 404) return false
            if (!response.isSuccessful && response.code != 204) {
                throw IllegalStateException(
                    "WebDAV DELETE '$fileName' failed: HTTP ${response.code} ${response.message}",
                )
            }
            return true
        }
    }

    private fun newRequestBuilder(url: HttpUrl): Request.Builder {
        val builder = Request.Builder().url(url)
        if (username.isNotEmpty() || password.isNotEmpty()) {
            builder.header("Authorization", Credentials.basic(username, password))
        }
        return builder
    }

    companion object {
        private val EMPTY_BODY: RequestBody = ByteArray(0).toRequestBody(null)
        private const val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8" ?>
<D:propfind xmlns:D="DAV:"><D:prop><D:getetag/></D:prop></D:propfind>"""
    }
}
