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
import com.holocall.network.data.model.BlockedUserResponse
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Stage G: blocked users — list + unblock. */
@HiltViewModel
class BlockedViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
) : ViewModel() {

    data class UiState(
        val loading: Boolean = true,
        val blocked: List<BlockedUserResponse> = emptyList(),
        val error: String? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true)
            when (val r = safeApiCall { apiClient.getBlockedUsers() }) {
                is Result.Success -> _state.value = UiState(loading = false, blocked = r.data.body().orEmpty())
                is Result.Error -> _state.value = UiState(loading = false, error = r.message ?: "Failed to load blocked users")
                is Result.Loading -> {}
            }
        }
    }

    fun unblock(userId: String) {
        viewModelScope.launch {
            safeApiCall { apiClient.unblockUser(userId) }
            load()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlockedScreen(
    onBack: () -> Unit,
    viewModel: BlockedViewModel? = null,
) {
    val state by viewModel?.state?.collectAsState() ?: remember { mutableStateOf(BlockedViewModel.UiState()) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Blocked users", color = HolocallColors.TextPrimary) },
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
            state.blocked.isEmpty() -> Box(Modifier.fillMaxSize().padding(pv), Alignment.Center) {
                Text("No blocked users", color = HolocallColors.TextSecondary)
            }
            else -> LazyColumn(Modifier.fillMaxSize().padding(pv), contentPadding = PaddingValues(12.dp)) {
                items(state.blocked, key = { it.id }) { b ->
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        colors = CardDefaults.cardColors(containerColor = HolocallColors.SurfaceCard),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Block, contentDescription = null, tint = HolocallColors.Error)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    b.user.displayName ?: b.user.username,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = HolocallColors.TextPrimary,
                                )
                            }
                            TextButton(onClick = { viewModel?.unblock(b.user.id) }) { Text("Unblock") }
                        }
                    }
                }
            }
        }
    }
}
