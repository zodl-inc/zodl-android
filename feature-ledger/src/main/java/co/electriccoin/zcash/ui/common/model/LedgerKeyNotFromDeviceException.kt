package co.electriccoin.zcash.ui.common.model

/**
 * The exported viewing key is not shaped as the Ledger Zcash app exports it: exactly an Orchard
 * item and a P2PKH item (MOB-3003). A real Ledger always exports that shape, so any other one was
 * changed on the way. The address check fails, as when the device shows another address, and
 * nothing is stored.
 */
class LedgerKeyNotFromDeviceException(
    cause: Throwable? = null
) : Exception("The exported viewing key is not shaped as the Ledger Zcash app exports it.", cause)
