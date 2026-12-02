package com.holocall.settings.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.common.util.Result
import com.holocall.common.util.safeApiCall
import com.holocall.design.theme.HolocallColors
import com.holocall.network.data.model.DeviceResponse
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Stage G: device/session management — list + revoke. */
@HiltViewModel
class DevicesViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
) : ViewModel() {

    data class UiState(
        val loading: Boolean = true,
        val devices: List<DeviceResponse> = emptyList(),
        val error: String? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            when (val r = safeApiCall { apiClient.getMyDevices() }) {
                is Result.Success -> _state.value = UiState(
                    loading = false,
                    devices = r.data.body().orEmpty(),
                )
                is Result.Error -> _state.value = UiState(loading = false, error = r.message ?: "Failed to load devices")
                is Result.Loading -> {}
            }
        }
    }

    fun revoke(deviceId: String) {
        viewModelScope.launch {
            safeApiCall { apiClient.removeDevice(deviceId) }
            load()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DevicesScreen(
    onBack: () -> Unit,
    viewModel: DevicesViewModel? = null,
) {
    val state by viewModel?.state?.collectAsState() ?: remember { mutableStateOf(DevicesViewModel.UiState()) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Devices & sessions", color = HolocallColors.TextPrimary) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, "Back", tint = HolocallColors.TextPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = HolocallColors.PrimaryBackground),
            )
        },
        containerColor = HolocallColors.PrimaryBackground,
    ) { pv ->
        when {
            state.loading -> Box(Modifier.fillMaxSize().padding(pv), Alignment.Center) {
                CircularProgressIndicator(color = HolocallColors.PrimaryBlue)
            }
            state.error != null -> Box(Modifier.fillMaxSize().padding(pv), Alignment.Center) {
                Text(state.error ?: "", color = HolocallColors.Error)
            }
            else -> LazyColumn(Modifier.fillMaxSize().padding(pv), contentPadding = PaddingValues(12.dp)) {
                items(state.devices, key = { it.id }) { d ->
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        colors = CardDefaults.cardColors(containerColor = HolocallColors.SurfaceCard),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (d.platform == "ANDROID") Icons.Default.Smartphone else Icons.Default.Devices,
                                contentDescription = null,
                                tint = HolocallColors.PrimaryBlue,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    d.deviceName ?: d.deviceModel ?: d.platform,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = HolocallColors.TextPrimary,
                                )
                                Text(
                                    "Last seen: ${d.lastSeenAt?.take(16)?.replace('T', ' ') ?: "—"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HolocallColors.TextSecondary,
                                )
                            }
                            TextButton(onClick = { viewModel?.revoke(d.deviceId) }) {
                                Text("Revoke", color = HolocallColors.Error)
                            }
                        }
                    }
                }
            }
        }
    }
}
