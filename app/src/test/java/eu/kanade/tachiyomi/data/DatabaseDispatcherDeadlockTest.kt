package eu.kanade.tachiyomi.data

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import datanovel.Novel_chapters
import datanovel.Novel_history
import datanovel.Novels
import eu.kanade.tachiyomi.source.model.UpdateStrategy
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import tachiyomi.data.DateColumnAdapter
import tachiyomi.data.MangaUpdateStrategyColumnAdapter
import tachiyomi.data.MemoColumnAdapter
import tachiyomi.data.StringListColumnAdapter
import tachiyomi.data.handlers.novel.AndroidNovelDatabaseHandler
import tachiyomi.novel.data.NovelDatabase
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.seconds

class DatabaseDispatcherDeadlockTest {

    private fun createInMemoryDatabase(): Pair<JdbcSqliteDriver, NovelDatabase> {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        NovelDatabase.Schema.create(driver)
        val database = NovelDatabase(
            driver = driver,
            novel_historyAdapter = Novel_history.Adapter(
                last_readAdapter = DateColumnAdapter,
            ),
            novel_chaptersAdapter = Novel_chapters.Adapter(memoAdapter = MemoColumnAdapter),
            novelsAdapter = Novels.Adapter(
                memoAdapter = MemoColumnAdapter,
                genreAdapter = StringListColumnAdapter,
                update_strategyAdapter = MangaUpdateStrategyColumnAdapter,
                custom_genreAdapter = StringListColumnAdapter,
            ),
        )
        return driver to database
    }

    @Test
    fun `saturated query dispatcher does not deadlock transaction execution`(): Unit = runBlocking(Dispatchers.Default) {
        val (driver, database) = createInMemoryDatabase()
        val txExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "test-db-tx").apply { isDaemon = true }
        }
        try {
            val queryDispatcher = Dispatchers.IO.limitedParallelism(8)
            val handler = AndroidNovelDatabaseHandler(
                db = database,
                driver = driver,
                queryDispatcher = queryDispatcher,
                transactionDispatcher = txExecutor.asCoroutineDispatcher(),
            )

            withTimeout(5.seconds) {
                val activeWorkers = AtomicInteger(0)
                val allWorkersOccupied = CompletableDeferred<Unit>()
                val releaseGate = CompletableDeferred<Unit>()

                val saturatedReads = (0 until 8).map { index ->
                    async {
                        handler.await(inTransaction = false) { db ->
                            if (activeWorkers.incrementAndGet() == 8) {
                                allWorkersOccupied.complete(Unit)
                            }
                            releaseGate.await()
                            db.novelsQueries.selectLastInsertedRowId().executeAsOne() + index
                        }
                    }
                }

                allWorkersOccupied.await()

                // Queue additional reads behind the saturated 8-worker query pool.
                val queuedReads = (0 until 92).map {
                    async {
                        handler.await(inTransaction = false) { db ->
                            db.novelsQueries.selectLastInsertedRowId().executeAsOne()
                        }
                    }
                }

                // Transaction runs on the isolated single-thread transactionDispatcher and unblocks queries.
                val insertedId = handler.await(inTransaction = true) { db ->
                    db.novelsQueries.insert(
                        source = 1L,
                        url = "/deadlock-check",
                        author = "Author",
                        description = "Desc",
                        notes = "",
                        genre = listOf("Action"),
                        title = "Novel",
                        status = 1L,
                        thumbnailUrl = null,
                        favorite = true,
                        lastUpdate = 0,
                        nextUpdate = 0,
                        initialized = false,
                        viewerFlags = 0,
                        chapterFlags = 0,
                        coverLastModified = 0,
                        dateAdded = 0,
                        updateStrategy = UpdateStrategy.ALWAYS_UPDATE,
                        calculateInterval = 0,
                        pinned = false,
                        version = 0,
                        completedAt = null,
                    )
                    releaseGate.complete(Unit)
                    db.novelsQueries.selectLastInsertedRowId().executeAsOne()
                }

                insertedId shouldBe 1L
                saturatedReads.awaitAll() shouldHaveSize 8
                queuedReads.awaitAll() shouldHaveSize 92
                Unit
            }
        } finally {
            txExecutor.shutdownNow()
            driver.close()
        }
    }

    @Test
    fun `100 concurrent reads and overlapping writes complete within timeout`(): Unit = runBlocking(Dispatchers.Default) {
        val (driver, database) = createInMemoryDatabase()
        val txExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "test-db-tx-concurrent").apply { isDaemon = true }
        }
        try {
            val handler = AndroidNovelDatabaseHandler(
                db = database,
                driver = driver,
                queryDispatcher = Dispatchers.IO.limitedParallelism(8),
                transactionDispatcher = txExecutor.asCoroutineDispatcher(),
            )

            withTimeout(5.seconds) {
                val reads = (0 until 100).map {
                    async {
                        handler.await(inTransaction = false) { db ->
                            db.novelsQueries.selectLastInsertedRowId().executeAsOne()
                        }
                    }
                }
                val writes = (0 until 20).map { index ->
                    async {
                        handler.await(inTransaction = true) { db ->
                            db.novelsQueries.insert(
                                source = 1L,
                                url = "/novel-$index",
                                author = "Author",
                                description = "Desc",
                                notes = "",
                                genre = listOf("Action"),
                                title = "Novel $index",
                                status = 1L,
                                thumbnailUrl = null,
                                favorite = true,
                                lastUpdate = 0,
                                nextUpdate = 0,
                                initialized = false,
                                viewerFlags = 0,
                                chapterFlags = 0,
                                coverLastModified = 0,
                                dateAdded = 0,
                                updateStrategy = UpdateStrategy.ALWAYS_UPDATE,
                                calculateInterval = 0,
                                pinned = false,
                                version = 0,
                                completedAt = null,
                            )
                        }
                    }
                }
                reads.awaitAll() shouldHaveSize 100
                writes.awaitAll() shouldHaveSize 20
            }

            val lastRowId = handler.await(inTransaction = false) { db ->
                db.novelsQueries.selectLastInsertedRowId().executeAsOne()
            }
            lastRowId shouldBe 20L
        } finally {
            txExecutor.shutdownNow()
            driver.close()
        }
    }
}
