package id.startapp.infrastructure.sync

import id.startapp.domain.types.Result
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

class BackgroundSyncManagerTest {

    private val bed = SyncTestBed()

    @BeforeTest
    fun setUp() {
        startKoin { modules(module { single { SyncWorker(bed.cacheDao, bed.engine) { true } } }) }
        BackgroundSyncManager.init()
    }

    @AfterTest
    fun tearDown() {
        stopKoin()
        bed.close()
    }

    @Test
    fun requestsMadeDuringASyncDoNotStartAnother() = runBlocking {
        val serverAnswers = CompletableDeferred<Unit>()
        var pulls = 0
        val handler = FakeSyncHandler(
            onPull = {
                pulls++
                PullResult()
            },
            onPush = {
                serverAnswers.await()
                Result.Success(PushResult())
            },
        ).also(bed.registry::register)
        bed.queue("change")

        repeat(3) { BackgroundSyncManager.requestImmediateSync() }
        waitUntil { handler.pushed.isNotEmpty() }
        BackgroundSyncManager.requestImmediateSync()
        serverAnswers.complete(Unit)

        waitUntil { bed.outboxDao.countPending() == 0L && pulls > 0 }
        delay(SETTLE_MS)
        assertEquals(listOf("change"), handler.pushed.map { it.entityId })
        assertEquals(1, pulls)
    }

    /** The sync runs on real threads, not on a test clock. */
    private suspend fun waitUntil(condition: () -> Boolean) = withTimeout(10.seconds) {
        while (!condition()) delay(POLL_MS)
    }

    private companion object {
        const val POLL_MS = 10L
        const val SETTLE_MS = 200L
    }
}
