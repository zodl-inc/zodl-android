package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.provider.IsMigrationTorEnabledStorageProvider
import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProvider
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class IsImmediateMigrationTorRequiredUseCaseTest {
    private val key = "account-key"

    private fun useCase(
        torOn: Boolean?,
        saved: Boolean?,
    ) = IsImmediateMigrationTorRequiredUseCase(
        isTorEnabledStorageProvider =
            mockk<IsTorEnabledStorageProvider> {
                coEvery { getStored() } returns torOn
            },
        isMigrationTorEnabledStorageProvider =
            mockk<IsMigrationTorEnabledStorageProvider> {
                coEvery { getSaved(key) } returns saved
            },
    )

    @Test
    fun withoutPromptIgnoresTheUnsavedDefault() =
        runTest {
            assertEquals(false, useCase(torOn = false, saved = null).withoutPrompt(key))
            assertEquals(false, useCase(torOn = null, saved = null).withoutPrompt(key))
        }

    @Test
    fun withoutPromptHonorsTheSavedChoiceAndGlobalTor() =
        runTest {
            assertEquals(true, useCase(torOn = false, saved = true).withoutPrompt(key))
            assertEquals(false, useCase(torOn = false, saved = false).withoutPrompt(key))
            assertEquals(true, useCase(torOn = true, saved = false).withoutPrompt(key))
            assertEquals(true, useCase(torOn = true, saved = null).withoutPrompt(key))
        }
}
