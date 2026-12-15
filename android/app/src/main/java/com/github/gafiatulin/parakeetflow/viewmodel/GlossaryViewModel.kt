package com.github.gafiatulin.parakeetflow.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.gafiatulin.parakeetflow.core.glossary.EntryError
import com.github.gafiatulin.parakeetflow.core.glossary.Glossary
import com.github.gafiatulin.parakeetflow.core.glossary.GlossaryEntry
import com.github.gafiatulin.parakeetflow.core.glossary.GlossaryStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class GlossaryViewModel @Inject constructor(
    private val store: GlossaryStore
) : ViewModel() {

    val glossary: StateFlow<Glossary> = store.glossary

    init {
        viewModelScope.launch { store.load() }
    }

    /** Adds the entry, or replaces the one called [originalWrite]; [done] gets the reason it was refused, if so. */
    fun save(originalWrite: String?, entry: GlossaryEntry, done: (EntryError?) -> Unit) {
        viewModelScope.launch { done(store.saveEntry(originalWrite, entry)) }
    }

    /** Deleting a learned entry also blocks it, so the same correction is not learned again. */
    fun delete(write: String) {
        viewModelScope.launch { store.deleteEntry(write) }
    }
}
