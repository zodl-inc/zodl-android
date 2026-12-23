package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.bip39.Mnemonics
import cash.z.ecc.android.sdk.model.SeedPhrase

class ValidateSeedUseCase {
    /**
     * Returns the phrase only when every one of [words] is filled in. A blank word is never skipped: 12 or 18 words of
     * an unfinished 24-word phrase can have a valid checksum of their own and would restore a different wallet.
     */
    @Suppress("TooGenericExceptionCaught")
    operator fun invoke(words: List<String>): SeedPhrase? =
        try {
            require(words.none { it.isBlank() })
            val seed = words.joinToString(" ") { it.trim() }
            Mnemonics.MnemonicCode(seed).validate()
            SeedPhrase.new(seed)
        } catch (_: Mnemonics.InvalidWordException) {
            null
        } catch (_: Mnemonics.ChecksumException) {
            null
        } catch (_: Mnemonics.WordCountException) {
            null
        } catch (_: Exception) {
            null
        }
}
