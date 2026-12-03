package com.nativebeat.app.vm

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nativebeat.app.data.MusicRepository
import com.nativebeat.app.data.Shelf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class HomeState(
    val loading: Boolean = true,
    val shelves: List<Shelf> = emptyList(),
    val error: String? = null,
)

class HomeViewModel : ViewModel() {
    private val _state = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.value = HomeState(loading = true)
        viewModelScope.launch {
            MusicRepository.home().fold(
                onSuccess = { _state.value = HomeState(loading = false, shelves = it) },
                onFailure = { _state.value = HomeState(loading = false, error = it.message ?: "Неизвестная ошибка") },
            )
        }
    }
}
