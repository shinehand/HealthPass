package com.healthpass.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.healthpass.app.data.HealthConnectManager
import com.healthpass.app.model.HealthSnapshot
import kotlinx.coroutines.launch
import java.time.LocalDate

sealed class UiState {
    object Idle : UiState()
    object Loading : UiState()
    data class Success(val snapshot: HealthSnapshot) : UiState()
    data class Error(val message: String) : UiState()
    object PermissionRequired : UiState()
    object HealthConnectNotInstalled : UiState()
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val healthManager = HealthConnectManager(application)

    private val _uiState = MutableLiveData<UiState>(UiState.Idle)
    val uiState: LiveData<UiState> = _uiState

    private val _snapshot = MutableLiveData<HealthSnapshot?>()
    val snapshot: LiveData<HealthSnapshot?> = _snapshot

    fun checkAndLoadHealth(date: LocalDate = LocalDate.now()) {
        if (!healthManager.isAvailable()) {
            _uiState.value = UiState.HealthConnectNotInstalled
            return
        }
        viewModelScope.launch {
            if (!healthManager.hasForegroundPermissions()) {
                _uiState.value = UiState.PermissionRequired
                return@launch
            }
            _uiState.value = UiState.Loading
            try {
                val data = healthManager.readDailySnapshot(date)
                _snapshot.value = data
                _uiState.value = UiState.Success(data)
            } catch (e: Exception) {
                _uiState.value = UiState.Error(e.message ?: "데이터 조회 실패")
            }
        }
    }

    fun getPermissions() = healthManager.getPermissions()
}
