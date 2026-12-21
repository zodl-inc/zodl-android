package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.sdk.model.PersistableWallet
import cash.z.ecc.sdk.fixture.SeedPhraseFixture
import co.electriccoin.zcash.ui.common.provider.PersistableWalletProvider
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ZashiSpendingKeyDataSourceTest {
    private val dataSource =
        ZashiSpendingKeyDataSourceImpl(
            persistableWalletProvider =
                mockk<PersistableWalletProvider> {
                    coEvery { requirePersistableWallet() } returns
                        mockk<PersistableWallet> { every { seedPhrase } returns SeedPhraseFixture.new() }
                },
            accountDataSource = mockk(),
        )

    @Test
    fun theSeedIsClearedOnceTheBlockReturns() =
        runBlocking {
            var bytes = ByteArray(0)

            val result =
                dataSource.useZashiSeed { seed ->
                    bytes = seed.byteArray
                    bytes.any { it != 0.toByte() }
                }

            assertTrue(result)
            assertEquals(SEED_LENGTH, bytes.size)
            assertTrue(bytes.all { it == 0.toByte() })
        }

    @Test
    fun theSeedIsClearedWhenTheBlockThrows() =
        runBlocking {
            var bytes = ByteArray(0)

            assertFailsWith<IllegalStateException> {
                dataSource.useZashiSeed { seed ->
                    bytes = seed.byteArray
                    error("signing failed")
                }
            }

            assertEquals(SEED_LENGTH, bytes.size)
            assertTrue(bytes.all { it == 0.toByte() })
        }
}

private const val SEED_LENGTH = 64
