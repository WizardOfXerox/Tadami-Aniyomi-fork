package eu.kanade.tachiyomi.ui.reader.translation

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import eu.kanade.tachiyomi.data.translation.profile.TranslationProfileServices
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.network.await
import eu.kanade.tachiyomi.network.jsonMime
import eu.kanade.tachiyomi.ui.reader.novel.setting.NovelReaderPreferences
import eu.kanade.tachiyomi.ui.reader.novel.setting.NovelTranslationProvider
import eu.kanade.tachiyomi.ui.reader.novel.translation.asArrayOrNull
import eu.kanade.tachiyomi.ui.reader.novel.translation.asObjectOrNull
import eu.kanade.tachiyomi.ui.reader.novel.translation.asStringOrNull
import eu.kanade.tachiyomi.ui.reader.novel.translation.extractOpenAiStyleChoiceContent
import eu.kanade.tachiyomi.ui.reader.novel.translation.normalizeGeminiBaseUrl
import eu.kanade.tachiyomi.ui.reader.novel.translation.normalizeOpenAiBaseUrlRoot
import eu.kanade.tachiyomi.ui.reader.novel.translation.normalizeOpenRouterBaseUrl
import eu.kanade.tachiyomi.ui.reader.novel.translation.validatedTranslationUrl
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

sealed interface MangaPageTranslationResult {
    data class Success(val regions: List<MangaTranslatedRegion>) : MangaPageTranslationResult
    data object MissingConfiguration : MangaPageTranslationResult
    data class Failure(val message: String) : MangaPageTranslationResult
}

private data class ResolvedVisionEndpoint(
    val provider: NovelTranslationProvider,
    val apiKey: String,
    val model: String,
    val baseUrl: String,
)

class MangaPageTranslationService(
    private val client: OkHttpClient,
    private val json: Json,
    private val novelReaderPreferences: NovelReaderPreferences,
) {
    suspend fun translatePageImage(
        imageBytes: ByteArray,
        targetLanguage: String,
    ): MangaPageTranslationResult {
        if (imageBytes.isEmpty()) {
            return MangaPageTranslationResult.Failure("Page image data is empty")
        }
        val endpoint = resolveVisionEndpoint() ?: return MangaPageTranslationResult.MissingConfiguration
        val encodedJpeg = encodeBitmapAsJpegBase64(imageBytes)
            ?: return MangaPageTranslationResult.Failure("Failed to decode manga page image")

        val prompt = buildVisionPrompt(targetLanguage)
        val rawResponse = when (endpoint.provider) {
            NovelTranslationProvider.GEMINI, NovelTranslationProvider.GEMINI_PRIVATE -> {
                requestGeminiVision(endpoint, encodedJpeg, prompt)
            }
            NovelTranslationProvider.OPENROUTER,
            NovelTranslationProvider.MISTRAL,
            NovelTranslationProvider.NVIDIA,
            NovelTranslationProvider.OLLAMA_CLOUD -> {
                requestOpenAiVision(endpoint, encodedJpeg, prompt)
            }
            else -> return MangaPageTranslationResult.MissingConfiguration
        }.getOrElse { error ->
            return MangaPageTranslationResult.Failure(
                error.message?.takeIf { it.isNotBlank() } ?: "Vision translation request failed",
            )
        }

        val regions = parseTranslatedPageRegions(rawResponse, json)
        return MangaPageTranslationResult.Success(regions)
    }

    private suspend fun resolveVisionEndpoint(): ResolvedVisionEndpoint? {
        val preferred = novelReaderPreferences.translationProvider().get()
        val candidateOrder = listOf(
            preferred,
            NovelTranslationProvider.GEMINI,
            NovelTranslationProvider.OPENROUTER,
            NovelTranslationProvider.NVIDIA,
            NovelTranslationProvider.MISTRAL,
            NovelTranslationProvider.OLLAMA_CLOUD,
        ).distinct()

        for (provider in candidateOrder) {
            if (provider == NovelTranslationProvider.GOOGLE || provider == NovelTranslationProvider.DEEPSEEK) {
                continue
            }
            val apiKey = TranslationProfileServices.legacyCredentials.resolveLegacy(provider, null).use { carrier ->
                carrier.reveal().trim()
            }
            if (apiKey.isBlank()) continue

            when (provider) {
                NovelTranslationProvider.GEMINI, NovelTranslationProvider.GEMINI_PRIVATE -> {
                    val model = novelReaderPreferences.geminiModel().get().trim()
                        .ifBlank { "gemini-2.5-flash" }
                    return ResolvedVisionEndpoint(
                        provider = provider,
                        apiKey = apiKey,
                        model = model,
                        baseUrl = "https://generativelanguage.googleapis.com",
                    )
                }
                NovelTranslationProvider.OPENROUTER -> {
                    val model = novelReaderPreferences.openRouterModel().get().trim()
                        .ifBlank { "google/gemini-2.0-flash-001" }
                    return ResolvedVisionEndpoint(
                        provider = provider,
                        apiKey = apiKey,
                        model = model,
                        baseUrl = normalizeOpenRouterBaseUrl(novelReaderPreferences.openRouterBaseUrl().get()),
                    )
                }
                NovelTranslationProvider.MISTRAL -> {
                    val model = novelReaderPreferences.mistralModel().get().trim()
                        .ifBlank { "pixtral-large-latest" }
                    return ResolvedVisionEndpoint(
                        provider = provider,
                        apiKey = apiKey,
                        model = model,
                        baseUrl = normalizeOpenAiBaseUrlRoot(novelReaderPreferences.mistralBaseUrl().get(), "/v1"),
                    )
                }
                NovelTranslationProvider.NVIDIA -> {
                    val model = novelReaderPreferences.nvidiaModel().get().trim()
                    if (model.isBlank()) continue
                    return ResolvedVisionEndpoint(
                        provider = provider,
                        apiKey = apiKey,
                        model = model,
                        baseUrl = normalizeOpenAiBaseUrlRoot(novelReaderPreferences.nvidiaBaseUrl().get(), "/v1"),
                    )
                }
                NovelTranslationProvider.OLLAMA_CLOUD -> {
                    val model = novelReaderPreferences.ollamaCloudModel().get().trim()
                    if (model.isBlank()) continue
                    val rawBase = novelReaderPreferences.ollamaCloudBaseUrl().get().trim()
                    val openAiBase = if (rawBase.lowercase().endsWith("/api")) {
                        rawBase.dropLast(4) + "/v1"
                    } else {
                        normalizeOpenAiBaseUrlRoot(rawBase, "/v1")
                    }
                    return ResolvedVisionEndpoint(
                        provider = provider,
                        apiKey = apiKey,
                        model = model,
                        baseUrl = openAiBase,
                    )
                }
                else -> Unit
            }
        }
        return null
    }

    private suspend fun requestGeminiVision(
        endpoint: ResolvedVisionEndpoint,
        base64Jpeg: String,
        prompt: String,
    ): Result<String> = runCatching {
        val modelId = endpoint.model.trim().removePrefix("models/").ifBlank { "gemini-2.5-flash" }
        val normalizedBase = normalizeGeminiBaseUrl(endpoint.baseUrl)
        val requestBody = buildJsonObject {
            put(
                "contents",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put(
                                "parts",
                                buildJsonArray {
                                    add(buildJsonObject { put("text", prompt) })
                                    add(
                                        buildJsonObject {
                                            put(
                                                "inlineData",
                                                buildJsonObject {
                                                    put("mimeType", "image/jpeg")
                                                    put("data", base64Jpeg)
                                                },
                                            )
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
            put(
                "generationConfig",
                buildJsonObject {
                    put("temperature", 0.2)
                    put("maxOutputTokens", 4096)
                },
            )
        }
        val request = POST(
            url = validatedTranslationUrl("$normalizedBase/models/$modelId:generateContent"),
            headers = headersOf(
                "Content-Type",
                "application/json",
                "x-goog-api-key",
                endpoint.apiKey,
            ),
            body = requestBody.toString().toRequestBody(jsonMime),
        )
        val response = client.newCall(request).await()
        val raw = response.use { res ->
            val bodyText = res.body.string()
            if (!res.isSuccessful) {
                error("HTTP ${res.code}: ${bodyText.take(240)}")
            }
            bodyText
        }
        val payload = json.parseToJsonElement(raw).asObjectOrNull() ?: error("Empty JSON response")
        val candidate = payload["candidates"].asArrayOrNull()?.firstOrNull().asObjectOrNull()
            ?: error("Gemini returned no candidates")
        val parts = candidate["content"].asObjectOrNull()?.get("parts").asArrayOrNull().orEmpty()
        parts.mapNotNull { it.asObjectOrNull()?.get("text").asStringOrNull() }.joinToString("").trim()
    }

    private suspend fun requestOpenAiVision(
        endpoint: ResolvedVisionEndpoint,
        base64Jpeg: String,
        prompt: String,
    ): Result<String> = runCatching {
        val dataUrl = "data:image/jpeg;base64,$base64Jpeg"
        val requestBody = buildJsonObject {
            put("model", endpoint.model)
            put(
                "messages",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("role", "user")
                            put(
                                "content",
                                buildJsonArray {
                                    add(
                                        buildJsonObject {
                                            put("type", "text")
                                            put("text", prompt)
                                        },
                                    )
                                    add(
                                        buildJsonObject {
                                            put("type", "image_url")
                                            put(
                                                "image_url",
                                                buildJsonObject {
                                                    put("url", dataUrl)
                                                },
                                            )
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
            put("temperature", 0.2)
            put("max_tokens", 4096)
            put("stream", false)
        }
        val headerList = buildList {
            add("Content-Type")
            add("application/json")
            add("Authorization")
            add("Bearer ${endpoint.apiKey}")
            if (endpoint.provider == NovelTranslationProvider.OPENROUTER) {
                add("HTTP-Referer")
                add("https://aniyomi.org")
                add("X-Title")
                add("Tadami Manga Reader")
            }
        }
        val request = POST(
            url = validatedTranslationUrl("${endpoint.baseUrl}/chat/completions"),
            headers = headersOf(*headerList.toTypedArray()),
            body = requestBody.toString().toRequestBody(jsonMime),
        )
        val response = client.newCall(request).await()
        val raw = response.use { res ->
            val bodyText = res.body.string()
            if (!res.isSuccessful) {
                error("HTTP ${res.code}: ${bodyText.take(240)}")
            }
            bodyText
        }
        val payload = json.parseToJsonElement(raw).asObjectOrNull() ?: error("Empty JSON response")
        payload["choices"]
            .asArrayOrNull()
            ?.firstOrNull()
            .asObjectOrNull()
            ?.extractOpenAiStyleChoiceContent()
            .orEmpty()
    }

    private fun buildVisionPrompt(targetLanguage: String): String {
        val lang = targetLanguage.ifBlank { "English" }
        return """
            You are an expert manga/manhwa/manhua translator.
            Detect every speech bubble, caption box, and important SFX containing readable dialogue or narration in this page image, and translate each one naturally into $lang.
            Return ONLY a valid JSON array with no markdown or commentary. Each element must use normalized coordinates from 0 to 1000:
            [{"ymin":0,"xmin":0,"ymax":100,"xmax":100,"text":"Translated text"}]
            If there is no readable text on the page, return [].
        """.trimIndent()
    }

    private fun encodeBitmapAsJpegBase64(imageBytes: ByteArray): String? {
        val decoded = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size) ?: return null
        val maxSide = 1600
        val longest = max(decoded.width, decoded.height)
        val targetBitmap = if (longest > maxSide && longest > 0) {
            val scale = maxSide.toFloat() / longest.toFloat()
            val newW = (decoded.width * scale).roundToInt().coerceAtLeast(1)
            val newH = (decoded.height * scale).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(decoded, newW, newH, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }
        val out = ByteArrayOutputStream()
        targetBitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
        targetBitmap.recycle()
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
}
