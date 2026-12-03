package mihon.domain.extensionstore

import io.kotest.matchers.shouldBe
import mihon.domain.extensionstore.model.normalizeExtensionRepoInputUrl
import org.junit.jupiter.api.Test

class ExtensionRepoInputUrlTest {

    @Test
    fun `trims whitespace quotes and angle brackets around valid index url`() {
        "  <https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.min.json>\n "
            .normalizeExtensionRepoInputUrl() shouldBe
            "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.min.json"
    }

    @Test
    fun `rewrites github blob web url to raw url`() {
        "https://github.com/LNReader/lnreader-plugins/blob/plugins/v3.0.0/.dist/plugins.min.json"
            .normalizeExtensionRepoInputUrl() shouldBe
            "https://raw.githubusercontent.com/LNReader/lnreader-plugins/plugins/v3.0.0/.dist/plugins.min.json"
    }
}
