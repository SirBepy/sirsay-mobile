package com.github.gafiatulin.parakeetflow.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.gafiatulin.parakeetflow.core.snippets.Snippet
import com.github.gafiatulin.parakeetflow.core.snippets.SnippetError
import com.github.gafiatulin.parakeetflow.core.snippets.SnippetSet
import com.github.gafiatulin.parakeetflow.core.snippets.SnippetStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SnippetsViewModel @Inject constructor(
    private val store: SnippetStore
) : ViewModel() {

    val snippets: StateFlow<SnippetSet> = store.snippets

    init {
        viewModelScope.launch { store.load() }
    }

    /** Adds the snippet, or replaces the one called [originalTrigger]; [done] gets the reason it was refused, if so. */
    fun save(originalTrigger: String?, snippet: Snippet, done: (SnippetError?) -> Unit) {
        viewModelScope.launch { done(store.save(originalTrigger, snippet)) }
    }

    fun delete(trigger: String) {
        viewModelScope.launch { store.delete(trigger) }
    }
}
