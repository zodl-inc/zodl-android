package co.electriccoin.zcash.ui.common.model

import cash.z.ecc.android.sdk.ledger.LedgerSiblingAccount
import cash.z.ecc.android.sdk.model.Account
import cash.z.ecc.android.sdk.model.AccountUuid
import cash.z.ecc.android.sdk.model.Zip32AccountIndex
import io.mockk.mockk
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * [siblingAccountsOf] hands the signing session the device's other accounts and nothing else: never
 * the account being signed for, never another device's, never an account without a stored binding.
 */
class LedgerSiblingAccountsTest {
    private val signing = account(uuidSeed = 0, index = 0L)

    @Test
    fun theSigningAccountIsNeverItsOwnSibling() {
        assertEquals(emptyList(), siblingAccountsOf(signing, listOf(signing)))
    }

    @Test
    fun theOtherAccountsOfTheSameDeviceAreSiblings() {
        val second = account(uuidSeed = 1, index = 1L)
        val third = account(uuidSeed = 2, index = 5L)

        assertEquals(
            listOf(sibling(second), sibling(third)),
            siblingAccountsOf(signing, listOf(signing, second, third))
        )
    }

    @Test
    fun anAccountOfAnotherDeviceIsNotASibling() {
        val otherDevice = account(uuidSeed = 1, index = 1L, deviceIdentity = OTHER_DEVICE)

        assertEquals(emptyList(), siblingAccountsOf(signing, listOf(signing, otherDevice)))
    }

    @Test
    fun anAccountWithoutAStoredBindingIsNotASibling() {
        val unbound = account(uuidSeed = 1, index = null, deviceIdentity = null)

        assertEquals(emptyList(), siblingAccountsOf(signing, listOf(signing, unbound)))
    }

    @Test
    fun anAccountTheDeviceCannotNameAsADestinationIsNotASibling() {
        val tooHigh = account(uuidSeed = 1, index = LEDGER_MAX_ACCOUNT_INDEX + 1)
        val highest = account(uuidSeed = 2, index = LEDGER_MAX_ACCOUNT_INDEX)

        assertEquals(listOf(sibling(highest)), siblingAccountsOf(signing, listOf(tooHigh, highest)))
    }

    @Test
    fun accountsThatAreNotLedgerAccountsAreIgnored() {
        assertEquals(emptyList(), siblingAccountsOf(signing, listOf(mockk<WalletAccount>(), signing)))
    }

    @Test
    fun aSigningAccountWithoutAStoredBindingHasNoSiblings() {
        val unbound = account(uuidSeed = 0, index = null, deviceIdentity = null)
        val other = account(uuidSeed = 1, index = 1L)

        assertEquals(emptyList(), siblingAccountsOf(unbound, listOf(unbound, other)))
    }

    private fun sibling(account: LedgerAccount) =
        LedgerSiblingAccount(
            accountUuid = account.sdkAccount.accountUuid,
            zip32AccountIndex = checkNotNull(account.zip32AccountIndex)
        )

    private fun account(
        uuidSeed: Int,
        index: Long?,
        deviceIdentity: String? = DEVICE,
    ) = LedgerAccount(
        sdkAccount = Account.new(AccountUuid.new(ByteArray(UUID_SIZE) { (it + uuidSeed).toByte() })),
        unifiedAddress = "u1secret",
        transparentAddress = "t1secret",
        orchardBalance = null,
        ironwoodBalance = null,
        transparentBalance = null,
        isSelected = false,
        deviceIdentity = deviceIdentity,
        zip32AccountIndex = index?.let { Zip32AccountIndex.new(it) },
    )

    private companion object {
        const val DEVICE = "tpk0-deadbeef"
        const val OTHER_DEVICE = "tpk0-cafe"
        const val UUID_SIZE = 16
    }
}
