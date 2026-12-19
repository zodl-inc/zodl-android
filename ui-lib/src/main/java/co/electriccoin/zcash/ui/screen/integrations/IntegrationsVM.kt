package co.electriccoin.zcash.ui.screen.integrations

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.gift.GiftNavigator
import co.electriccoin.zcash.ui.common.gift.GiftResources
import co.electriccoin.zcash.ui.common.model.KeystoneAccount
import co.electriccoin.zcash.ui.common.model.LedgerAccount
import co.electriccoin.zcash.ui.common.model.ViewOnlyAccount
import co.electriccoin.zcash.ui.common.model.WalletAccount
import co.electriccoin.zcash.ui.common.model.WalletRestoringState
import co.electriccoin.zcash.ui.common.model.ZodlAccount
import co.electriccoin.zcash.ui.common.tpqmigration.TPQMigrationEntry
import co.electriccoin.zcash.ui.common.tpqmigration.TPQMoveState
import co.electriccoin.zcash.ui.common.usecase.GetFlexaStatusUseCase
import co.electriccoin.zcash.ui.common.usecase.GetSelectedWalletAccountUseCase
import co.electriccoin.zcash.ui.common.usecase.GetWalletRestoringStateUseCase
import co.electriccoin.zcash.ui.common.usecase.Status
import co.electriccoin.zcash.ui.common.usecase.Status.DISABLED
import co.electriccoin.zcash.ui.common.usecase.Status.ENABLED
import co.electriccoin.zcash.ui.common.usecase.Status.UNAVAILABLE
import co.electriccoin.zcash.ui.common.viewonly.ViewOnlyContent
import co.electriccoin.zcash.ui.design.component.listitem.ListItemState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.imageRes
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.flexa.Flexa
import co.electriccoin.zcash.ui.screen.more.MoreArgs
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class IntegrationsVM(
    getWalletRestoringState: GetWalletRestoringStateUseCase,
    getSelectedWalletAccount: GetSelectedWalletAccountUseCase,
    getFlexaStatus: GetFlexaStatusUseCase,
    private val navigationRouter: NavigationRouter,
    private val giftNavigator: GiftNavigator,
    private val giftResources: GiftResources,
    private val viewOnlyContent: ViewOnlyContent,
    private val tpqMigrationEntry: TPQMigrationEntry,
) : ViewModel() {
    private val predictiveBack = BackNavigation.PredictiveBack(::onBack)

    private val isRestoring = getWalletRestoringState.observe().map { it == WalletRestoringState.RESTORING }

    val state =
        combine(
            isRestoring,
            getSelectedWalletAccount.observe(),
            getFlexaStatus.observe(),
            tpqMigrationEntry.observeMoveState(),
        ) { isRestoring, selectedAccount, flexaStatus, tpqMoveState ->
            createState(
                isRestoring = isRestoring,
                selectedAccount = selectedAccount,
                flexaStatus = flexaStatus,
                tpqMoveState = tpqMoveState,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
            initialValue = null,
        )

    private fun createState(
        isRestoring: Boolean,
        selectedAccount: WalletAccount?,
        flexaStatus: Status,
        tpqMoveState: TPQMoveState?,
    ) = IntegrationsState(
        disabledInfo =
            when {
                isRestoring -> {
                    stringRes(R.string.integrations_disabled_info)
                }

                flexaStatus == UNAVAILABLE -> {
                    null
                }

                selectedAccount is KeystoneAccount -> {
                    stringRes(R.string.integrations_disabled_info_flexa)
                }

                selectedAccount is LedgerAccount -> {
                    stringRes(R.string.integrations_disabled_info_flexa_ledger)
                }

                selectedAccount is ViewOnlyAccount -> {
                    viewOnlyContent.integrationsDisabledInfo
                }

                else -> {
                    null
                }
            },
        back = predictiveBack,
        items =
            listOfNotNull(
                ListItemState(
                    isEnabled = isRestoring.not(),
                    title = stringRes(co.electriccoin.zcash.ui.design.R.string.integrations_quantumSafe),
                    subtitle = stringRes(co.electriccoin.zcash.ui.design.R.string.integrations_quantumSafeSubtitle),
                    bigIcon = imageRes(R.drawable.ic_integrations_quantum_safe),
                    onClick = ::onQuantumSafeClicked,
                ).takeIf { tpqMoveState?.hasMovableFunds == true },
                ListItemState(
                    // Set the wallet currency by app build is more future-proof, although we hide it from
                    // the UI in the Testnet build
                    isEnabled = isRestoring.not() && selectedAccount is ZodlAccount,
                    bigIcon =
                        imageRes(
                            when (flexaStatus) {
                                ENABLED -> R.drawable.ic_integrations_flexa
                                DISABLED -> R.drawable.ic_integrations_flexa_disabled
                                UNAVAILABLE -> R.drawable.ic_integrations_flexa_disabled
                            },
                        ),
                    title = stringRes(R.string.settings_flexa),
                    subtitle =
                        stringRes(R.string.settings_flexaDesc) +
                            stringRes("\n") +
                            stringRes(
                                co.electriccoin.zcash.ui.design.R.string.settings_flexaIpDesc,
                            ),
                    onClick = ::onFlexaClicked,
                ).takeIf { flexaStatus != UNAVAILABLE },
                ListItemState(
                    title = giftResources.integrationsEntryTitle(),
                    subtitle = giftResources.integrationsEntrySubtitle(),
                    bigIcon = giftResources.integrationsEntryIcon(),
                    onClick = ::onRedeemGiftClick,
                ),
                ListItemState(
                    title =
                        stringRes(co.electriccoin.zcash.ui.design.R.string.general_more) +
                            stringRes("..."),
                    bigIcon = imageRes(R.drawable.ic_integrations_more),
                    onClick = ::onMoreClick,
                ),
            ),
    )

    private fun onBack() = navigationRouter.back()

    private fun onFlexaClicked() = navigationRouter.replace(Flexa)

    private fun onQuantumSafeClicked() {
        viewModelScope.launch { tpqMigrationEntry.navigateToTPQMigration() }
    }

    private fun onMoreClick() = navigationRouter.forward(MoreArgs)

    private fun onRedeemGiftClick() = giftNavigator.openScanner()
}
