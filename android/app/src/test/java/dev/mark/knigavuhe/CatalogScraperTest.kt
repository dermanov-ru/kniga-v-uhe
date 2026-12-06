package dev.mark.knigavuhe

import dev.mark.knigavuhe.data.remote.CatalogScraper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CatalogScraperTest {

    /**
     * Mirrors the desktop listing markup (search, author, reader, genre pages).
     * Classes were renamed `bookkitem` -> `bookitem` in a late-2026 site redesign; these fixtures
     * track the current markup. The live smoke test ([CatalogLiveSmokeTest]) guards against the next
     * such rename, which a fixture by definition cannot.
     */
    private val listing = """
        <html><body>
        <div class="bookitem">
          <a class="bookitem_cover" href="/book/546-uznik/">
            <img class="bookitem_cover_img" src="https://s5.knigavuhe.org/1/covers/546/2-1.jpg" />
          </a>
          <div class="bookitem_right">
            <div class="bookitem_name">
              <a href="/book/546-uznik/" class="bookitem_name">Узник Азкабана</a>
            </div>
            <div class="bookitem_author">
              <span class="bookitem_author_label">автор</span>
              <a href="/author/dzhoan-rouling/">Дж. К. Роулинг</a>
            </div>
            <div class="bookitem_genre"><a href="/genre/fantastika/">Фантастика и фэнтези</a></div>
            <div class="bookitem_about">Третий год обучения.</div>
            <div class="bookitem_meta">
              <div class="bookitem_meta_block">
                <span class="bookitem_icon -reader"></span>
                <span class="bookitem_meta_label">Читает</span>
                <a href="/reader/kljukvin-aleksandr/">Александр Клюквин</a>
              </div>
              <div class="bookitem_meta_block">
                <span class="bookitem_icon -time"></span>
                <span class="bookitem_meta_time">11 часов 22 минуты</span>
              </div>
            </div>
          </div>
        </div>
        <div class="bookitem">
          <a class="bookitem_cover" href="/book/metody-racionalnogo-myshlenija/"></a>
          <div class="bookitem_name">
            <a href="/book/metody-racionalnogo-myshlenija/" class="bookitem_name">Методы рационального мышления</a>
          </div>
        </div>
        <div class="paginator"><a href="/search/?q=x&page=2">2</a></div>
        </body></html>
    """.trimIndent()

    @Test
    fun `reads every field of a result card`() {
        val page = CatalogScraper.parseListing(listing)
        assertEquals(2, page.items.size)

        val first = page.items.first()
        assertEquals(546, first.bookId)
        assertEquals("/book/546-uznik/", first.path)
        assertEquals("Узник Азкабана", first.title)
        assertEquals("Дж. К. Роулинг", first.authors)
        assertEquals("Александр Клюквин", first.readers)
        assertEquals("Фантастика и фэнтези", first.genre)
        assertEquals("Третий год обучения.", first.about)
        assertEquals("11 часов 22 минуты", first.durationText)
        assertEquals("https://s5.knigavuhe.org/1/covers/546/2-1.jpg", first.cover)
    }

    @Test
    fun `leaves the id empty when the url has no number`() {
        val page = CatalogScraper.parseListing(listing)
        assertNull(page.items[1].bookId)
        assertEquals("Методы рационального мышления", page.items[1].title)
    }


    /**
     * m.knigavuhe.org renders the same listing as `span.bookitem` with an icon-marked meta layout
     * and no description. The search page also wraps the matched term in `span.highlight_keyword`
     * inside the title link, so the fixture keeps it to prove the title is still read whole.
     */
    private val mobileListing = """
        <html><body><div class="books_list">
        <span class="bookitem" id="book1127">
          <a class="bookitem_cover" href="/book/warhammer-40000-kozyr/">
            <img class="bookitem_cover_img" src="https://p1.knigavuhe.org/5/1/covers/1127/2-1.jpg" alt="img" />
          </a>
          <span class="bookitem_right">
            <div class="bookitem_name -extend_padding">
              <a href="/book/warhammer-40000-kozyr/" class="bookitem_name"> <span class="highlight_keyword">Warhammer</span> 40000. Козырь</a>
            </div>
            <div class="bookitem_genre -extend_padding"><a href="/genre/fantastika/">Фантастика и фэнтези</a></div>
            <div class="bookitem_meta_block -extend_padding">
              <span class="bookitem_icon -author"></span>
              <a href="/author/imodium-general/">Имодиум Генерал</a>
            </div>
            <div class="bookitem_meta_block -extend_padding">
              <span class="bookitem_icon -reader"></span>
              <a href="/reader/ravenhan/">ravenhan</a>
            </div>
            <div class="bookitem_meta_block -extend_padding">
              <span class="bookitem_icon -time"></span>
              <span class="bookitem_meta_time">3 часа 19 минут</span>
            </div>
          </span>
        </span>
        </div>
        <a href="/search/?q=warhammer&page=2">2</a>
        </body></html>
    """.trimIndent()

    @Test
    fun `reads the mobile card markup too`() {
        val page = CatalogScraper.parseListing(mobileListing)
        assertEquals(1, page.items.size)

        val card = page.items.first()
        assertEquals("Warhammer 40000. Козырь", card.title)
        assertEquals("Имодиум Генерал", card.authors)
        assertEquals("ravenhan", card.readers)
        assertEquals("Фантастика и фэнтези", card.genre)
        assertEquals("3 часа 19 минут", card.durationText)
        // The URL has no number, but the element id does.
        assertEquals(1127, card.bookId)
    }

    @Test
    fun `flags cards that only lead to litres`() {
        val litresCard = """
            <html><body>
            <span class="bookitem" id="book16572">
              <div class="bookitem_name"><a href="/book/vojjna-i-mir-2/" class="bookitem_name">Война и мир</a></div>
              <div class="bookitem_meta_block">
                <span class="bookitem_icon -reader"></span><a href="/reader/kljukvin-aleksandr/">Александр Клюквин</a>
              </div>
              <div class="bookitem_meta_block -litres">
                <span class="bookitem_icon -litres"></span><span class="bookitem_litres_icon"></span>
              </div>
            </span>
            </body></html>
        """.trimIndent()

        val card = CatalogScraper.parseListing(litresCard).items.single()
        assertEquals(true, card.isLitres)
        assertEquals("", card.durationText)
        assertEquals(16572, card.bookId)
    }

    @Test
    fun `leaves ordinary cards unflagged`() {
        assertEquals(false, CatalogScraper.parseListing(listing).items.first().isLitres)
    }

    @Test
    fun `reports an empty page instead of pretending there is more`() {
        val page = CatalogScraper.parseListing("<html><body>ничего</body></html>")
        assertEquals(0, page.items.size)
        assertEquals(false, page.hasMore)
    }
}
