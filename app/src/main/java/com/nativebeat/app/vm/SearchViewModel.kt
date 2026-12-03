package com.nativebeat.app.vm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nativebeat.app.data.MusicRepository
import com.nativebeat.app.data.Track
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchState(
    val tracks: List<Track> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
    val continuation: String? = null,
    val searched: Boolean = false,
)

class SearchViewModel : ViewModel() {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _state = MutableStateFlow(SearchState())
    val state: StateFlow<SearchState> = _state.asStateFlow()

    private var job: Job? = null

    fun onQueryChange(q: String) {
        _query.value = q
        if (q.isEmpty()) clear()
    }

    fun clear() {
        job?.cancel()
        _query.value = ""
        _state.value = SearchState()
    }

    fun submit(text: String = _query.value) {
        val q = text.trim()
        if (q.isEmpty()) return
        _query.value = q
        com.nativebeat.app.data.AppLog.i("Search", "Query: $q")
        job?.cancel()
        job = viewModelScope.launch {
            _state.value = SearchState(loading = true, searched = true)
            MusicRepository.search(q).fold(
                onSuccess = { _state.value = SearchState(tracks = it.tracks, continuation = it.continuation, searched = true) },
                onFailure = { _state.value = SearchState(error = it.message ?: "Неизвестная ошибка", searched = true) },
            )
        }
    }

    fun loadMore() {
        val s = _state.value
        val token = s.continuation ?: return
        if (s.loading || s.loadingMore) return
        job = viewModelScope.launch {
            _state.update { it.copy(loadingMore = true) }
            MusicRepository.search(_query.value, token).fold(
                onSuccess = { page ->
                    _state.update {
                        it.copy(
                            tracks = (it.tracks + page.tracks).distinctBy { t -> t.id },
                            continuation = page.continuation,
                            loadingMore = false,
                        )
                    }
                },
                onFailure = { _state.update { it.copy(loadingMore = false, continuation = null) } },
            )
        }
    }
}
