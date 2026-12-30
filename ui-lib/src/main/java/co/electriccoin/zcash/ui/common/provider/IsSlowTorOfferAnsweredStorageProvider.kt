package co.electriccoin.zcash.ui.common.provider

import co.electriccoin.zcash.preference.StandardPreferenceProvider
import co.electriccoin.zcash.preference.model.entry.PreferenceKey

/**
 * Whether the offer to turn off a slow Tor was ever answered. The next offer then also has a way to turn Tor off for
 * good. Cleared when Tor is turned off for good.
 */
interface IsSlowTorOfferAnsweredStorageProvider : BooleanStorageProvider

class IsSlowTorOfferAnsweredStorageProviderImpl(
    override val preferenceHolder: StandardPreferenceProvider,
) : BaseBooleanStorageProvider(key = PreferenceKey("is_slow_tor_offer_answered")),
    IsSlowTorOfferAnsweredStorageProvider
