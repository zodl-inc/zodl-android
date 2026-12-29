package co.electriccoin.zcash.ui.design.util

import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentDataType
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.semantics.contentDataType
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics

/**
 * The hint Android defines for a field that is not eligible for autofill, the value of
 * `androidx.autofill.HintConstants.AUTOFILL_HINT_NOT_APPLICABLE`.
 */
internal val NOT_APPLICABLE_CONTENT_TYPE = ContentType("notApplicable")

/**
 * Tells password managers that a text field is not theirs to fill or save, for fields that take a
 * secret: a recovery phrase, a viewing key or a gift card link.
 *
 * Compose marks every field with a password keyboard as a password for autofill, so without this a
 * password manager offers to save what was typed. It has to come first in the modifier of the text
 * field itself: of two semantics on one element the outer one wins, and Compose adds its own last.
 */
fun Modifier.withoutAutofill(): Modifier =
    semantics {
        contentType = NOT_APPLICABLE_CONTENT_TYPE
        contentDataType = ContentDataType.None
    }
