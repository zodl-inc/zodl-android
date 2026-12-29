package co.electriccoin.zcash.ui.common.usecase

import cash.z.ecc.android.bip39.Mnemonics
import cash.z.ecc.android.sdk.model.SeedPhrase
import java.util.Locale

class ValidateSeedUseCase {
    /**
     * Returns the phrase only when every one of [words] holds exactly one word, so it always has as many words as
     * [words] has entries. A blank word is never skipped: 12 or 18 words of an unfinished 24-word phrase can have a
     * valid checksum of their own and would restore a different wallet. Several words in one entry are rejected too.
     *
     * Capital letters are accepted, the returned phrase is always lowercase.
     */
    @Suppress("TooGenericExceptionCaught")
    operator fun invoke(words: List<String>): SeedPhrase? =
        try {
            val normalized = words.map { it.trim().lowercase(Locale.US) }
            require(normalized.none { word -> word.isEmpty() || word.any { it.isWhitespace() } })
            val seed = normalized.joinToString(" ")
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
