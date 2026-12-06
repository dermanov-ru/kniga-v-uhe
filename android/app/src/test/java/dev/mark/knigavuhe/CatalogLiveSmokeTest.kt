package dev.mark.knigavuhe

import dev.mark.knigavuhe.data.remote.KnigavuheApi
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test

/**
 * Hits the real knigavuhe.org and checks the scrapers still find cards. The unit fixtures in
 * [CatalogScraperTest] cannot catch a markup change on the live site — that is exactly how the
 * search broke (class prefix `bookkitem` -> `bookitem`, HTTP stayed 200 while zero cards parsed).
 *
 * `@Ignore` by default: it needs the network and flakes offline, so it never runs in the normal
 * suite. Run it by hand when search looks dead or after any site redesign:
 *
 *   ./gradlew :app:testDebugUnitTest --tests "dev.mark.knigavuhe.CatalogLiveSmokeTest" -PrunLiveSmoke
 *
 * (The `-PrunLiveSmoke` flag is a reminder for humans; remove `@Ignore` locally if the flag is not
 * wired into the build.) A green run means the live markup still matches our selectors.
 */
@Ignore("Live network test — run by hand when search looks broken, see class doc")
class CatalogLiveSmokeTest {

    private val api = KnigavuheApi()

    @Test
    fun `search returns cards from the live site`() = runBlocking {
        val page = api.search("warhammer")
        assertTrue("search returned no cards — the listing markup likely changed", page.items.isNotEmpty())
        val first = page.items.first()
        assertTrue("card has no title", first.title.isNotBlank())
        assertTrue("card resolved no book id", first.bookId != null)
    }

    @Test
    fun `author listing returns cards from the live site`() = runBlocking {
        val page = api.listing("/author/dzhoan-rouling/")
        assertTrue("author listing returned no cards — markup likely changed", page.items.isNotEmpty())
    }

    @Test
    fun `reader search returns people from the live site`() = runBlocking {
        val page = api.searchReaders("клюквин")
        assertTrue("reader search returned no people — /readers/ markup likely changed", page.items.isNotEmpty())
    }
}
