package eu.kanade.tachiyomi.data.download.anime

import com.hippo.unifile.UniFile
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class AnimeDownloaderExternalTest {

    @TempDir
    lateinit var tempDir: File

    @Test
    fun `external download succeeds with 0 byte temp stub or empty dir`() {
        val stubFile = requireNotNull(UniFile.fromFile(File(tempDir, "Show - Ep 1_tmp.mkv").apply { createNewFile() }))

        AnimeDownloader.evaluateAnimeDownloadSuccess(
            files = listOf(stubFile),
            isExternal = true,
        ) shouldBe true

        AnimeDownloader.evaluateAnimeDownloadSuccess(
            files = emptyList(),
            isExternal = true,
        ) shouldBe true
    }

    @Test
    fun `internal download still rejects 0 byte file and leftover tmp files`() {
        val emptyMkv = requireNotNull(UniFile.fromFile(File(tempDir, "Ep 1.mkv").apply { createNewFile() }))
        val tmpOnly = requireNotNull(
            UniFile.fromFile(File(tempDir, "Ep 1.tmp").apply { writeBytes(byteArrayOf(1, 2, 3)) }),
        )
        val validMkv = requireNotNull(
            UniFile.fromFile(File(tempDir, "Ep 2.mkv").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }),
        )

        AnimeDownloader.evaluateAnimeDownloadSuccess(
            files = listOf(emptyMkv),
            isExternal = false,
        ) shouldBe false

        AnimeDownloader.evaluateAnimeDownloadSuccess(
            files = listOf(tmpOnly),
            isExternal = false,
        ) shouldBe false

        AnimeDownloader.evaluateAnimeDownloadSuccess(
            files = listOf(validMkv),
            isExternal = false,
        ) shouldBe true
    }
}
