package co.electriccoin.zcash.ui.common.usecase

import co.electriccoin.zcash.ui.common.model.migration.MigrationMode
import co.electriccoin.zcash.ui.common.provider.IsTorEnabledStorageProvider
import co.electriccoin.zcash.ui.common.repository.AutomaticServerRepository
import co.electriccoin.zcash.ui.screen.migration.battery.MigrationBatteryArgs
import co.electriccoin.zcash.ui.screen.migration.customservertor.MigrationCustomServerTorArgs
import co.electriccoin.zcash.ui.screen.migration.privacy.MigrationPrivacyArgs
import co.electriccoin.zcash.ui.screen.migration.review.MigrationReviewArgs
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GetMigrationPrivacyOrReviewDestinationUseCaseTest {
    private val key = "sapling-key"

    private fun useCase(
        isCustom: Boolean = false,
        torOn: Boolean? = false,
    ) = GetMigrationPrivacyOrReviewDestinationUseCase(
        isTorEnabledStorageProvider =
            mockk<IsTorEnabledStorageProvider> {
                coEvery { getStored() } returns torOn
            },
        automaticServerRepository =
            mockk<AutomaticServerRepository> {
                coEvery { isServerCustom() } returns isCustom
            },
    )

    @Test
    fun orchardDestinationsAreUnchanged() =
        runTest {
            assertEquals(
                MigrationReviewArgs(mode = MigrationMode.IMMEDIATE),
                useCase(torOn = true)(MigrationMode.IMMEDIATE)
            )
            assertEquals(
                MigrationPrivacyArgs(mode = MigrationMode.IMMEDIATE),
                useCase(torOn = false)(MigrationMode.IMMEDIATE)
            )
            assertEquals(MigrationBatteryArgs, useCase(torOn = true)(MigrationMode.AUTOMATIC))
            assertEquals(
                MigrationPrivacyArgs(mode = MigrationMode.AUTOMATIC),
                useCase(torOn = false)(MigrationMode.AUTOMATIC)
            )
            assertEquals(
                MigrationCustomServerTorArgs(mode = MigrationMode.AUTOMATIC),
                useCase(isCustom = true)(MigrationMode.AUTOMATIC)
            )
        }

    @Test
    fun saplingGoesStraightToReviewWhenTorIsAlreadyOn() =
        runTest {
            assertEquals(
                MigrationReviewArgs(mode = MigrationMode.IMMEDIATE, saplingAccountKeyId = key),
                useCase(torOn = true)(MigrationMode.IMMEDIATE, key)
            )
        }

    @Test
    fun saplingStillAsksAboutTorWhenItIsOff() =
        runTest {
            assertEquals(
                MigrationPrivacyArgs(mode = MigrationMode.IMMEDIATE, saplingAccountKeyId = key),
                useCase(torOn = false)(MigrationMode.IMMEDIATE, key)
            )
        }

    @Test
    fun saplingOnACustomServerShowsTheCustomServerSheetWhenGlobalTorIsOff() =
        runTest {
            assertEquals(
                MigrationCustomServerTorArgs(mode = MigrationMode.IMMEDIATE, saplingAccountKeyId = key),
                useCase(isCustom = true, torOn = false)(MigrationMode.IMMEDIATE, key)
            )
        }

    @Test
    fun immediateOnACustomServerWithGlobalTorOnGoesStraightToReview() =
        runTest {
            assertEquals(
                MigrationReviewArgs(mode = MigrationMode.IMMEDIATE),
                useCase(isCustom = true, torOn = true)(MigrationMode.IMMEDIATE)
            )
            assertEquals(
                MigrationReviewArgs(mode = MigrationMode.IMMEDIATE, saplingAccountKeyId = key),
                useCase(isCustom = true, torOn = true)(MigrationMode.IMMEDIATE, key)
            )
        }

    @Test
    fun scheduledOnACustomServerKeepsTheCustomServerSheetWithGlobalTorOn() =
        runTest {
            assertEquals(
                MigrationCustomServerTorArgs(mode = MigrationMode.AUTOMATIC),
                useCase(isCustom = true, torOn = true)(MigrationMode.AUTOMATIC)
            )
        }

    @Test
    fun saplingNeverRoutesIntoTheScheduledLane() =
        runTest {
            assertFailsWith<IllegalArgumentException> {
                useCase(torOn = true)(MigrationMode.AUTOMATIC, key)
            }
        }
}
