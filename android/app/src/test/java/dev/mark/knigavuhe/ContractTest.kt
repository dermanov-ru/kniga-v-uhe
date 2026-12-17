package dev.mark.knigavuhe

import dev.mark.knigavuhe.data.remote.ClaimReply
import dev.mark.knigavuhe.data.remote.ControlReply
import dev.mark.knigavuhe.data.remote.ListenApi
import dev.mark.knigavuhe.data.remote.OwnConnection
import dev.mark.knigavuhe.data.remote.OwnLibraryApi
import dev.mark.knigavuhe.data.remote.OwnMe
import kotlinx.serialization.json.Json
import dev.mark.knigavuhe.sync.ListenRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Контракт с API библиотеки: настоящие ответы сервера (образцы из его тестов, каталог contracts в репо озвучки,
 * сюда — scripts/sync-contracts.sh) разбираются нашими парсерами, и поля, от которых зависит приложение, на месте.
 * Сервер поменял форму ответа — его тест требует обновить образцы, а этот — показывает, что сломается здесь.
 */
class ContractTest {

    private val own = OwnLibraryApi(okhttp3.OkHttpClient())
    private val listen = ListenApi(okhttp3.OkHttpClient())
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    private fun sample(name: String): String =
        requireNotNull(javaClass.getResource("/contracts/$name.json")) { "нет образца $name — scripts/sync-contracts.sh" }.readText()

    @Test
    fun libraryTitle() {
        assertEquals("Озвучки Марка", json.decodeFromString<OwnMe>(sample("library_me")).title)
    }

    @Test
    fun bookList() {
        val book = own.parseBooks(sample("books")).single()
        assertEquals("aaaaaaaaaaaa", book.id)
        assertEquals("Собор", book.title)
        assertEquals(listOf("Мария Измайлова"), book.authors)
        assertEquals(2, book.chapters_done)
        assertEquals(4, book.chapters_total)
        assertTrue("озвучивается", book.isVoicing)
        val cover = OwnConnection("https://dermanov.ru", "k").absolute(book.cover!!)
        assertTrue(cover, cover.startsWith("https://dermanov.ru/v1/library/files/aaaaaaaaaaaa/cover.jpg?exp="))
    }

    @Test
    fun manifestWithStatuses() {
        val m = own.parseManifest(sample("manifest_all"))
        assertEquals(listOf(1, 2, 3, 4), m.chapters.map { it.n })
        assertEquals(listOf("done", "done", "running", "new"), m.chapters.map { it.state })
        assertNotNull(m.chapters[0].url)
        assertEquals(389.0, m.chapters[0].duration!!, 0.01)
        assertEquals(null, m.chapters[3].url)
        assertEquals(7, m.chapters[2].done)
        assertEquals(20, m.chapters[2].total)
        assertTrue(m.links_expire >= 0)
    }

    @Test
    fun manifestReadyOnly() {
        val m = own.parseManifest(sample("manifest_ready"))
        assertEquals(listOf(1, 2), m.chapters.map { it.n })
        assertTrue(m.chapters.all { it.url != null })
    }

    @Test
    fun listenWhere() {
        val empty = listen.parseWhere(sample("listen_where_empty"))
        assertEquals("local", empty.advice)
        assertEquals(null, empty.state)
        assertTrue(empty.me.startsWith("d:"))
        val ask = listen.parseWhere(sample("listen_where_ask"))
        assertEquals("ask", ask.advice)
        assertEquals("Телефон", ask.state!!.device_name)
        assertTrue(ask.state!!.active)
        assertEquals(1, ask.state!!.n)
    }

    @Test
    fun eventsReply() {
        val reply = listen.parseEventsReply(sample("listen_events_reply"))
        assertEquals(listOf(1L, 2L), reply.accepted)
        val state = reply.states.getValue("aaaaaaaaaaaa")!!
        assertEquals(15_000L, state.pos_ms)
        assertTrue(state.playing)
        assertTrue(reply.stop.isEmpty())
    }

    @Test
    fun claimAndStop() {
        val claim = json.decodeFromString<ClaimReply>(sample("listen_claim"))
        assertEquals(1, claim.n)
        assertEquals(15_000L, claim.pos_ms)
        val stop = json.decodeFromString<ControlReply>(sample("listen_control_stop"))
        assertTrue(stop.stop)
        assertEquals("aaaaaaaaaaaa", stop.book)
        assertFalse(stop.by.isBlank())
    }

    @Test
    fun journal() {
        val rows = listen.parseJournal(sample("listen_journal"))
        assertEquals(listOf("claim", "tick", "play"), rows.map { it.kind })
        assertEquals("Телефон", rows[1].device)
        assertEquals(1, rows[1].n)
        assertEquals(15_000L, rows[1].pos_ms)
        assertTrue(rows.all { it.applied })
        assertEquals("перехват · 1. Глава 1 · 00:15",
            "${ListenRules.journalKind(rows[0])} · ${ListenRules.chapterLabel(rows[0].n, "Глава 1")} · ${ListenRules.clock(rows[0].pos_ms)}")
    }
}
