package co.electriccoin.zcash.ui.common.datasource

import cash.z.ecc.android.sdk.exception.LedgerException
import cash.z.ecc.android.sdk.ledger.LedgerAccountPairing
import cash.z.ecc.android.sdk.ledger.LedgerApduTransport
import cash.z.ecc.android.sdk.ledger.LedgerBluetoothDevice
import cash.z.ecc.android.sdk.ledger.LedgerDevice
import cash.z.ecc.android.sdk.ledger.LedgerZcashApp
import cash.z.ecc.android.sdk.model.UnifiedFullViewingKey
import cash.z.ecc.android.sdk.model.Zip32AccountIndex
import co.electriccoin.zcash.spackle.Twig
import co.electriccoin.zcash.ui.common.model.LedgerPairingTimedOutException
import co.electriccoin.zcash.ui.common.model.VersionInfo
import co.electriccoin.zcash.ui.common.provider.LedgerScannerProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

interface LedgerDeviceDataSource {
    fun observeDevices(): Flow<List<LedgerBluetoothDevice>>

    /**
     * Whether a scan cannot find anything because location is off, which only matters below API 31.
     */
    fun isLocationOffForScan(): Boolean

    /**
     * Opens a link to [device], bonding with it first if the phone has not yet (the OS shows its
     * pairing prompt and the device a code), asks the device which app it runs and closes the link
     * again. Only that query reaches the device, so the Zcash app need not be open on it.
     *
     * @return whether the device reported the Zcash app running; false when it runs another app or
     *         the query failed, which leaves the connection itself a success.
     * @throws LedgerException.DeviceRefused if the device answered the query locked, which the user
     *         has to fix before anything else can reach it.
     * @throws LedgerException for any failure reaching the device.
     */
    suspend fun connect(device: LedgerBluetoothDevice): Boolean

    /**
     * Connects to [device], asks it to open the Zcash app if it is elsewhere (the user confirms on
     * the device; the link may be reopened while the device switches apps) and closes every
     * transport it opened. Returns once the Zcash app runs; a declined or failed request throws.
     *
     * @throws LedgerPairingTimedOutException if the request, the user's confirmation included,
     *         takes longer than enrollment allows, as [pair] does.
     * @throws LedgerException for any failure reaching or talking to the device.
     */
    suspend fun openZcashApp(device: LedgerBluetoothDevice)

    /**
     * Connects to [device], opens the Zcash app on it if it is elsewhere (the user confirms on the
     * device; the link may be reopened while the device switches apps), asks it to export the
     * ZIP 32 account [zip32AccountIndex] (the user approves the export on the device) and closes
     * every transport it opened. Enrollment holds no transport open: a later signing session opens
     * its own.
     *
     * The reads before the export get a short deadline and one retry over a fresh connection;
     * nothing is retried once the export was sent.
     *
     * The phone has bonded with [device] by the time this runs ([connect]), so a failed connection
     * here is a device that went away, not a failed pairing.
     *
     * @throws LedgerPairingTimedOutException if the whole pairing, the user's approval included,
     *         takes longer than enrollment allows.
     * @throws LedgerException for any failure reaching or talking to the device.
     */
    suspend fun pair(
        device: LedgerBluetoothDevice,
        zip32AccountIndex: Zip32AccountIndex
    ): LedgerAccountPairing

    /**
     * The address a Ledger shows for the account whose viewing key is [ufvk]: its Orchard receiver
     * at diversifier index 0, alone in a unified address. This is the address the user compares with
     * the device's screen. Uses no device.
     *
     * @throws LedgerException.InvalidInput if [ufvk] does not decode for the app's network.
     */
    suspend fun expectedAddress(ufvk: UnifiedFullViewingKey): String

    /**
     * The account's external transparent address at index 0, which the Ledger shows next to
     * [expectedAddress]. Uses no device.
     *
     * The device's reply carries only the unified address, so the user comparing this address with
     * the device's screen is what ties the key's transparent component to the device; for an
     * account other than account 0, nothing else does.
     *
     * @throws LedgerException.InvalidInput if [ufvk] does not decode for the app's network, or is
     *   not exactly an Orchard item and a P2PKH item, the shape the Zcash app exports.
     */
    suspend fun expectedTransparentAddress(ufvk: UnifiedFullViewingKey): String

    /**
     * Connects to [device], opens the Zcash app on it if it is elsewhere, asks it to show the
     * address of [pairing]'s account (the user compares it and approves on the device) and closes
     * every transport it opened. Returns only once the device approved an address equal to
     * [expectedAddress]; the address the device replied with is never returned, since a
     * compromised link can replace the reply but not the device's screen.
     *
     * @throws LedgerException.DeviceMismatch if the device replied with another address.
     * @throws LedgerException.UserRejected if the user rejected the address on the device.
     * @throws LedgerPairingTimedOutException if the request, the user's approval included, takes
     *         longer than enrollment allows.
     * @throws LedgerException for any other failure reaching or talking to the device.
     */
    suspend fun displayAddress(
        device: LedgerBluetoothDevice,
        pairing: LedgerAccountPairing
    )
}

class LedgerDeviceDataSourceImpl(
    private val ledgerScannerProvider: LedgerScannerProvider,
) : LedgerDeviceDataSource {
    override fun observeDevices(): Flow<List<LedgerBluetoothDevice>> = ledgerScannerProvider.devices()

    override fun isLocationOffForScan(): Boolean = ledgerScannerProvider.isLocationOffForScan()

    override suspend fun connect(device: LedgerBluetoothDevice): Boolean {
        val transport = ledgerScannerProvider.connect(device)
        return try {
            isZcashAppRunning(transport)
        } finally {
            withContext(NonCancellable) { closeQuietly(transport) }
        }
    }

    /**
     * The bond is in place once the link is up, so a query that fails only leaves the running app
     * unknown; the flow then asks the device to open the Zcash app as it would anyway. A locked
     * device is the exception: it would refuse that request too, so it is reported here.
     */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun isZcashAppRunning(transport: LedgerApduTransport): Boolean =
        try {
            LedgerZcashApp.currentApp(transport).isZcash
        } catch (e: CancellationException) {
            throw e
        } catch (e: LedgerException.DeviceRefused) {
            if (e.statusWord == LOCKED_STATUS_WORD) throw e
            Twig.info { "Ledger connect: the running app is unknown: ${e.javaClass.simpleName}" }
            false
        } catch (e: Exception) {
            Twig.info { "Ledger connect: the running app is unknown: ${e.javaClass.simpleName}" }
            false
        }

    /**
     * Every transport opened here, the first one and each reconnect while the device switches apps,
     * is closed on the way out, and the request is capped as in [pair].
     */
    override suspend fun openZcashApp(device: LedgerBluetoothDevice) {
        val opened = mutableListOf<LedgerApduTransport>()
        val reconnect: suspend () -> LedgerApduTransport = {
            ledgerScannerProvider.connect(device).also { opened += it }
        }
        try {
            withTimeout(PAIRING_TIMEOUT) {
                LedgerZcashApp.ensureZcashAppOpen(reconnect(), reconnect).also { opened += it }
            }
        } catch (e: TimeoutCancellationException) {
            Twig.warn { "Ledger open app: timed out" }
            throw LedgerPairingTimedOutException(e)
        } finally {
            withContext(NonCancellable) { opened.distinct().forEach { closeQuietly(it) } }
        }
    }

    /**
     * Every transport opened here, the first one and each reconnect, is closed on the way out; the
     * SDK leaves them all to the caller, and closing one twice is harmless.
     */
    override suspend fun pair(
        device: LedgerBluetoothDevice,
        zip32AccountIndex: Zip32AccountIndex
    ): LedgerAccountPairing {
        val opened = mutableListOf<LedgerApduTransport>()
        val reconnect: suspend () -> LedgerApduTransport = {
            ledgerScannerProvider.connect(device).also { opened += it }
        }
        return try {
            withTimeout(PAIRING_TIMEOUT) {
                val connected = reconnect()
                val appTransport = LedgerZcashApp.ensureZcashAppOpen(connected, reconnect).also { opened += it }
                LedgerDevice
                    .new(appTransport, VersionInfo.NETWORK)
                    .pairAccount(
                        zip32AccountIndex = zip32AccountIndex,
                        readTimeout = LedgerDevice.DEFAULT_PAIRING_READ_TIMEOUT,
                        reconnect = reconnect,
                    )
            }
        } catch (e: TimeoutCancellationException) {
            Twig.warn { "Ledger pairing: timed out" }
            throw LedgerPairingTimedOutException(e)
        } finally {
            withContext(NonCancellable) { opened.distinct().forEach { closeQuietly(it) } }
        }
    }

    override suspend fun expectedAddress(ufvk: UnifiedFullViewingKey): String =
        LedgerDevice.expectedUnifiedAddress(ufvk, VersionInfo.NETWORK)

    override suspend fun expectedTransparentAddress(ufvk: UnifiedFullViewingKey): String =
        LedgerDevice.expectedTransparentAddress(ufvk, VersionInfo.NETWORK)

    /**
     * Every transport opened here is closed on the way out, as in [pair]. The device shows the
     * account's external transparent address 0 next to the unified address; the SDK compares only
     * the unified address, which is the one the user is asked to check.
     */
    override suspend fun displayAddress(
        device: LedgerBluetoothDevice,
        pairing: LedgerAccountPairing
    ) {
        val opened = mutableListOf<LedgerApduTransport>()
        val reconnect: suspend () -> LedgerApduTransport = {
            ledgerScannerProvider.connect(device).also { opened += it }
        }
        try {
            withTimeout(PAIRING_TIMEOUT) {
                val connected = reconnect()
                val appTransport = LedgerZcashApp.ensureZcashAppOpen(connected, reconnect).also { opened += it }
                val ledger = LedgerDevice.new(appTransport, VersionInfo.NETWORK)
                whileTheDeviceIsBusy {
                    ledger.displayUnifiedAddress(
                        ufvk = pairing.ufvk,
                        zip32AccountIndex = pairing.binding.zip32AccountIndex,
                        transparentAddressIndex = 0,
                    )
                }
            }
        } catch (e: TimeoutCancellationException) {
            Twig.warn { "Ledger address check: timed out" }
            throw LedgerPairingTimedOutException(e)
        } finally {
            withContext(NonCancellable) { opened.distinct().forEach { closeQuietly(it) } }
        }
    }

    /**
     * A failing close must not replace the outcome of the step that opened the transport.
     */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun closeQuietly(transport: LedgerApduTransport) {
        try {
            transport.close()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Twig.warn { "Ledger enrollment: closing a transport failed: ${e.javaClass.simpleName}" }
        }
    }

    private companion object {
        /**
         * The cap on the whole pairing, and on the request to open the Zcash app, the user's
         * confirmation on the device included.
         */
        val PAIRING_TIMEOUT = 5.minutes

        /**
         * The status word a locked Ledger answers any command with.
         */
        const val LOCKED_STATUS_WORD = 0x5515
    }
}

/**
 * Runs [block] again while the device answers "command not accepted" (`0x6901`), pausing
 * [BUSY_RETRY_INTERVAL] between attempts, until the caller's timeout ends it.
 *
 * The address check opens its connection right after pairing closed its own, and the device can
 * refuse commands for several seconds while it finishes the export. The SDK's own resends for
 * that refusal give up after a few seconds, which surfaced as a locked device (MOB-3000). Nothing
 * reaches the Zcash app on a `0x6901`, so asking again is safe; every other refusal surfaces as
 * it is.
 */
private suspend fun <T> whileTheDeviceIsBusy(block: suspend () -> T): T {
    while (true) {
        try {
            return block()
        } catch (e: LedgerException.DeviceRefused) {
            if (e.statusWord != CMD_NOT_ACCEPTED_STATUS_WORD) throw e
            Twig.debug { "Ledger address check: the device is busy; asking again" }
            delay(BUSY_RETRY_INTERVAL)
        }
    }
}

/**
 * The status word the device's own system answers with while it can't take a command yet,
 * before the Zcash app sees it.
 */
private const val CMD_NOT_ACCEPTED_STATUS_WORD = 0x6901

/**
 * The pause between two address-check attempts while the device is busy.
 */
private val BUSY_RETRY_INTERVAL = 1.seconds
