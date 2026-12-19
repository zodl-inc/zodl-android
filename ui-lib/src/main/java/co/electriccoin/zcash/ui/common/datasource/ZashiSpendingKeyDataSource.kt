package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.bip39.Mnemonics
import cash.z.ecc.android.bip39.toSeed
import cash.z.ecc.android.sdk.model.FirstClassByteArray
import cash.z.ecc.android.sdk.model.UnifiedSpendingKey
import cash.z.ecc.android.sdk.tool.DerivationTool
import co.electriccoin.zcash.ui.common.provider.PersistableWalletProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface ZashiSpendingKeyDataSource {
    suspend fun getZashiSpendingKey(): UnifiedSpendingKey

    /**
     * Runs [block] with the BIP 39 seed of the wallet's seed phrase, which the Zodl account was derived from, and
     * clears its bytes when [block] returns or throws. The seed is secret: never keep it beyond [block], never log it,
     * and never call its `toString`, which prints every byte as hex.
     */
    suspend fun <T> useZashiSeed(block: suspend (FirstClassByteArray) -> T): T
}

class ZashiSpendingKeyDataSourceImpl(
    private val persistableWalletProvider: PersistableWalletProvider,
    private val accountDataSource: AccountDataSource,
) : ZashiSpendingKeyDataSource {
    override suspend fun getZashiSpendingKey(): UnifiedSpendingKey =
        useZashiSeed { seed ->
            withContext(Dispatchers.IO) {
                DerivationTool.getInstance().deriveUnifiedSpendingKey(
                    seed = seed.byteArray,
                    network = persistableWalletProvider.requirePersistableWallet().network,
                    accountIndex = accountDataSource.getZashiAccount().hdAccountIndex,
                )
            }
        }

    override suspend fun <T> useZashiSeed(block: suspend (FirstClassByteArray) -> T): T {
        val seed =
            withContext(Dispatchers.IO) {
                val persistableWallet = persistableWalletProvider.requirePersistableWallet()
                Mnemonics.MnemonicCode(persistableWallet.seedPhrase.joinToString()).toSeed()
            }
        return try {
            block(FirstClassByteArray(seed))
        } finally {
            seed.fill(0)
        }
    }
}
