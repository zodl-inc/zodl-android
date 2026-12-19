package co.electriccoin.zcash.ui.screen.transactionnote.viewmodel

import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cash.z.ecc.sdk.ANDROID_STATE_FLOW_TIMEOUT
import co.electriccoin.zcash.ui.NavigationRouter
import co.electriccoin.zcash.ui.R
import co.electriccoin.zcash.ui.common.usecase.CreateOrUpdateTransactionNoteUseCase
import co.electriccoin.zcash.ui.common.usecase.DeleteTransactionNoteUseCase
import co.electriccoin.zcash.ui.common.usecase.GetTransactionMetadataUseCase
import co.electriccoin.zcash.ui.design.component.ButtonState
import co.electriccoin.zcash.ui.design.component.TextFieldState
import co.electriccoin.zcash.ui.design.util.BlockableBackNavigation
import co.electriccoin.zcash.ui.design.util.StringResourceColor
import co.electriccoin.zcash.ui.design.util.StyledStringStyle
import co.electriccoin.zcash.ui.design.util.stringRes
import co.electriccoin.zcash.ui.design.util.withStyle
import co.electriccoin.zcash.ui.screen.transactionnote.TransactionNote
import co.electriccoin.zcash.ui.screen.transactionnote.model.TransactionNoteState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class TransactionNoteViewModel(
    private val transactionNote: TransactionNote,
    private val navigationRouter: NavigationRouter,
    private val getTransactionNote: GetTransactionMetadataUseCase,
    private val createOrUpdateTransactionNote: CreateOrUpdateTransactionNoteUseCase,
    private val deleteTransactionNote: DeleteTransactionNoteUseCase
) : ViewModel() {
    private val blockableBack = BlockableBackNavigation(::onBack)

    private val noteText = MutableStateFlow("")
    private val foundNote = MutableStateFlow<String?>(null)
    private val runningSave = MutableStateFlow<NoteSave?>(null)
    private var saveJob: Job? = null

    val state: StateFlow<TransactionNoteState> =
        combine(noteText, foundNote, runningSave) { noteText, foundNote, runningSave ->
            createState(noteText = noteText, foundNote = foundNote, runningSave = runningSave)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(ANDROID_STATE_FLOW_TIMEOUT),
            initialValue = createState(noteText = "", foundNote = null, runningSave = null)
        )

    private fun createState(
        noteText: String,
        foundNote: String?,
        runningSave: NoteSave?
    ): TransactionNoteState {
        val noteTextNormalized = noteText.trim()
        val isNoteTextTooLong = noteText.length > MAX_NOTE_LENGTH
        return TransactionNoteState(
            back = blockableBack.blockedWhile(runningSave != null),
            title =
                if (foundNote == null) {
                    stringRes(R.string.annotation_addArticle)
                } else {
                    stringRes(R.string.annotation_edit)
                },
            note =
                TextFieldState(
                    value = stringRes(noteText),
                    error = stringRes("").takeIf { isNoteTextTooLong },
                    onValueChange = ::onNoteTextChanged
                ),
            noteCharacters =
                stringRes(R.string.transaction_note_max_length, noteText.length.toString())
                    .withStyle(
                        StyledStringStyle(
                            color = if (isNoteTextTooLong) StringResourceColor.NEGATIVE else StringResourceColor.PRIMARY
                        )
                    ),
            primaryButton =
                ButtonState(
                    text = stringRes(R.string.annotation_add),
                    onClick = ::onAddOrUpdateNoteClick,
                    isEnabled = !isNoteTextTooLong && noteTextNormalized.isNotEmpty(),
                    isLoading = runningSave == NoteSave.SAVE,
                    hapticFeedbackType = HapticFeedbackType.Confirm
                ).takeIf { foundNote == null },
            secondaryButton =
                ButtonState(
                    text = stringRes(R.string.annotation_save),
                    onClick = ::onAddOrUpdateNoteClick,
                    isEnabled = !isNoteTextTooLong && noteTextNormalized.isNotEmpty(),
                    isLoading = runningSave == NoteSave.SAVE,
                    hapticFeedbackType = HapticFeedbackType.Confirm
                ).takeIf { foundNote != null },
            negative =
                ButtonState(
                    text = stringRes(R.string.annotation_delete),
                    onClick = ::onDeleteNoteClick,
                    isLoading = runningSave == NoteSave.DELETE,
                    hapticFeedbackType = HapticFeedbackType.Confirm
                ).takeIf { foundNote != null },
            isSaving = runningSave != null,
        )
    }

    init {
        viewModelScope.launch {
            val metadata = getTransactionNote(transactionNote.txId)
            foundNote.update { metadata.note }
            noteText.update { metadata.note.orEmpty() }
        }
    }

    private fun onAddOrUpdateNoteClick() =
        runSave(NoteSave.SAVE) {
            createOrUpdateTransactionNote(txId = transactionNote.txId, note = noteText.value)
        }

    private fun onDeleteNoteClick() =
        runSave(NoteSave.DELETE) {
            deleteTransactionNote(transactionNote.txId)
        }

    /**
     * Runs one save at a time: a tap while a save is running is ignored, and the pressed button
     * shows loading until the save returns.
     */
    private fun runSave(save: NoteSave, block: suspend () -> Unit) {
        if (saveJob?.isActive == true) return
        runningSave.update { save }
        saveJob =
            viewModelScope.launch {
                try {
                    block()
                } finally {
                    runningSave.update { null }
                }
            }
    }

    private fun onNoteTextChanged(newValue: String) {
        noteText.update { newValue }
    }

    /**
     * Ignored while a save runs: the save leaves the sheet itself when it returns, so a back or a
     * dismissal now would make that second back pop the screen underneath. Every dismiss path of
     * the sheet, back, scrim tap and drag down, ends here.
     */
    private fun onBack() {
        if (runningSave.value != null) return
        navigationRouter.back()
    }
}

private const val MAX_NOTE_LENGTH = 90

/**
 * Which note button started the running save.
 */
private enum class NoteSave {
    SAVE,
    DELETE
}
