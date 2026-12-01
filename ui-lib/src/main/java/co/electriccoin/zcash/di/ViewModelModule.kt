package co.electriccoin.zcash.di

import co.electriccoin.zcash.ui.common.appbar.ZashiTopAppBarVM
import co.electriccoin.zcash.ui.common.model.SwapProvider
import co.electriccoin.zcash.ui.common.repository.SwapRepository
import co.electriccoin.zcash.ui.common.viewmodel.AuthenticationViewModel
import co.electriccoin.zcash.ui.common.viewmodel.OldHomeViewModel
import co.electriccoin.zcash.ui.common.viewmodel.WalletViewModel
import co.electriccoin.zcash.ui.screen.ScreenTimeoutVM
import co.electriccoin.zcash.ui.screen.accountlist.AccountListVM
import co.electriccoin.zcash.ui.screen.accountlist.options.WalletOptionsVM
import co.electriccoin.zcash.ui.screen.addressbook.AddressBookVM
import co.electriccoin.zcash.ui.screen.addressbook.SelectABRecipientVM
import co.electriccoin.zcash.ui.screen.advancedsettings.AdvancedSettingsVM
import co.electriccoin.zcash.ui.screen.advancedsettings.debug.DebugVM
import co.electriccoin.zcash.ui.screen.advancedsettings.debug.db.DebugDBVM
import co.electriccoin.zcash.ui.screen.advancedsettings.debug.orchardbalance.DebugOrchardBalanceVM
import co.electriccoin.zcash.ui.screen.balances.BalanceWidgetVM
import co.electriccoin.zcash.ui.screen.balances.breakdown.BalanceBreakdownVM
import co.electriccoin.zcash.ui.screen.balances.spendable.SpendableBalanceVM
import co.electriccoin.zcash.ui.screen.choosehwwallet.ChooseHWWalletVM
import co.electriccoin.zcash.ui.screen.chooseserver.ChooseServerVM
import co.electriccoin.zcash.ui.screen.chooseserver.ohttpinfo.OhttpInfoVM
import co.electriccoin.zcash.ui.screen.colorpicker.ColorPickerVM
import co.electriccoin.zcash.ui.screen.connecthw.date.HWDateVM
import co.electriccoin.zcash.ui.screen.connecthw.estimation.HWEstimationVM
import co.electriccoin.zcash.ui.screen.connecthw.height.HWHeightVM
import co.electriccoin.zcash.ui.screen.connecthw.neworactive.HWNewOrActiveVM
import co.electriccoin.zcash.ui.screen.connectkeystone.connect.KeystoneConnectVM
import co.electriccoin.zcash.ui.screen.contact.AddGenericABContactVM
import co.electriccoin.zcash.ui.screen.contact.AddZashiABContactVM
import co.electriccoin.zcash.ui.screen.contact.UpdateGenericABContactVM
import co.electriccoin.zcash.ui.screen.crashreporting.viewmodel.CrashReportingViewModel
import co.electriccoin.zcash.ui.screen.deletewallet.ResetZashiVM
import co.electriccoin.zcash.ui.screen.disconnect.DisconnectVM
import co.electriccoin.zcash.ui.screen.editaccount.EditAccountVM
import co.electriccoin.zcash.ui.screen.error.ErrorVM
import co.electriccoin.zcash.ui.screen.error.SyncErrorVM
import co.electriccoin.zcash.ui.screen.exchangerate.optin.ExchangeRateOptInVM
import co.electriccoin.zcash.ui.screen.exchangerate.picker.CurrencyConversionPickerVM
import co.electriccoin.zcash.ui.screen.exchangerate.settings.ExchangeRateSettingsVM
import co.electriccoin.zcash.ui.screen.exchangerateunavailable.ExchangeRateUnavailableVM
import co.electriccoin.zcash.ui.screen.exportvk.ExportVKVM
import co.electriccoin.zcash.ui.screen.exportvk.confirm.ExportVKConfirmVM
import co.electriccoin.zcash.ui.screen.exportvk.detail.VKDetailVM
import co.electriccoin.zcash.ui.screen.feedback.FeedbackVM
import co.electriccoin.zcash.ui.screen.flexa.FlexaViewModel
import co.electriccoin.zcash.ui.screen.home.HomeVM
import co.electriccoin.zcash.ui.screen.home.backup.WalletBackupDetailViewModel
import co.electriccoin.zcash.ui.screen.home.backup.WalletBackupInfoViewModel
import co.electriccoin.zcash.ui.screen.home.reporting.CrashReportOptInViewModel
import co.electriccoin.zcash.ui.screen.home.restoring.WalletRestoringInfoViewModel
import co.electriccoin.zcash.ui.screen.home.shieldfunds.ShieldFundsInfoVM
import co.electriccoin.zcash.ui.screen.hotfix.enhancement.EnhancementHotfixVM
import co.electriccoin.zcash.ui.screen.hotfix.ephemeral.EphemeralHotfixVM
import co.electriccoin.zcash.ui.screen.insufficientfunds.InsufficientFundsVM
import co.electriccoin.zcash.ui.screen.integrations.IntegrationsVM
import co.electriccoin.zcash.ui.screen.ironwood.IronwoodAnnouncementVM
import co.electriccoin.zcash.ui.screen.keepopen.KeepOpenVM
import co.electriccoin.zcash.ui.screen.more.MoreVM
import co.electriccoin.zcash.ui.screen.ohttpoptin.OhttpOptInVM
import co.electriccoin.zcash.ui.screen.ohttpunavailable.OhttpUnavailableVM
import co.electriccoin.zcash.ui.screen.pay.PayVM
import co.electriccoin.zcash.ui.screen.qrcode.QrCodeVM
import co.electriccoin.zcash.ui.screen.receive.ReceiveVM
import co.electriccoin.zcash.ui.screen.redeemgift.RedeemGiftVM
import co.electriccoin.zcash.ui.screen.redeemgift.ScanGiftCardVM
import co.electriccoin.zcash.ui.screen.redeemgift.paste.PasteGiftCardLinkVM
import co.electriccoin.zcash.ui.screen.request.viewmodel.RequestVM
import co.electriccoin.zcash.ui.screen.restore.date.RestoreDateVM
import co.electriccoin.zcash.ui.screen.restore.estimation.RestoreEstimationVM
import co.electriccoin.zcash.ui.screen.restore.height.RestoreHeightVM
import co.electriccoin.zcash.ui.screen.restore.seed.RestoreSeedVM
import co.electriccoin.zcash.ui.screen.restore.tor.RestoreTorVM
import co.electriccoin.zcash.ui.screen.resync.confirm.ResyncConfirmVM
import co.electriccoin.zcash.ui.screen.resync.date.ResyncDateVM
import co.electriccoin.zcash.ui.screen.resync.estimation.ResyncEstimationVM
import co.electriccoin.zcash.ui.screen.resync.height.ResyncHeightVM
import co.electriccoin.zcash.ui.screen.reviewtransaction.ReviewTransactionVM
import co.electriccoin.zcash.ui.screen.scan.ScanGenericAddressVM
import co.electriccoin.zcash.ui.screen.scan.ScanZashiAddressVM
import co.electriccoin.zcash.ui.screen.scan.thirdparty.ThirdPartyScanViewModel
import co.electriccoin.zcash.ui.screen.scankeystone.viewmodel.ScanKeystonePCZTViewModel
import co.electriccoin.zcash.ui.screen.scankeystone.viewmodel.ScanKeystoneSignInRequestViewModel
import co.electriccoin.zcash.ui.screen.selectkeystoneaccount.viewmodel.SelectKeystoneAccountViewModel
import co.electriccoin.zcash.ui.screen.send.SendViewModel
import co.electriccoin.zcash.ui.screen.signkeystonetransaction.SignKeystoneTransactionVM
import co.electriccoin.zcash.ui.screen.support.viewmodel.SupportViewModel
import co.electriccoin.zcash.ui.screen.swap.SwapVM
import co.electriccoin.zcash.ui.screen.swap.ab.AddSwapABContactVM
import co.electriccoin.zcash.ui.screen.swap.ab.SelectSwapABRecipientVM
import co.electriccoin.zcash.ui.screen.swap.detail.SwapDetailVM
import co.electriccoin.zcash.ui.screen.swap.detail.support.SwapSupportVM
import co.electriccoin.zcash.ui.screen.swap.info.SwapInfoVM
import co.electriccoin.zcash.ui.screen.swap.info.SwapRefundAddressInfoVM
import co.electriccoin.zcash.ui.screen.swap.lock.EphemeralLockVM
import co.electriccoin.zcash.ui.screen.swap.mismatch.SwapQuoteMismatchVM
import co.electriccoin.zcash.ui.screen.swap.orconfirmation.ORSwapConfirmationVM
import co.electriccoin.zcash.ui.screen.swap.picker.SwapAssetPickerArgs
import co.electriccoin.zcash.ui.screen.swap.picker.SwapAssetPickerVM
import co.electriccoin.zcash.ui.screen.swap.picker.SwapBlockchainPickerArgs
import co.electriccoin.zcash.ui.screen.swap.picker.SwapBlockchainPickerVM
import co.electriccoin.zcash.ui.screen.swap.quote.SwapQuoteVM
import co.electriccoin.zcash.ui.screen.swap.refundwarning.SwapRefundWarningVM
import co.electriccoin.zcash.ui.screen.swap.slippage.SwapSlippageVM
import co.electriccoin.zcash.ui.screen.taxexport.TaxExportViewModel
import co.electriccoin.zcash.ui.screen.texunsupported.TEXUnsupportedVM
import co.electriccoin.zcash.ui.screen.theme.ThemeVM
import co.electriccoin.zcash.ui.screen.theme.darklook.ThemeDarkLookVM
import co.electriccoin.zcash.ui.screen.theme.settings.ThemeSettingsVM
import co.electriccoin.zcash.ui.screen.toomanynotes.TooManyNotesVM
import co.electriccoin.zcash.ui.screen.tor.optin.TorOptInVM
import co.electriccoin.zcash.ui.screen.tor.settings.TorSettingsVM
import co.electriccoin.zcash.ui.screen.transactiondetail.TransactionDetailVM
import co.electriccoin.zcash.ui.screen.transactionfilters.viewmodel.TransactionFiltersVM
import co.electriccoin.zcash.ui.screen.transactionhistory.ActivityHistoryVM
import co.electriccoin.zcash.ui.screen.transactionhistory.widget.ActivityWidgetVM
import co.electriccoin.zcash.ui.screen.transactionnote.viewmodel.TransactionNoteViewModel
import co.electriccoin.zcash.ui.screen.transactionprogress.TransactionProgressVM
import co.electriccoin.zcash.ui.screen.walletbackup.WalletBackupViewModel
import co.electriccoin.zcash.ui.screen.warning.viewmodel.StorageCheckViewModel
import co.electriccoin.zcash.ui.screen.whatsnew.viewmodel.WhatsNewViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.core.parameter.parametersOf
import org.koin.core.qualifier.named
import org.koin.dsl.module

val viewModelModule =
    module {
        viewModelOf(::WalletViewModel)
        viewModelOf(::IronwoodAnnouncementVM)
        viewModelOf(::AuthenticationViewModel)
        viewModelOf(::OldHomeViewModel)
        viewModelOf(::StorageCheckViewModel)
        viewModelOf(::RestoreSeedVM)
        viewModelOf(::MoreVM)
        viewModelOf(::AdvancedSettingsVM)
        viewModelOf(::SupportViewModel)
        viewModelOf(::WhatsNewViewModel)
        viewModelOf(::ChooseServerVM)
        viewModelOf(::OhttpInfoVM)
        viewModelOf(::OhttpUnavailableVM)
        viewModelOf(::OhttpOptInVM)
        viewModelOf(::ReceiveVM)
        viewModelOf(::QrCodeVM)
        viewModelOf(::RequestVM)
        viewModelOf(::ExchangeRateUnavailableVM)
        viewModelOf(::ScanZashiAddressVM)
        viewModelOf(::ScanKeystoneSignInRequestViewModel)
        viewModelOf(::ScanKeystonePCZTViewModel)
        viewModelOf(::IntegrationsVM)
        viewModelOf(::FlexaViewModel)
        viewModelOf(::SendViewModel)
        viewModelOf(::WalletBackupViewModel)
        viewModelOf(::FeedbackVM)
        viewModelOf(::SignKeystoneTransactionVM)
        viewModelOf(::AccountListVM)
        viewModelOf(::WalletOptionsVM)
        viewModelOf(::EditAccountVM)
        viewModelOf(::ZashiTopAppBarVM)
        viewModelOf(::SelectKeystoneAccountViewModel)
        viewModelOf(::ReviewTransactionVM)
        viewModelOf(::TransactionFiltersVM)
        viewModelOf(::TransactionProgressVM)
        viewModelOf(::ActivityWidgetVM)
        viewModelOf(::ActivityHistoryVM)
        viewModelOf(::TransactionDetailVM)
        viewModelOf(::AddressBookVM)
        viewModelOf(::SelectABRecipientVM)
        viewModelOf(::TransactionNoteViewModel)
        viewModelOf(::TaxExportViewModel)
        viewModelOf(::CrashReportingViewModel)
        viewModelOf(::BalanceWidgetVM)
        viewModelOf(::HomeVM)
        viewModelOf(::RestoreHeightVM)
        viewModelOf(::RestoreDateVM)
        viewModelOf(::RestoreEstimationVM)
        viewModelOf(::ResyncConfirmVM)
        viewModelOf(::ResyncDateVM)
        viewModelOf(::ResyncEstimationVM)
        viewModelOf(::ResyncHeightVM)
        viewModelOf(::ShieldFundsInfoVM)
        viewModelOf(::WalletBackupInfoViewModel)
        viewModelOf(::ExchangeRateSettingsVM)
        viewModelOf(::WalletBackupDetailViewModel)
        viewModelOf(::ErrorVM)
        viewModelOf(::SyncErrorVM)
        viewModelOf(::SpendableBalanceVM)
        viewModelOf(::BalanceBreakdownVM)
        viewModelOf(::CrashReportOptInViewModel)
        viewModelOf(::WalletRestoringInfoViewModel)
        viewModelOf(::ThirdPartyScanViewModel)
        viewModelOf(::TorSettingsVM)
        viewModelOf(::ThemeVM)
        viewModelOf(::ThemeSettingsVM)
        viewModelOf(::ThemeDarkLookVM)
        viewModelOf(::ExportVKVM)
        viewModelOf(::ExportVKConfirmVM)
        viewModelOf(::VKDetailVM)
        viewModelOf(::TorOptInVM)
        viewModelOf(::ExchangeRateOptInVM)
        viewModel { (args: SwapAssetPickerArgs) ->
            val swapRepository =
                if (args.provider != null) {
                    get<SwapRepository>(named(args.provider))
                } else {
                    get<SwapRepository>()
                }
            SwapAssetPickerVM(
                args = args,
                getSwapAssets = get { parametersOf(swapRepository) },
                metadataRepository = get(),
                navigateToSwapAssetPicker = get(),
                filterSwapAssets = get(),
                swapRepository = swapRepository,
            )
        }
        viewModelOf(::SwapSlippageVM)
        viewModelOf(::ColorPickerVM)
        viewModelOf(::SwapRefundWarningVM)
        viewModel {
            val swapRepository = get<SwapRepository>()
            SwapVM(
                getCuratedSwapAssetsUseCase = get { parametersOf(swapRepository) },
                getSelectedWalletAccount = get(),
                getPreselectedSwapAsset = get { parametersOf(swapRepository) },
                swapRepository = swapRepository,
                navigateToSwapInfo = get(),
                cancelSwap = get { parametersOf(swapRepository) },
                navigationRouter = get(),
                requestSwapQuote = get { parametersOf(swapRepository) },
                navigateToSwapQuoteIfAvailable = get { parametersOf(swapRepository) },
                swapVMMapper = get(),
                navigateToScanAddress = get(),
                navigateToSelectSwapRecipient = get(),
                navigateToSlippage = get(),
                navigateToSwapAssetPicker = get(),
                navigateToSwapRefundWarning = get(),
                getMaxSendAmount = get(),
                navigateToTooManyNotes = get(),
            )
        }
        viewModel {
            val nearRepository = get<SwapRepository>(named(SwapProvider.NEAR))
            val aggregatorRepository = get<SwapRepository>()
            PayVM(
                getCuratedSwapAssetsUseCase = get { parametersOf(nearRepository) },
                getSelectedWalletAccount = get(),
                swapRepository = nearRepository,
                cancelSwap = get { parametersOf(aggregatorRepository) },
                navigationRouter = get(),
                requestSwapQuote = get { parametersOf(aggregatorRepository) },
                navigateToSwapQuoteIfAvailable = get { parametersOf(aggregatorRepository) },
                exactOutputVMMapper = get(),
                navigateToScanAddress = get(),
                navigateToSelectSwapRecipient = get(),
                isABContactHintVisible = get(),
                getPreselectedSwapAsset = get { parametersOf(nearRepository) },
                navigateToSlippage = get(),
                navigateToSwapAssetPicker = get(),
                navigateToSwapRefundWarning = get(),
                getMaxSendAmount = get(),
            )
        }
        viewModel {
            SwapQuoteVM(
                observeProposal = get(),
                observeSelectedWalletAccount = get(),
                applicationStateProvider = get(),
                swapRepository = get(),
                cancelSwapQuote = get(),
                cancelSwap = get { parametersOf(get<SwapRepository>()) },
                swapQuoteSuccessMapper = get(),
                submitProposal = get(),
                selectSwapProvider = get(),
                createSwapProposal = get(),
                navigationRouter = get(),
            )
        }
        viewModelOf(::ScanGenericAddressVM)
        viewModelOf(::ScanGiftCardVM)
        viewModelOf(::PasteGiftCardLinkVM)
        viewModelOf(::RedeemGiftVM)
        viewModelOf(::SelectSwapABRecipientVM)
        viewModel { (args: SwapBlockchainPickerArgs) ->
            val nearRepository = get<SwapRepository>(named(SwapProvider.NEAR))
            SwapBlockchainPickerVM(
                getCuratedSwapAssets = get { parametersOf(nearRepository) },
                args = args,
                navigateToSelectSwapBlockchain = get(),
                filterSwapBlockchains = get(),
                swapRepository = nearRepository,
                ensureSwapAssetsLoaded = get(),
            )
        }
        viewModelOf(::CurrencyConversionPickerVM)
        viewModelOf(::AddZashiABContactVM)
        viewModelOf(::AddSwapABContactVM)
        viewModelOf(::AddGenericABContactVM)
        viewModelOf(::UpdateGenericABContactVM)
        viewModelOf(::ORSwapConfirmationVM)
        viewModelOf(::SwapDetailVM)
        viewModelOf(::SwapSupportVM)
        viewModelOf(::SwapQuoteMismatchVM)
        viewModelOf(::SwapRefundAddressInfoVM)
        viewModelOf(::SwapInfoVM)
        viewModelOf(::ScreenTimeoutVM)
        viewModelOf(::EphemeralHotfixVM)
        viewModelOf(::EnhancementHotfixVM)
        viewModelOf(::EphemeralLockVM)
        viewModelOf(::DebugVM)
        viewModelOf(::DebugDBVM)
        viewModelOf(::DebugOrchardBalanceVM)
        viewModelOf(::TEXUnsupportedVM)
        viewModelOf(::InsufficientFundsVM)
        viewModelOf(::TooManyNotesVM)
        viewModelOf(::RestoreTorVM)
        viewModelOf(::ResetZashiVM)
        viewModelOf(::DisconnectVM)
        viewModelOf(::KeystoneConnectVM)
        viewModelOf(::HWNewOrActiveVM)
        viewModelOf(::HWDateVM)
        viewModelOf(::HWEstimationVM)
        viewModelOf(::HWHeightVM)
        viewModelOf(::ChooseHWWalletVM)
        viewModelOf(::KeepOpenVM)
    }
