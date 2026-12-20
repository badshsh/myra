package com.example.history

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.UiState
import com.example.core.toFriendlyMessage
import com.example.data.repository.FirestoreRepository
import com.example.data.repository.GuestLocalChatRepository
import com.example.domain.model.AppSettings
import com.example.domain.model.Conversation
import com.google.firebase.firestore.FirebaseFirestoreException
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val firestoreRepository: FirestoreRepository,
    private val guestLocalChatRepository: GuestLocalChatRepository
) : ViewModel() {

    private val _userId = MutableStateFlow<String?>(null)
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _actionError = MutableStateFlow<String?>(null)
    val actionError: StateFlow<String?> = _actionError.asStateFlow()

    val conversationsState: StateFlow<UiState<List<Conversation>>> = _userId
        .flatMapLatest { uid ->
            when {
                uid.isNullOrBlank() -> flowOf(UiState.Success(emptyList()))
                uid == AppSettings.GUEST_UID -> guestLocalChatRepository.observeConversations()
                    .combine(_searchQuery) { list, query ->
                        val q = query.trim()
                        if (q.isEmpty()) list
                        else list.filter {
                            it.title.contains(q, ignoreCase = true) ||
                                it.modelName.contains(q, ignoreCase = true)
                        }
                    }
                    .map<List<Conversation>, UiState<List<Conversation>>> { UiState.Success(it) }
                else -> firestoreRepository.observeConversations(uid)
                    .combine(_searchQuery) { list, query ->
                        val q = query.trim()
                        if (q.isEmpty()) list
                        else list.filter {
                            it.title.contains(q, ignoreCase = true) ||
                                it.modelName.contains(q, ignoreCase = true)
                        }
                    }
                    .map<List<Conversation>, UiState<List<Conversation>>> { UiState.Success(it) }
                    .catch { error ->
                        val firestoreError = generateSequence(error) { it.cause }
                            .filterIsInstance<FirebaseFirestoreException>()
                            .firstOrNull()
                        if (firestoreError == null && error is CancellationException) throw error
                        val rootError = firestoreError ?: error
                        Log.w(TAG, "Error observing history", rootError)
                        emit(UiState.Error(rootError.toFriendlyMessage("Failed to load history.")))
                    }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = UiState.Loading
        )

    fun bindUser(userId: String) {
        if (_userId.value != userId) {
            _userId.value = userId
        }
    }

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
    }

    fun renameConversation(conversationId: String, newTitle: String) {
        val uid = _userId.value ?: return
        viewModelScope.launch {
            if (uid == AppSettings.GUEST_UID) {
                guestLocalChatRepository.renameConversation(conversationId, newTitle)
                _actionError.value = null
            } else {
                firestoreRepository.renameConversation(uid, conversationId, newTitle).fold(
                    onSuccess = { _actionError.value = null },
                    onFailure = { err ->
                        _actionError.value = err.toFriendlyMessage("Could not rename conversation.")
                    }
                )
            }
        }
    }

    fun deleteConversation(conversationId: String) {
        val uid = _userId.value ?: return
        viewModelScope.launch {
            if (uid == AppSettings.GUEST_UID) {
                guestLocalChatRepository.deleteConversation(conversationId)
                _actionError.value = null
            } else {
                firestoreRepository.deleteConversation(uid, conversationId).fold(
                    onSuccess = { _actionError.value = null },
                    onFailure = { err ->
                        _actionError.value = err.toFriendlyMessage("Could not delete conversation.")
                    }
                )
            }
        }
    }

    private companion object {
        const val TAG = "HistoryViewModel"
    }
}
