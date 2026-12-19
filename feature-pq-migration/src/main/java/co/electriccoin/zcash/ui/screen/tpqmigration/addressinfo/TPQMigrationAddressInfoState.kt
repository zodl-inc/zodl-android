package co.electriccoin.zcash.ui.screen.tpqmigration.addressinfo

import co.electriccoin.zcash.ui.design.R
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.ButtonStyle
import co.electriccoin.zcash.ui.design.component.ModalBottomSheetState
import co.electriccoin.zcash.ui.design.util.BackNavigation
import co.electriccoin.zcash.ui.design.util.ImageResource
import co.electriccoin.zcash.ui.design.util.StringResource
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.screen.tpqmigration.common.TPQMigrationInfoPointState
import co.electriccoin.zcash.pqmigration.R as TPQR

/** The explainer behind the info button of the Quantum Safe card on Receive. */
data class TPQMigrationAddressInfoState(
    val title: StringResource,
    val body: StringResource,
    val points: List<TPQMigrationInfoPointState>,
    val gotItButton: ButtonState,
    override val back: BackNavigation,
) : ModalBottomSheetState {
    companion object {
        val preview = create(back = BackNavigation.PredictiveBack {})

        fun create(back: BackNavigation) =
            TPQMigrationAddressInfoState(
                title = stringRes(R.string.pqMigration_addressInfo_title),
                body = stringRes(R.string.pqMigration_addressInfo_body),
                points =
                    listOf(
                        TPQMigrationInfoPointState(
                            ImageResource.ByDrawable(TPQR.drawable.ic_pq_atom),
                            stringRes(R.string.pqMigration_addressInfo_point1_title),
                            stringRes(R.string.pqMigration_addressInfo_point1_text)
                        ),
                        TPQMigrationInfoPointState(
                            ImageResource.ByDrawable(TPQR.drawable.ic_pq_eye),
                            stringRes(R.string.pqMigration_addressInfo_point2_title),
                            stringRes(R.string.pqMigration_addressInfo_point2_text)
                        ),
                        TPQMigrationInfoPointState(
                            ImageResource.ByDrawable(TPQR.drawable.ic_pq_wallet),
                            stringRes(R.string.pqMigration_addressInfo_point3_title),
                            stringRes(R.string.pqMigration_addressInfo_point3_text)
                        ),
                        TPQMigrationInfoPointState(
                            ImageResource.ByDrawable(TPQR.drawable.ic_pq_info_circle),
                            stringRes(R.string.pqMigration_addressInfo_point4_title),
                            stringRes(R.string.pqMigration_addressInfo_point4_text)
                        ),
                    ),
                gotItButton =
                    ButtonState(
                        text = stringRes(R.string.pqMigration_help_gotIt),
                        style = ButtonStyle.PRIMARY,
                        onClick = back.onBack
                    ),
                back = back
            )
    }
}
