package co.electriccoin.zcash.ui.screen.tpqmigration.help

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

/** "Moving Funds to a Post Quantum Transparent Address": what the Select Funds help button opens. */
data class TPQMigrationHelpState(
    val title: StringResource,
    val body: StringResource,
    val points: List<TPQMigrationInfoPointState>,
    val gotItButton: ButtonState,
    override val back: BackNavigation,
) : ModalBottomSheetState {
    companion object {
        val preview = create(back = BackNavigation.PredictiveBack {})

        fun create(back: BackNavigation) =
            TPQMigrationHelpState(
                title = stringRes(R.string.pqMigration_help_title),
                body = stringRes(R.string.pqMigration_help_body),
                points =
                    listOf(
                        TPQMigrationInfoPointState(
                            ImageResource.ByDrawable(TPQR.drawable.ic_pq_check_circle),
                            stringRes(R.string.pqMigration_help_point1_title),
                            stringRes(R.string.pqMigration_help_point1_text)
                        ),
                        TPQMigrationInfoPointState(
                            ImageResource.ByDrawable(TPQR.drawable.ic_pq_eye),
                            stringRes(R.string.pqMigration_help_point2_title),
                            stringRes(R.string.pqMigration_help_point2_text)
                        ),
                        TPQMigrationInfoPointState(
                            ImageResource.ByDrawable(TPQR.drawable.ic_pq_switch),
                            stringRes(R.string.pqMigration_help_point3_title),
                            stringRes(R.string.pqMigration_help_point3_text)
                        ),
                        TPQMigrationInfoPointState(
                            ImageResource.ByDrawable(TPQR.drawable.ic_pq_info_circle),
                            stringRes(R.string.pqMigration_help_point4_title),
                            stringRes(R.string.pqMigration_help_point4_text)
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
