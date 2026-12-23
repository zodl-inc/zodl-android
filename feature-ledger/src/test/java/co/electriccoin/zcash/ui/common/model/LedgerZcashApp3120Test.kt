package co.electriccoin.zcash.ui.common.model

import cash.z.ecc.android.sdk.exception.LedgerException
import co.electriccoin.zcash.ledger.R
import co.electriccoin.zcash.ui.design.util.StringResource
import io.mockk.mockk
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Zcash app 3.12.0, the version for NU8, is the oldest the SDK pairs with and signs with: the copy that asks for an
 * update, the copy for a transaction the Ledger can't sign, and the shielding note for what Zcash app 3.11.3 and later
 * show. The strings are read from the module directory, the unit tests' working directory.
 */
class LedgerZcashApp3120Test {
    private val english = strings("values")

    private val spanish = strings("values-es")

    @Test
    fun theMinimumZcashAppVersionIs3120() {
        assertEquals("3.12.0", LEDGER_ZCASH_APP_MIN_VERSION)
    }

    /**
     * The SDK throws AppTooOld at pairing and at signing; every context asks for the update and offers Try again,
     * which looks for the device again once the app is updated.
     */
    @Test
    fun anAppOlderThan3120AsksForTheUpdateInEveryContext() {
        LedgerIssueContext.entries.forEach { context ->
            val issue = mockk<LedgerException.AppTooOld>(relaxed = true).toLedgerIssue(context)

            assertEquals(LedgerIssueKind.APP_TOO_OLD, issue.kind, context.name)
            assertEquals(LedgerIssueRetry.RECONNECT, issue.retry, context.name)
            assertEquals(
                StringResource.ByResource(R.string.ledger_error_appTooOld_title, emptyList()),
                issue.title,
                context.name
            )
            assertEquals(
                StringResource.ByResource(R.string.ledger_error_appTooOld_message, listOf("3.12.0")),
                issue.message,
                context.name
            )
        }
    }

    @Test
    fun theUpdateCopyNamesTheVersionAndLedgerLive() {
        assertEquals(
            "Update the Zcash app on your Ledger to version 3.12.0 or later in Ledger Live, then try again.",
            english.getValue("ledger_error_appTooOld_message").replace("%1\$s", LEDGER_ZCASH_APP_MIN_VERSION)
        )
        assertTrue(spanish.getValue("ledger_error_appTooOld_message").contains("%1\$s"))
        assertTrue(spanish.getValue("ledger_error_appTooOld_message").contains("Ledger Live"))
    }

    /**
     * A transaction the Ledger can't sign reads as such while signing, with no Try again, and its copy says that
     * nothing was sent, whatever the cause.
     */
    @Test
    fun aTransactionTheLedgerCannotSignHasItsOwnCopy() {
        val issue =
            mockk<LedgerException.TransactionNotSignable>(relaxed = true).toLedgerIssue(LedgerIssueContext.SIGNING)

        assertEquals(LedgerIssueKind.NOT_SIGNABLE, issue.kind)
        assertEquals(LedgerIssueRetry.NONE, issue.retry)
        assertEquals(StringResource.ByResource(R.string.ledger_sign_error_notSignable_title, emptyList()), issue.title)
        assertEquals(
            StringResource.ByResource(R.string.ledger_sign_error_notSignable_message, emptyList()),
            issue.message
        )
        assertEquals("Can\\'t Sign This Transaction", english.getValue("ledger_sign_error_notSignable_title"))
        assertEquals(
            "Your Ledger can’t sign a transaction built this way, so nothing was sent and your funds didn’t move. " +
                "Trying again won’t change that.",
            english.getValue("ledger_sign_error_notSignable_message")
        )
        assertFalse(english.getValue("ledger_sign_error_notSignable_message").contains("Orchard"))
    }

    /**
     * From Zcash app 3.11.3 the Ledger names the account an internal address belongs to, by its ordinal, instead of
     * showing the address; no copy says it shows an internal address any more.
     */
    @Test
    fun theShieldingNoteSaysTheLedgerShowsTheAccount() {
        assertEquals(
            "While shielding, your Ledger shows the funds going to your own account, named by its number, " +
                "such as “1st Account”. That’s expected.",
            english.getValue("ledger_sign_shielding_address_note")
        )
        english.forEach { (key, value) -> assertFalse(value.contains("internal Zodl address"), key) }
    }

    @Test
    fun theChangedSpanishStringsAreMarkedForReview() {
        val text = File("src/main/res/values-es/strings.xml").readText()
        CHANGED_KEYS.forEach { key ->
            assertTrue(
                Regex("""<!-- MOB-2984: needs translation review -->\s*<string name="$key">""").containsMatchIn(text),
                key
            )
            assertTrue(spanish.getValue(key).isNotBlank(), key)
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
        val STRING = Regex("""<string name="([^"]+)">([^<]*)</string>""")

        val CHANGED_KEYS =
            listOf(
                "ledger_error_appTooOld_message",
                "ledger_sign_error_notSignable_message",
                "ledger_sign_shielding_address_note",
            )
    }
}
