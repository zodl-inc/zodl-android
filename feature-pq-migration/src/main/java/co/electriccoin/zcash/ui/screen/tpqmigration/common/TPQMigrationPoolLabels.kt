package co.electriccoin.zcash.ui.screen.tpqmigration.common

import cash.z.ecc.android.sdk.model.TransactionPool
import co.electriccoin.zcash.ui.design.R
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes

/** The name of a pool as the PQ screens show it. */
internal fun TransactionPool.label(): StringResource =
    when (this) {
        TransactionPool.ORCHARD -> stringRes(R.string.balance_breakdown_pool_orchard)
        TransactionPool.SAPLING -> stringRes(R.string.balance_breakdown_pool_sapling)
        TransactionPool.IRONWOOD -> stringRes(R.string.balance_breakdown_pool_ironwood)
        TransactionPool.TRANSPARENT -> stringRes(R.string.pqMigration_selectFunds_transparent)
        TransactionPool.TPQ -> stringRes(R.string.pqMigration_selectFunds_quantumSafeAddress)
    }
