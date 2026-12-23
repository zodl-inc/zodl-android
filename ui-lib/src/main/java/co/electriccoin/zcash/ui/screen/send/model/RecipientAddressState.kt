package co.electriccoin.zcash.ui.screen.send.model

import androidx.compose.runtime.saveable.mapSaver
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.zcash.ui.common.model.isTransparentLike

/**
 * @property isTPQ true when [address] is a PQ-only address, paid through a post-quantum (ZIP 333) output
 * (see [cash.z.ecc.android.sdk.Synchronizer.isTPQAddress]). Its [type] is still [AddressType.Unified], but it
 * follows the transparent rules: no memo, no zero amount.
 */
data class RecipientAddressState(
    val address: String,
    val type: AddressType?,
    val isTPQ: Boolean = false
) {
    /** Whether this recipient is paid to a transparent-like output: no memo, no zero amount. */
    val isTransparentLike: Boolean
        get() = type.isTransparentLike(isTPQ)

    companion object {
        private const val KEY_ADDRESS = "address" // $NON-NLS
        private const val KEY_TYPE = "type" // $NON-NLS
        private const val KEY_TPQ = "pq_transparent"
        private const val KEY_INVALID_REASON = "invalid_reason" // $NON-NLS
        private const val TYPE_INVALID = "invalid" // $NON-NLS
        private const val TYPE_SHIELDED = "shielded" // $NON-NLS
        private const val TYPE_TRANSPARENT = "transparent" // $NON-NLS
        private const val TYPE_TEX = "tex" // $NON-NLS
        private const val TYPE_UNIFIED = "unified" // $NON-NLS

        fun new(
            address: String,
            type: AddressType? = null,
            isTPQ: Boolean = false
        ): RecipientAddressState = RecipientAddressState(address, type, isTPQ)

        internal val Saver
            get() =
                run {
                    mapSaver(
                        save = { it.toSaverMap() },
                        restore = {
                            if (it.isEmpty()) {
                                null
                            } else {
                                val address = (it[KEY_ADDRESS] as String)
                                val type = (it[KEY_TYPE] as String?)
                                RecipientAddressState(
                                    address,
                                    when (type) {
                                        TYPE_INVALID -> {
                                            AddressType.Invalid(
                                                (it[KEY_INVALID_REASON] as String)
                                            )
                                        }

                                        TYPE_SHIELDED -> {
                                            AddressType.Shielded
                                        }

                                        TYPE_UNIFIED -> {
                                            AddressType.Unified
                                        }

                                        TYPE_TRANSPARENT -> {
                                            AddressType.Transparent
                                        }

                                        TYPE_TEX -> {
                                            AddressType.Tex
                                        }

                                        else -> {
                                            null
                                        }
                                    },
                                    it[KEY_TPQ] as Boolean? ?: false
                                )
                            }
                        }
                    )
                }

        private fun RecipientAddressState.toSaverMap(): HashMap<String, Any> {
            val saverMap = HashMap<String, Any>()

            saverMap[KEY_ADDRESS] = this.address
            saverMap[KEY_TPQ] = this.isTPQ

            if (this.type != null) {
                saverMap[KEY_TYPE] =
                    when (this.type) {
                        is AddressType.Invalid -> {
                            saverMap[KEY_INVALID_REASON] = this.type.reason
                            TYPE_INVALID
                        }

                        AddressType.Unified -> {
                            TYPE_UNIFIED
                        }

                        AddressType.Transparent -> {
                            TYPE_TRANSPARENT
                        }

                        AddressType.Shielded -> {
                            TYPE_SHIELDED
                        }

                        AddressType.Tex -> {
                            TYPE_TEX
                        }
                    }
            }
            return saverMap
        }
    }
}
