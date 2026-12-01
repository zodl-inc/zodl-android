package co.electriccoin.zcash.ui.common.repository

import androidx.compose.ui.graphics.Color
import cash.z.ecc.android.sdk.model.AccountUuid
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.common.datasource.AccountDataSource
import co.electriccoin.zcash.ui.common.datasource.MetadataDataSource
import co.electriccoin.zcash.ui.common.datasource.SwapTrackingMetadata
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.SimpleSwapAsset
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.SwapMode
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.model.SwapStatus
import co.electriccoin.zcash.ui.common.model.ViewOnlyAccount
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.ZecSimpleSwapAsset
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.model.metadata.MetadataV3
import co.electriccoin.zcash.ui.common.model.metadata.SwapMetadataV3
import co.electriccoin.zcash.ui.common.model.metadata.swapMetadataKey
import co.electriccoin.zcash.ui.common.provider.MetadataKeyStorageProvider
import co.electriccoin.zcash.ui.common.provider.PersistableWalletProvider
import co.electriccoin.zcash.ui.common.provider.SimpleSwapAssetProvider
import co.electriccoin.zcash.ui.common.serialization.metadata.MetadataKey
import co.electriccoin.zcash.ui.design.util.combineToFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.math.BigDecimal
import java.time.Instant

@Suppress("TooManyFunctions")
interface MetadataRepository {
    /**
     * Every account's metadata by its UUID, each read under the account's own key; empty at first,
     * an account missing until its metadata is read. Shared by all collectors, and the accounts are
     * subscribed to again only when their set changes, each keeping its entry while it is read again.
     */
    val metadata: StateFlow<Map<AccountUuid, MetadataV3>>

    /**
     * Returns whether the change was saved. The write finishes in the repository's own scope even
     * when the caller is cancelled, and a false result has already been logged.
     */
    suspend fun flipTxBookmark(txId: String): Boolean

    /**
     * Returns whether the note was saved; see [flipTxBookmark].
     */
    suspend fun createOrUpdateTxNote(txId: String, note: String): Boolean

    /**
     * Returns whether the note was deleted; see [flipTxBookmark].
     */
    suspend fun deleteTxNote(txId: String): Boolean

    /**
     * A background write: a failure is only logged.
     */
    fun markTxMemoAsRead(txId: String)

    /**
     * Returns whether the swap was saved; see [flipTxBookmark]. A record with the same
     * [TransactionSwapMetadata.swapKey] is replaced.
     */
    @Suppress("LongParameterList")
    suspend fun markTxAsSwap(
        depositAddress: String,
        provider: String,
        origin: SwapAsset,
        destination: SwapAsset,
        totalFees: Zatoshi,
        totalFeesUsd: BigDecimal,
        amountOutFormatted: BigDecimal,
        mode: SwapMode,
        status: SwapStatus,
        tracking: SwapTrackingMetadata = SwapTrackingMetadata(),
    ): Boolean

    /**
     * A background write from swap status polling, to the swap whose [TransactionSwapMetadata.swapKey] is
     * [swapKey]: a failure is only logged. A [refundedAmountFormatted] is saved only with a [SwapStatus.REFUNDED]
     * status, and a null one keeps the amount saved before.
     */
    fun updateSwap(
        swapKey: String,
        amountOutFormatted: BigDecimal,
        status: SwapStatus,
        mode: SwapMode,
        origin: SwapAsset,
        destination: SwapAsset,
        refundedAmountFormatted: BigDecimal? = null,
    )

    // fun deleteSwap(depositAddress: String)

    /**
     * A background write: a failure is only logged.
     */
    fun addSwapAssetToHistory(tokenTicker: String, chainTicker: String)

    fun observeTransactionMetadata(transaction: Transaction): Flow<TransactionMetadata>

    fun observeSwapMetadata(): Flow<List<TransactionSwapMetadata>?>

    /**
     * The swap whose [TransactionSwapMetadata.swapKey] is [swapKey], else the first swap deposited to it as an
     * address.
     */
    suspend fun getSwapMetadata(swapKey: String): TransactionSwapMetadata?

    fun observeLastUsedAssetHistory(): Flow<Set<SimpleSwapAsset>?>

    /** [accountUuid]'s icon colour from [metadata], null while unread or when it has none. */
    fun observeColor(accountUuid: AccountUuid): Flow<Color?>

    /** Stores [color] as [account]'s icon colour and returns whether it was saved; see [flipTxBookmark]. */
    suspend fun setAccountColor(account: WalletAccount, color: Color): Boolean

    fun delete()
}

@Suppress("TooManyFunctions")
class MetadataRepositoryImpl(
    private val accountDataSource: AccountDataSource,
    private val metadataDataSource: MetadataDataSource,
    private val metadataKeyStorageProvider: MetadataKeyStorageProvider,
    private val persistableWalletProvider: PersistableWalletProvider,
    private val simpleSwapAssetProvider: SimpleSwapAssetProvider
) : MetadataRepository {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    private val mutex = Mutex()

    private val keyMutex = Mutex()

    @OptIn(ExperimentalCoroutinesApi::class)
    override val metadata: StateFlow<Map<AccountUuid, MetadataV3>> =
        accountDataSource.allAccounts
            .filterNotNull()
            .distinctUntilChangedBy { accounts -> accounts.map { it.sdkAccount.accountUuid } }
            .flatMapLatest { accounts ->
                val previous = metadata.value
                accounts
                    .map { account ->
                        val uuid = account.sdkAccount.accountUuid
                        observeMetadata(account, initial = previous[uuid]).map { uuid to it }
                    }.combineToFlow()
                    .map { entries -> entries.mapNotNull { (uuid, content) -> content?.let { uuid to it } }.toMap() }
            }.stateIn(
                scope = scope,
                started = SharingStarted.WhileSubscribed(0, 0),
                initialValue = emptyMap()
            )

    /** The selected account's entry in [metadata]. */
    private val selectedMetadata: Flow<MetadataV3?> =
        combine(
            accountDataSource.selectedAccount.map { it?.sdkAccount?.accountUuid }.distinctUntilChanged(),
            metadata
        ) { uuid, all -> uuid?.let { all[it] } }.distinctUntilChanged()

    override suspend fun flipTxBookmark(txId: String) =
        updateMetadataAndAwait {
            metadataDataSource.flipTxAsBookmarked(txId = txId, key = it)
        }

    override suspend fun createOrUpdateTxNote(txId: String, note: String) =
        updateMetadataAndAwait {
            metadataDataSource.createOrUpdateTxNote(txId = txId, key = it, note = note)
        }

    override suspend fun deleteTxNote(txId: String) =
        updateMetadataAndAwait {
            metadataDataSource.deleteTxNote(txId = txId, key = it)
        }

    override fun markTxMemoAsRead(txId: String) =
        updateMetadata {
            metadataDataSource.markTxMemoAsRead(txId = txId, key = it)
        }

    override suspend fun markTxAsSwap(
        depositAddress: String,
        provider: String,
        origin: SwapAsset,
        destination: SwapAsset,
        totalFees: Zatoshi,
        totalFeesUsd: BigDecimal,
        amountOutFormatted: BigDecimal,
        mode: SwapMode,
        status: SwapStatus,
        tracking: SwapTrackingMetadata,
    ) = updateMetadataAndAwait {
        metadataDataSource.markTxAsSwap(
            depositAddress = depositAddress,
            provider = provider,
            totalFees = totalFees,
            totalFeesUsd = totalFeesUsd,
            amountOutFormatted = amountOutFormatted,
            key = it,
            origin =
                simpleSwapAssetProvider
                    .get(tokenTicker = origin.tokenTicker, chainTicker = origin.chainTicker),
            destination =
                simpleSwapAssetProvider
                    .get(tokenTicker = destination.tokenTicker, chainTicker = destination.chainTicker),
            mode = mode,
            status = status,
            tracking = tracking,
        )
    }

    override fun updateSwap(
        swapKey: String,
        amountOutFormatted: BigDecimal,
        status: SwapStatus,
        mode: SwapMode,
        origin: SwapAsset,
        destination: SwapAsset,
        refundedAmountFormatted: BigDecimal?,
    ) = updateMetadata {
        metadataDataSource.updateSwap(
            swapKey = swapKey,
            amountOutFormatted = amountOutFormatted,
            status = status,
            mode = mode,
            origin =
                simpleSwapAssetProvider
                    .get(tokenTicker = origin.tokenTicker, chainTicker = origin.chainTicker),
            destination =
                simpleSwapAssetProvider
                    .get(tokenTicker = destination.tokenTicker, chainTicker = destination.chainTicker),
            key = it,
            refundedAmountFormatted = refundedAmountFormatted,
        )
    }

    // override fun deleteSwap(depositAddress: String) =
    //     updateMetadata {
    //         metadataDataSource.deleteSwap(depositAddress = depositAddress, key = it)
    //     }

    override fun addSwapAssetToHistory(tokenTicker: String, chainTicker: String) =
        updateMetadata {
            metadataDataSource.addSwapAssetToHistory(tokenTicker = tokenTicker, chainTicker = chainTicker, key = it)
        }

    /**
     * A swap is matched to [transaction] by its deposit transaction id first. A swap without one is matched by
     * the deposit address, except for a provider whose deposit address every swap shares, which would tie each
     * of its swaps to every transaction paying that address.
     */
    override fun observeTransactionMetadata(transaction: Transaction): Flow<TransactionMetadata> {
        val txId = transaction.id.txIdString()
        val depositAddress = transaction.recipient

        return selectedMetadata
            .filterNotNull()
            .map { metadata ->
                val accountMetadata = metadata.accountMetadata
                val swaps = accountMetadata.swaps.swapIds
                val swapMetadata =
                    swaps.find { it.depositTxId == txId }
                        ?: depositAddress?.let { address ->
                            swaps.find {
                                it.depositAddress == address &&
                                    !SwapProvider.from(it.provider).isDepositAddressShared
                            }
                        }
                TransactionMetadata(
                    isBookmarked = accountMetadata.bookmarked.find { it.txId == txId }?.isBookmarked == true,
                    isRead = accountMetadata.read.any { it == txId },
                    note = accountMetadata.annotations.find { it.txId == txId }?.content,
                    swapMetadata = swapMetadata?.toBusinessObject()
                )
            }.distinctUntilChanged()
    }

    private fun SwapMetadataV3.toBusinessObject(): TransactionSwapMetadata {
        val origin = simpleSwapAssetProvider.get(tokenTicker = fromAsset.token, chainTicker = fromAsset.chain)
        return TransactionSwapMetadata(
            depositAddress = depositAddress,
            lastUpdated = lastUpdated,
            origin = origin,
            destination =
                toAsset.let {
                    simpleSwapAssetProvider.get(tokenTicker = it.token, chainTicker = it.chain)
                },
            mode =
                if (origin is ZecSimpleSwapAsset) {
                    when (exactInput) {
                        true -> SwapMode.EXACT_INPUT
                        false -> SwapMode.EXACT_OUTPUT
                        null -> SwapMode.EXACT_INPUT
                    }
                } else {
                    SwapMode.FLEX_INPUT
                },
            status = status ?: SwapStatus.SUCCESS,
            amountOutFormatted = amountOutFormatted ?: BigDecimal(0),
            provider = provider,
            totalFees = totalFees,
            totalFeesUsd = totalFeesUsd,
            depositTxId = depositTxId,
            chainId = chainId,
            swapId = swapId,
            slippage = slippage,
            deadline = deadline,
            affiliateFee = affiliateFee,
            amountInFormatted = amountInFormatted,
            destinationAddress = destinationAddress,
            refundAddress = refundAddress,
            amountInUsd = amountInUsd,
            amountOutUsd = amountOutUsd,
            originAssetId = fromAssetId,
            destinationAssetId = toAssetId,
            quotedAmountOutFormatted = quotedAmountOutFormatted,
            refundedAmountFormatted = refundedAmountFormatted,
        )
    }

    override fun observeSwapMetadata(): Flow<List<TransactionSwapMetadata>?> =
        selectedMetadata
            .map { metadata ->
                metadata
                    ?.accountMetadata
                    ?.swaps
                    ?.swapIds
                    ?.map { it.toBusinessObject() }
            }.distinctUntilChanged()

    override suspend fun getSwapMetadata(swapKey: String): TransactionSwapMetadata? {
        val swaps =
            selectedMetadata
                .filterNotNull()
                .first()
                .accountMetadata
                .swaps
                .swapIds
        return (
            swaps.firstOrNull { it.swapKey == swapKey }
                ?: swaps.firstOrNull {
                    it.depositAddress == swapKey && !SwapProvider.from(it.provider).isDepositAddressShared
                }
        )?.toBusinessObject()
    }

    override fun observeLastUsedAssetHistory(): Flow<Set<SimpleSwapAsset>?> =
        selectedMetadata
            .map {
                it
                    ?.accountMetadata
                    ?.swaps
                    ?.lastUsedAssetHistory
                    ?.toSimpleAssetSet()
            }.distinctUntilChanged()

    override fun observeColor(accountUuid: AccountUuid): Flow<Color?> =
        metadata.map { it[accountUuid]?.accountMetadata?.appearance?.color }.distinctUntilChanged()

    /**
     * [account]'s metadata: [initial] first, the content [metadata] already holds or null, so a slow
     * key never holds back the other accounts and a change of the account set never blanks a known
     * entry; then the content as it changes, without the data source's leading null. A failure is
     * logged and keeps the last content.
     */
    private fun observeMetadata(account: WalletAccount, initial: MetadataV3?): Flow<MetadataV3?> =
        flow {
            emit(initial)
            emitAll(metadataDataSource.observe(getMetadataKey(account)).dropWhile { it == null })
        }.catch { e -> Twig.error(e) { "Unable to read Metadata" } }

    override suspend fun setAccountColor(account: WalletAccount, color: Color): Boolean =
        updateMetadataAndAwait(account) { metadataDataSource.setAccountColor(color = color, key = it) }

    @Suppress("TooGenericExceptionCaught")
    override fun delete() {
        scope.launch {
            mutex.withLock {
                accountDataSource.getAllAccounts().forEach {
                    try {
                        val key = getMetadataKey(it)
                        metadataDataSource.delete(key)
                    } catch (e: Exception) {
                        Twig.error(e) { "Unable to delete Metadata" }
                    }
                }
            }
        }
    }

    private fun updateMetadata(block: suspend (MetadataKey) -> Boolean) {
        scope.launch { updateMetadataLocked(block = block) }
    }

    private suspend fun updateMetadataAndAwait(
        account: WalletAccount? = null,
        block: suspend (MetadataKey) -> Boolean
    ): Boolean = scope.async { updateMetadataLocked(account, block) }.await()

    /**
     * Runs [block] for [account]'s key, the selected account's without one, and returns whether the
     * change was saved, logging a failure at error.
     */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun updateMetadataLocked(
        account: WalletAccount? = null,
        block: suspend (MetadataKey) -> Boolean
    ): Boolean =
        mutex.withLock {
            try {
                val key = getMetadataKey(account ?: accountDataSource.getSelectedAccount())
                block(key).also { isSaved ->
                    if (!isSaved) Twig.error { "Unable to update Metadata, the change was not saved" }
                }
            } catch (e: Exception) {
                Twig.error(e) { "Unable to update Metadata" }
                false
            }
        }

    /**
     * [account]'s key from the key storage, read without a lock; or derived from the seed and, for
     * every account but the Zodl one, the account's viewing key, then stored. Derivations run one at
     * a time and check the storage again first, so two readers never derive the same key twice.
     */
    private suspend fun getMetadataKey(account: WalletAccount): MetadataKey =
        metadataKeyStorageProvider.get(account.sdkAccount.accountUuid) ?: keyMutex.withLock {
            val key = metadataKeyStorageProvider.get(account.sdkAccount.accountUuid)

            if (key != null) {
                key
            } else {
                val persistableWallet = persistableWalletProvider.requirePersistableWallet()
                val zashiAccount = accountDataSource.getZashiAccount()
                val newKey =
                    MetadataKey.derive(
                        seedPhrase = persistableWallet.seedPhrase,
                        network = persistableWallet.network,
                        zashiAccount = zashiAccount,
                        ufvk =
                            when (account) {
                                is KeystoneAccount -> account.sdkAccount.ufvk
                                is LedgerAccount -> account.sdkAccount.ufvk
                                is ViewOnlyAccount -> account.sdkAccount.ufvk
                                is ZodlAccount -> null
                            }
                    )
                metadataKeyStorageProvider.store(account.sdkAccount.accountUuid, newKey)
                newKey
            }
        }

    private fun Set<String>.toSimpleAssetSet() =
        this
            .map {
                val data = it.split(":")
                simpleSwapAssetProvider.get(tokenTicker = data[0], chainTicker = data[1])
            }.toSet()
}

data class TransactionMetadata(
    val isBookmarked: Boolean,
    val isRead: Boolean,
    val note: String?,
    val swapMetadata: TransactionSwapMetadata?
)

/**
 * A persisted swap. The tracking fields from [depositTxId] on are null on records written before they existed and
 * for a provider that does not report them. [refundAddress] is the wallet's address the swap memo names for a
 * refund; [amountInUsd] and [amountOutUsd] are the USD values of the amount sent and the quoted amount received at
 * the quote's prices, so a swap keeps showing what it was worth when it was made. [originAssetId] and
 * [destinationAssetId] are the provider's identifiers of both assets, which tell apart two assets sharing a ticker
 * and a chain that [origin] and [destination] cannot; [quotedAmountOutFormatted] is the amount the quote expected,
 * kept apart from [amountOutFormatted], which becomes the amount actually received. [refundedAmountFormatted] is the
 * amount refunded, saved when the provider reports the swap refunded.
 */
data class TransactionSwapMetadata(
    val depositAddress: String,
    val provider: String,
    val totalFees: Zatoshi,
    val totalFeesUsd: BigDecimal,
    val lastUpdated: Instant,
    val origin: SimpleSwapAsset,
    val destination: SimpleSwapAsset,
    val mode: SwapMode,
    val status: SwapStatus,
    val amountOutFormatted: BigDecimal,
    val depositTxId: String? = null,
    val chainId: String? = null,
    val swapId: String? = null,
    val slippage: BigDecimal? = null,
    val deadline: Instant? = null,
    val affiliateFee: BigDecimal? = null,
    val amountInFormatted: BigDecimal? = null,
    val destinationAddress: String? = null,
    val refundAddress: String? = null,
    val amountInUsd: BigDecimal? = null,
    val amountOutUsd: BigDecimal? = null,
    val originAssetId: String? = null,
    val destinationAssetId: String? = null,
    val quotedAmountOutFormatted: BigDecimal? = null,
    val refundedAmountFormatted: BigDecimal? = null,
) {
    /** The identity of this swap; see [swapMetadataKey]. */
    val swapKey: String
        get() = swapMetadataKey(provider = provider, depositAddress = depositAddress, depositTxId = depositTxId)
}
