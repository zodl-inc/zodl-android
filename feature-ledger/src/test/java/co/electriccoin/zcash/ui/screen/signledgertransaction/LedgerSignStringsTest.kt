package co.electriccoin.zcash.ui.screen.signledgertransaction

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The sign sheet's copy as the resource files hold it: every `ledger_sign_` key in both languages,
 * the English lines as Figma or iOS words them, and none of the keys the sheet dropped.
 * The files are read from the module directory, which is the unit tests' working directory.
 */
class LedgerSignStringsTest {
    private val english = strings("values")

    private val spanish = strings("values-es")

    @Test
    fun everySignSheetKeyExistsInEnglishAndSpanish() {
        val englishKeys = english.keys.filter { it.startsWith(SIGN_PREFIX) }.toSet()
        val spanishKeys = spanish.keys.filter { it.startsWith(SIGN_PREFIX) }.toSet()

        assertTrue(englishKeys.isNotEmpty())
        assertEquals(emptySet(), englishKeys - spanishKeys, "missing in values-es")
        assertEquals(emptySet(), spanishKeys - englishKeys, "missing in values")
        spanishKeys.forEach { key -> assertTrue(spanish.getValue(key).isNotBlank(), key) }
    }

    /**
     * Figma's wording, except `ledger_sign_body_beforeReview`, which comes from iOS
     * (`ledger.signSheet.descBeforeReview`); Figma shows the review line in every phase.
     */
    @Test
    fun theEnglishSheetCopyMatchesFigmaOrIos() {
        mapOf(
            "ledger_sign_title" to "Confirm Transaction",
            "ledger_sign_body_beforeReview" to "Keep your Ledger unlocked and nearby.",
            "ledger_sign_body_review" to "Confirm the transaction on your Ledger device.",
            "ledger_sign_scanning" to "Looking for your Ledger",
            "ledger_sign_select_title" to "Choose your Ledger",
            "ledger_sign_connecting" to "Connecting to your Ledger",
            "ledger_sign_openingApp" to "Open the Zcash app on your Ledger",
            "ledger_sign_preparing" to "Preparing your transaction",
            "ledger_sign_streaming" to "Sending the details to your Ledger",
            "ledger_sign_awaitingReview" to "Check and approve on your Ledger",
            "ledger_sign_signing" to "Signing your transaction",
            "ledger_sign_cancel" to "Cancel Transaction",
            "ledger_sign_shielding_address_note" to
                "While shielding, your Ledger shows the funds going to your own account, named by its number, " +
                "such as “1st Account”. That’s expected.",
            "ledger_sign_error_openAppRejected_title" to "Zcash App Not Opened",
            "ledger_sign_error_openAppRejected_message" to
                "You declined opening the Zcash app on your Ledger. Try again and confirm “Open Zcash” on your device.",
        ).forEach { (key, value) -> assertEquals(value, english[key], key) }
    }

    @Test
    fun statusLinesEndWithoutPunctuationInEitherLanguage() {
        STATUS_KEYS.forEach { key ->
            listOf(english, spanish).forEach { language ->
                val value = language.getValue(key)
                assertFalse(value.endsWith(".") || value.endsWith("…"), "$key: $value")
            }
        }
    }

    /**
     * The sheet names the device app the way its own status line does, never "aplicación".
     */
    @Test
    fun theSpanishSheetCallsItLaAppDeZcashThroughout() {
        listOf(
            "ledger_sign_openingApp",
            "ledger_sign_error_openAppRejected_title",
            "ledger_sign_error_openAppRejected_message",
        ).forEach { key -> assertTrue(spanish.getValue(key).contains("app de Zcash"), key) }
        spanish
            .filterKeys { it.startsWith(SIGN_PREFIX) }
            .forEach { (key, value) -> assertFalse(value.contains("aplicación"), "$key: $value") }
    }

    /**
     * Since the Zcash app 3.11.1 the device also answers a refusal when it cannot verify an output,
     * so the message names both causes in both languages.
     */
    @Test
    fun theRejectionMessageNamesBothCauses() {
        val key = "ledger_sign_error_rejected_message"

        assertTrue(english.getValue(key).contains("rejected"), english.getValue(key))
        assertTrue(english.getValue(key).contains("verify"), english.getValue(key))
        assertTrue(spanish.getValue(key).contains("rechaz"), spanish.getValue(key))
        assertTrue(spanish.getValue(key).contains("verificar"), spanish.getValue(key))
    }

    /**
     * The rejection message is the iOS app's text in both languages.
     */
    @Test
    fun theRejectionMessageMatchesIosInBothLanguages() {
        val key = "ledger_sign_error_rejected_message"

        assertEquals(
            "The transaction was rejected on your Ledger, or your Ledger couldn’t verify it. " +
                "Try again to review it on your device.",
            english[key],
        )
        assertEquals(
            "La transacción fue rechazada en tu Ledger, o tu Ledger no pudo verificarla. " +
                "Inténtalo de nuevo para revisarla en tu dispositivo.",
            spanish[key],
        )
    }

    /**
     * The messages for the SDK's pre-flight refusals carry no address, and the one that an update
     * fixes says to update the Zcash app.
     */
    @Test
    fun theSdkRefusalMessagesNameNoAddressAndTheOutputOneAsksForAnUpdate() {
        val keys =
            listOf(
                "ledger_sign_error_userAddressRefused_title",
                "ledger_sign_error_userAddressRefused_message",
                "ledger_sign_error_outputNotReviewable_title",
                "ledger_sign_error_outputNotReviewable_message",
            )
        keys.forEach { key ->
            listOf(english, spanish).forEach { language ->
                assertTrue(ADDRESS_LIKE.find(language.getValue(key)) == null, key)
            }
        }
        val notReviewable = "ledger_sign_error_outputNotReviewable_message"
        assertTrue(english.getValue(notReviewable).contains("Update the Zcash app"))
        assertTrue(spanish.getValue(notReviewable).contains("Actualiza la app de Zcash"))
    }

    /**
     * The English refusal, update and recipient copy is the iOS app's wording, so both apps say the same.
     */
    @Test
    fun theEnglishRefusalAndRecipientCopyMatchesIos() {
        mapOf(
            "ledger_sign_error_rejected_title" to "Transaction Not Approved",
            "ledger_sign_error_userAddressRefused_title" to "Address Can’t Be Checked",
            "ledger_sign_error_userAddressRefused_message" to
                "Your Ledger can’t check the address of this payment. Nothing was sent. " +
                "Cancel and review the payment again.",
            "ledger_sign_error_outputNotReviewable_title" to "Update the Zcash App",
            "ledger_sign_error_outputNotReviewable_message" to
                "The Zcash app on your Ledger can’t show part of this transaction. Nothing was sent. " +
                "Update the Zcash app in Ledger Live, then try again.",
            "ledger_sign_recipient_title" to "Recipient address",
        ).forEach { (key, value) -> assertEquals(value, english[key], key) }
    }

    @Test
    fun theDroppedPickerAndUpdateSuggestionKeysAreGone() {
        listOf(
            "ledger_sign_select_message",
            "ledger_sign_select_cta",
            "ledger_sign_updateSuggestion",
            "ledger_sign_recipient_hintPartial",
        ).forEach { key ->
            assertFalse(key in english, key)
            assertFalse(key in spanish, key)
        }
    }

    private fun strings(folder: String): Map<String, String> {
        val file = File("src/main/res/$folder/strings.xml")
        assertTrue(file.isFile, "${file.absolutePath} is missing")
        return STRING
            .findAll(file.readText())
            .associate { match -> match.groupValues[1] to match.groupValues[2] }
    }

    private companion object {
        const val SIGN_PREFIX = "ledger_sign_"

        val STRING = Regex("""<string name="([^"]+)">([^<]*)</string>""")

        /**
         * A unified or transparent address as a single long word.
         */
        val ADDRESS_LIKE = Regex("""\b[ut]1\w{10,}""")

        val STATUS_KEYS =
            listOf(
                "ledger_sign_scanning",
                "ledger_sign_select_title",
                "ledger_sign_connecting",
                "ledger_sign_openingApp",
                "ledger_sign_preparing",
                "ledger_sign_streaming",
                "ledger_sign_awaitingReview",
                "ledger_sign_signing",
            )
    }
}
