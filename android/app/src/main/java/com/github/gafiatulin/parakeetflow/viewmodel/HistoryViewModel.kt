package com.github.gafiatulin.parakeetflow.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.gafiatulin.parakeetflow.core.glossary.GlossaryStore
import com.github.gafiatulin.parakeetflow.core.glossary.LearnedWord
import com.github.gafiatulin.parakeetflow.core.model.TranscriptionRecord
import com.github.gafiatulin.parakeetflow.history.HistoryRepository
import com.github.gafiatulin.parakeetflow.insertion.FixInPlace
import com.github.gafiatulin.parakeetflow.service.ServiceBridge
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val historyRepository: HistoryRepository,
    private val glossaryStore: GlossaryStore,
    private val fixInPlace: FixInPlace,
    private val serviceBridge: ServiceBridge
) : ViewModel() {
    val records: StateFlow<List<TranscriptionRecord>> = historyRepository.records

    init {
        viewModelScope.launch { historyRepository.load() }
    }

    fun delete(id: String) {
        viewModelScope.launch { historyRepository.delete(id) }
    }

    /**
     * Saves the user's correction of [record]'s text. Each 1 to 3 word span that changed is
     * learned into the glossary on the spot; [onLearned] hears what, for the Undo.
     */
    fun edit(record: TranscriptionRecord, text: String, onLearned: (List<LearnedWord>) -> Unit) {
        val corrected = text.trim()
        if (corrected.isEmpty() || corrected == record.cleanedText) return
        viewModelScope.launch {
            historyRepository.edit(record.id, corrected) ?: return@launch
            val learned = glossaryStore.learnFromEdit(record.cleanedText, corrected)
            if (learned.isNotEmpty()) onLearned(learned)
        }
    }

    /** The entry whose text the card's Fix took out of the field it was dictated into. */
    val takenOut: StateFlow<String?> = fixInPlace.takenOut

    /**
     * Puts [corrected] (or with null the text as it was) back into the field the card's Fix took
     * it from. False when nothing was taken out, so the app stays where it is.
     */
    fun finishFix(id: String, corrected: String?): Boolean = fixInPlace.finish(id, corrected)

    /** Tells the bubble the Fix dialog is open, so the bubble hides instead of covering the dialog's Save. */
    fun setFixDialogOpen(open: Boolean) = serviceBridge.updateFixDialogOpen(open)

    fun undoLearned(learned: List<LearnedWord>) {
        viewModelScope.launch { glossaryStore.undoLearned(learned) }
    }

    fun clearHistory() {
        viewModelScope.launch { historyRepository.clear() }
    }
}
