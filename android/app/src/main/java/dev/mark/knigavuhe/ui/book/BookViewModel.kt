package dev.mark.knigavuhe.ui.book

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.mark.knigavuhe.AppContainer
import dev.mark.knigavuhe.data.db.BookEntity
import dev.mark.knigavuhe.data.db.ChapterEntity
import dev.mark.knigavuhe.data.remote.OwnIds
import dev.mark.knigavuhe.data.repo.Storage
import dev.mark.knigavuhe.data.remote.ListenJournalEntry
import dev.mark.knigavuhe.data.remote.ListenWhere
import dev.mark.knigavuhe.download.DownloadWorker
import dev.mark.knigavuhe.playback.PlaybackUiState
import dev.mark.knigavuhe.sync.ListenRules
import dev.mark.knigavuhe.sync.ResumePoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class BookUiState(
    val book: BookEntity? = null,
    val chapters: List<ChapterEntity> = emptyList(),
    val downloadedCount: Int = 0,
    val downloadingCount: Int = 0,
    val sizeOnDisk: Long = 0,
    val loading: Boolean = true,
)

/** Главная кнопка своей книги: надпись и строка списка, к которой прокрутить. */
data class ContinueUi(val label: String, val chapterIndex: Int? = null)

sealed interface JournalUi {
    data object Loading : JournalUi
    data object Offline : JournalUi
    data class Rows(val rows: List<ListenJournalEntry>) : JournalUi
}

class BookViewModel(
    private val container: AppContainer,
    private val bookId: Int,
) : ViewModel() {

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    val state: StateFlow<BookUiState> = combine(
        container.bookRepository.observeBook(bookId),
        container.bookRepository.observeChapters(bookId),
    ) { book, chapters ->
        BookUiState(
            book = book,
            chapters = chapters,
            downloadedCount = chapters.count { it.state == ChapterEntity.STATE_DONE },
            downloadingCount = chapters.count { it.state == ChapterEntity.STATE_DOWNLOADING },
            sizeOnDisk = Storage.bookSizeBytes(container.appContext, bookId),
            loading = false,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BookUiState())

    /** Called when the screen is opened for a book that is not in the library yet. */
    fun ensureImported() {
        viewModelScope.launch {
            if (container.bookRepository.book(bookId) == null) {
                _busy.value = true
                runCatching { container.bookRepository.importById(bookId) }
                    .onFailure { _error.value = it.message ?: "Не удалось открыть книгу" }
                _busy.value = false
            } else {
                runCatching { container.bookRepository.ensureSeries(bookId) }
            }
        }
    }

    fun toggleFavorite() {
        viewModelScope.launch {
            val current = container.bookRepository.book(bookId)?.favorite ?: false
            container.bookRepository.setFavorite(bookId, !current)
        }
    }

    val isOwn: Boolean get() = OwnIds.isOwn(bookId)

    private val _lastListen = MutableStateFlow<String?>(null)
    /** «Последний раз: Huawei P30 · глава 5 «Название», 12:40 · сегодня 21:10» — только у своих книг. */
    val lastListen: StateFlow<String?> = _lastListen.asStateFlow()

    /** Ответ сервера о последнем месте; null — не спрашивали или нет сети. */
    private val where = MutableStateFlow<ListenWhere?>(null)

    /** Плеер: какая глава какой книги сейчас в нём, играет или на паузе. */
    val playback: StateFlow<PlaybackUiState> = container.playback.state

    fun loadLastListen() {
        if (!isOwn) return
        viewModelScope.launch {
            val book = container.bookRepository.book(bookId)?.path?.let(OwnIds::fromPath) ?: return@launch
            val got = container.listen.last(book) ?: return@launch
            where.value = got
            val chapters = container.bookRepository.chapters(bookId)
            _lastListen.value = got.state?.let { st ->
                ListenRules.lastLine(st, got.me, title = chapters.firstOrNull { it.position == st.n }?.title)
            }
        }
    }

    /**
     * Своя книга: «Продолжить · гл. 34, 12:05» — место, откуда продолжит кнопка (без отступа),
     * или «Слушать с начала». Книга играет здесь — место из плеера, иначе как на сайте.
     */
    val continueUi: StateFlow<ContinueUi> = combine(
        state,
        container.db.playback().observe(bookId),
        where,
        playback,
    ) { ui, saved, server, pb ->
        val loaded = pb.bookId == bookId && pb.chapterId != 0
        val localChapterId = if (loaded) pb.chapterId else saved?.chapterId
        val localPos = if (loaded) pb.positionMs else saved?.positionMs ?: 0L
        val local = ui.chapters.firstOrNull { it.id == localChapterId }?.let { ResumePoint(it.position, localPos) }
        // играет на этом устройстве — сервер о нём знает, но ответ мог устареть
        val point = if (loaded && pb.isPlaying) local else ListenRules.resumePoint(server, local)
        ContinueUi(
            label = ListenRules.continueLabel(point),
            chapterIndex = point?.let { p -> ui.chapters.indexOfFirst { it.position == p.n }.takeIf { it >= 0 } },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ContinueUi(ListenRules.continueLabel(null)))

    /** Кнопка «Продолжить»: своё место — на 10 с раньше, чужое — на минуту, играет на другом — вопрос. */
    fun playContinue() {
        viewModelScope.launch { container.playback.startPlay(bookId = bookId, stepBack = true) }
    }

    private val _journal = MutableStateFlow<JournalUi?>(null)
    /** Шторка журнала своей книги; null — закрыта. */
    val journal: StateFlow<JournalUi?> = _journal.asStateFlow()

    fun openJournal() {
        if (!isOwn) return
        _journal.value = JournalUi.Loading
        viewModelScope.launch {
            val book = container.bookRepository.book(bookId)?.path?.let(OwnIds::fromPath)
            val rows = book?.let { runCatching { container.listen.journal(it) }.getOrNull() }
            if (_journal.value != null) _journal.value = rows?.let { JournalUi.Rows(it) } ?: JournalUi.Offline
        }
    }

    fun closeJournal() {
        _journal.value = null
    }

    /** «Скачать»: у своей книги ещё и флаг — новые готовые главы догружаются при синке. */
    fun download() {
        viewModelScope.launch {
            container.bookRepository.setAutoDownload(bookId, true)
            DownloadWorker.enqueue(container.appContext, bookId)
        }
    }

    /** Пока экран открыт: синк своей книги, раз в 30 с, если она озвучивается. */
    suspend fun pollOwn() {
        if (isOwn) container.ownSync.pollWhileVoicing()
    }

    fun cancelDownload() {
        DownloadWorker.cancel(container.appContext, bookId)
        viewModelScope.launch {
            container.db.chapters().retagState(
                bookId, ChapterEntity.STATE_DOWNLOADING, ChapterEntity.STATE_PENDING,
            )
        }
    }

    fun deleteDownloads() {
        DownloadWorker.cancel(container.appContext, bookId)
        viewModelScope.launch { container.bookRepository.deleteDownloads(bookId) }
    }

    fun play(chapterIndex: Int? = null) {
        viewModelScope.launch {
            val chapter = chapterIndex?.let { state.value.chapters.getOrNull(it) }
            if (chapter != null && !chapter.isPlayable) return@launch
            val chapterId = chapter?.id
            container.playback.startPlay(
                bookId = bookId,
                chapterId = chapterId,
                positionMs = if (chapterIndex != null) 0L else null,
            )
        }
    }
}
