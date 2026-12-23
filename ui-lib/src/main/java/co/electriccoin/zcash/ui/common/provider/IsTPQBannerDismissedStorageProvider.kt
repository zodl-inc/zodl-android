package co.electriccoin.zcash.ui.common.provider

import co.electriccoin.zcash.preference.StandardPreferenceProvider
import co.electriccoin.zcash.preference.model.entry.PreferenceKey

/**
 * Whether the Home "New: Post Quantum Address" banner was dismissed for good: by Not Now on the announcement sheet, or
 * by any completed move. `null` while it never was.
 */
interface IsTPQBannerDismissedStorageProvider : NullableBooleanStorageProvider

class IsTPQBannerDismissedStorageProviderImpl(
    override val preferenceHolder: StandardPreferenceProvider,
) : BaseNullableBooleanStorageProvider(
        key = PreferenceKey("is_pq_banner_dismissed"),
    ),
    IsTPQBannerDismissedStorageProvider
