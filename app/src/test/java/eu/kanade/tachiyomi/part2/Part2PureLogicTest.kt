package eu.kanade.tachiyomi.part2

import eu.kanade.presentation.browse.resolveBrowseRangeAddition
import eu.kanade.presentation.theme.extractVibrantSeedArgb
import eu.kanade.tachiyomi.data.cast.buildSoapEnvelope
import eu.kanade.tachiyomi.data.cast.extractXmlTagValue
import eu.kanade.tachiyomi.data.cast.formatDlnaTime
import eu.kanade.tachiyomi.data.cast.parseSsdpResponseLocation
import eu.kanade.tachiyomi.data.cast.resolveUpnpControlUrl
import eu.kanade.tachiyomi.data.comments.CommentTextSegment
import eu.kanade.tachiyomi.data.comments.parseCommentSpoilerSegments
import eu.kanade.tachiyomi.ui.home.coalesceAfterFirst
import eu.kanade.tachiyomi.ui.library.buildDynamicCreatorCategories
import eu.kanade.tachiyomi.ui.library.buildDynamicProgressCategories
import eu.kanade.tachiyomi.ui.library.buildDynamicTagCategories
import eu.kanade.tachiyomi.ui.library.formatLibraryTrackerScore
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

class Part2PureLogicTest {

    @Test
    fun `extractVibrantSeedArgb selects dominant chromatic bucket and rejects gray`() {
        val grayPixels = IntArray(16) { 0xFF808080.toInt() }
        extractVibrantSeedArgb(grayPixels) shouldBe null

        val redHeavy = IntArray(20) { idx ->
            if (idx < 15) 0xFFE53935.toInt() else 0xFF1E88E5.toInt()
        }
        val seed = extractVibrantSeedArgb(redHeavy)
        seed shouldNotBe null
        val r = (seed!! ushr 16) and 0xFF
        val b = seed and 0xFF
        (r > b) shouldBe true
    }

    @Test
    fun `resolveBrowseRangeAddition selects forward and reverse spans`() {
        val visible = listOf("a", "b", "c", "d", "e")
        resolveBrowseRangeAddition(
            items = visible,
            selectedUrls = emptySet(),
            lastSelectedUrl = "b",
            targetItem = "d",
            urlOf = { it },
        ).shouldContainExactly("b", "c", "d")
        resolveBrowseRangeAddition(
            items = visible,
            selectedUrls = setOf("b", "c"),
            lastSelectedUrl = "d",
            targetItem = "a",
            urlOf = { it },
        ).shouldContainExactly("a", "d")
        resolveBrowseRangeAddition(
            items = visible,
            selectedUrls = emptySet(),
            lastSelectedUrl = null,
            targetItem = "c",
            urlOf = { it },
        ).shouldContainExactly("c")
    }

    @Test
    fun `dynamic grouping and tracker score format cleanly`() {
        formatLibraryTrackerScore(emptyList()) shouldBe null
        formatLibraryTrackerScore(listOf(0.0, 8.5, 9.5)) shouldBe "9.5"

        val items = listOf("One" to listOf("Action", "Drama"), "Two" to listOf("Comedy"))
        val byTag = buildDynamicTagCategories(items, sortFlags = 0L) { it.second }
        byTag.keys.map { it.name }.shouldContainExactly("Action", "Comedy", "Drama")

        val byCreator = buildDynamicCreatorCategories(
            items = listOf("A" to "Oda", "B" to null),
            sortFlags = 0L,
        ) { it.second }
        byCreator.keys.map { it.name }.shouldContainExactly("Oda", "Unknown")

        val byProgress = buildDynamicProgressCategories(
            items = listOf(
                Triple("Unread", false, 10L to 10L),
                Triple("Ongoing", true, 5L to 10L),
                Triple("Done", true, 0L to 10L),
            ),
            sortFlags = 0L,
            hasStartedOf = { it.second },
            remainingCountOf = { it.third.first },
            totalCountOf = { it.third.second },
        )
        byProgress.keys.map { it.name }.shouldContainExactly("In progress", "Unstarted", "Caught up")
    }

    @Test
    fun `parseCommentSpoilerSegments splits AniList spoiler blocks and unescapes entities`() {
        val raw = "Intro &amp; setup [spoiler]Secret twist[/spoiler] middle ~!Another spoiler!~ end"
        val segments = parseCommentSpoilerSegments(raw)
        segments shouldBe listOf(
            CommentTextSegment.Plain("Intro & setup"),
            CommentTextSegment.Spoiler("Secret twist"),
            CommentTextSegment.Plain("middle"),
            CommentTextSegment.Spoiler("Another spoiler"),
            CommentTextSegment.Plain("end"),
        )
    }

    @Test
    fun `DLNA SSDP parser, UPnP controlURL resolver, and SOAP builders parse cleanly`() {
        val packet = """
            HTTP/1.1 200 OK
            CACHE-CONTROL: max-age=1800
            LOCATION: http://192.168.1.50:8080/description.xml
            USN: uuid:1234::urn:schemas-upnp-org:device:MediaRenderer:1
        """.trimIndent()
        val parsed = parseSsdpResponseLocation(packet)
        parsed shouldBe ("http://192.168.1.50:8080/description.xml" to "uuid:1234::urn:schemas-upnp-org:device:MediaRenderer:1")

        val xml = """
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <device>
                <friendlyName>Living Room TV</friendlyName>
                <serviceList>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                    <controlURL>/upnp/control/AVTransport1</controlURL>
                  </service>
                </serviceList>
              </device>
            </root>
        """.trimIndent()
        extractXmlTagValue(xml, "friendlyName") shouldBe "Living Room TV"
        resolveUpnpControlUrl("http://192.168.1.50:8080/description.xml", xml) shouldBe
            "http://192.168.1.50:8080/upnp/control/AVTransport1"

        formatDlnaTime(3661) shouldBe "01:01:01"
        val soap = buildSoapEnvelope("Play", "<InstanceID>0</InstanceID>")
        soap shouldContain "<u:Play xmlns:u=\"urn:schemas-upnp-org:service:AVTransport:1\">"
    }

    @Test
    fun `coalesceAfterFirst emits first immediately and coalesces burst without Flow invariant violation`() =
        kotlinx.coroutines.test.runTest {
            val source = kotlinx.coroutines.flow.flow {
                emit(1)
                emit(2)
                emit(3)
                kotlinx.coroutines.delay(150L)
                emit(4)
            }
            val collected = source.coalesceAfterFirst(windowMillis = 50L)
            val items = mutableListOf<Int>()
            collected.collect { value -> items.add(value) }
            items.first() shouldBe 1
            items.last() shouldBe 4
        }
}
