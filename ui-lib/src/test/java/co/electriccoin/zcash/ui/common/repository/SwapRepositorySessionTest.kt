package co.electriccoin.zcash.ui.common.repository

import co.electriccoin.zcash.ui.common.datasource.SwapDataSource
import co.electriccoin.zcash.ui.common.provider.SwapAssetCacheProvider
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * [SwapRepository.clearIfSession] clears only the session that is still current, so a Swap or Pay screen that is
 * cleaned up after a newer one opened leaves the newer session alone.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SwapRepositorySessionTest {
    @Test
    fun startSessionMakesANewSessionCurrent() =
        runTest {
            val repository = repository()
            val first = repository.sessionId

            repository.startSession()

            assertNotEquals(first, repository.sessionId)
        }

    @Test
    fun clearOfAnOlderSessionDoesNotWipeTheNewerSession() =
        runTest {
            val repository = repository()
            repository.startSession()
            val olderSession = repository.sessionId
            repository.startSession()
            repository.requestRefreshAssets()
            runCurrent()
            assertTrue(repository.assets.value.isLoading)

            repository.clearIfSession(olderSession)
            runCurrent()

            assertTrue(repository.assets.value.isLoading)
        }

    @Test
    fun clearOfTheCurrentSessionClearsTheSwapState() =
        runTest {
            val repository = repository()
            repository.startSession()
            repository.requestRefreshAssets()
            runCurrent()
            assertTrue(repository.assets.value.isLoading)

            repository.clearIfSession(repository.sessionId)
            runCurrent()

            assertFalse(repository.assets.value.isLoading)
            assertEquals(null, repository.quote.value)
        }

    private fun TestScope.repository(): SwapRepositoryImpl {
        val dataSource = mockk<SwapDataSource> { coEvery { getSupportedTokens() } coAnswers { awaitCancellation() } }
        val cache = mockk<SwapAssetCacheProvider>(relaxed = true)
        return SwapRepositoryImpl(dataSource, cache).apply { scope = backgroundScope }
    }
}
