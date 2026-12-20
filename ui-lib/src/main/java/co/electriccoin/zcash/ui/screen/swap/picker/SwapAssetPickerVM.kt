package co.electriccoin.zcash.ui.screen.swap.picker

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.model.SwapAsset
import co.electriccoin.zcash.ui.common.model.sharedMergeKeys
import co.electriccoin.zcash.ui.common.model.swapContract
import co.electriccoin.zcash.ui.common.model.swapMergeKey
import co.electriccoin.zcash.ui.common.repository.MetadataRepository
import co.electriccoin.zcash.ui.common.repository.SwapAssetsData
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.common.usecase.FilterSwapAssetsUseCase
import co.electriccoin.zcash.ui.common.usecase.GetCuratedSwapAssetsUseCase
import co.electriccoin.zcash.ui.common.usecase.NavigateToSwapAssetPickerUseCase
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.TextFieldState
import co.electriccoin.zcash.ui.design.component.listitem.ListItemState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class SwapAssetPickerVM(
    private val args: SwapAssetPickerArgs,
    getSwapAssets: GetCuratedSwapAssetsUseCase,
    metadataRepository: MetadataRepository,
    private val navigateToSwapAssetPicker: NavigateToSwapAssetPickerUseCase,
    private val filterSwapAssets: FilterSwapAssetsUseCase,
    private val swapRepository: SwapRepository,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    private val searchText = MutableStateFlow("")

    private val searchTextFieldState = searchText.map { createTextFieldState(it) }

    private val swapAssets = getSwapAssets.observe()

    private val filteredSwapAssets =
        combine(
            swapAssets,
            metadataRepository.observeLastUsedAssetHistory(),
            searchText
        ) { assets, latestUsedAssets, text ->
            filterSwapAssets(
                assets = assets,
                latestUsedAssets = latestUsedAssets,
                text = text,
                onlyChainTicker = args.onlyChainTicker
            )
        }

    val state: StateFlow<SwapAssetPickerState?> =
        combine(filteredSwapAssets, searchTextFieldState) { assets, search ->
            createState(assets, search)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
            initialValue = null
        )

    private fun createState(assets: SwapAssetsData, search: TextFieldState): SwapAssetPickerState =
        SwapAssetPickerState(
            data =
                when {
                    assets.data != null -> {
                        val sharedMergeKeys = assets.data.sharedMergeKeys()
                        SwapAssetPickerDataState.Success(
                            assets.data.map {
                                ListItemState(
                                    bigIcon = it.tokenIcon,
                                    smallIcon = it.chainIcon,
                                    title = stringRes(it.tokenTicker),
                                    subtitle = subtitleOf(it, sharedMergeKeys),
                                    onClick = { onSwapAssetClick(it) },
                                    contentType = "token",
                                    key = "${it.chainTicker}_${it.tokenTicker}_${it.assetId}"
                                )
                            }
                        )
                    }

                    assets.isLoading -> {
                        SwapAssetPickerDataState.Loading
                    }

                    else -> {
                        SwapAssetPickerDataState.Error(
                            stringRes(co.electriccoin.zcash.ui.design.R.string.coinVote_error_title),
                            stringRes(co.electriccoin.zcash.ui.design.R.string.swapAndPay_failure_wrongDesc),
                            ButtonState(
                                text = stringRes(co.electriccoin.zcash.ui.design.R.string.disconnectHWWallet_tryAgain),
                                onClick = ::onRetryClick
                            )
                        )
                    }
                },
            back = predictiveBack,
            search = search,
            title = stringRes(R.string.swap_select_token)
        )

    /**
     * The chain of [asset], followed by its shortened contract when another row shows the same token on the same
     * chain (assets kept apart because they are different tokens), so the rows can be told apart.
     */
    private fun subtitleOf(asset: SwapAsset, sharedMergeKeys: Set<String>): StringResource {
        val contract = asset.swapContract?.takeIf { asset.swapMergeKey in sharedMergeKeys }
        return if (contract == null) asset.chainName else asset.chainName + " · ${shortContract(contract)}"
    }

    private fun shortContract(contract: String): String =
        if (contract.length > SHORT_CONTRACT_LENGTH) {
            "${contract.take(SHORT_CONTRACT_PREFIX)}…${contract.takeLast(SHORT_CONTRACT_SUFFIX)}"
        } else {
            contract
        }

    private fun createTextFieldState(it: String): TextFieldState =
        TextFieldState(
            value = stringRes(it),
            onValueChange = ::onSearchTextChange,
        )

    private fun onSearchTextChange(new: String) = searchText.update { new }

    private fun onSwapAssetClick(asset: SwapAsset) {
        viewModelScope.launch { navigateToSwapAssetPicker.onSelected(asset, args) }
    }

    private fun onBack() {
        viewModelScope.launch { navigateToSwapAssetPicker.onSelectionCancelled(args) }
    }

    private fun onRetryClick() = swapRepository.requestRefreshAssets()
}

private const val SHORT_CONTRACT_PREFIX = 6
private const val SHORT_CONTRACT_SUFFIX = 4
private const val SHORT_CONTRACT_LENGTH = SHORT_CONTRACT_PREFIX + SHORT_CONTRACT_SUFFIX + 1
