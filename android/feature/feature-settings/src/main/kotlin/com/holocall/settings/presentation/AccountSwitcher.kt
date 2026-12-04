package com.holocall.settings.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.common.util.Result
import com.holocall.common.util.safeApiCall
import com.holocall.design.theme.HolocallColors
import com.holocall.network.data.local.AccountStore
import com.holocall.network.data.local.TokenManager
import com.holocall.network.data.model.RefreshTokenRequest
import com.holocall.network.data.remote.HolocallApiClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Account switching (Messenger/Facebook behaviour), implemented against the
 * real auth API: a switch exchanges the stored refresh token for a new pair
 * via POST /auth/refresh and then restarts the session.
 */
@HiltViewModel
class AccountSwitcherViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
    private val accountStore: AccountStore,
    private val tokenManager: TokenManager,
) : ViewModel() {

    data class UiState(
        val loading: Boolean = true,
        val accounts: List<AccountStore.StoredAccount> = emptyList(),
        val activeUserId: String? = null,
        val busyUserId: String? = null,
        val error: String? = null,
        /** Emitted after a successful switch: the UI restarts the session. */
        val switched: Boolean = false,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, error = null)
            // Record who is signed in right now, so the list always shows the
            // device's current account even on a fresh install of this feature.
            runCatching {
                val me = apiClient.getMe()
                if (me.isSuccessful) {
                    val body = me.body() ?: return@runCatching
                    val refresh = tokenManager.getRefreshToken() ?: return@runCatching
                    accountStore.upsert(
                        AccountStore.StoredAccount(
                            userId = body.id,
                            label = body.displayName?.takeIf { it.isNotBlank() } ?: "@${body.username}",
                            handle = "@${body.username}",
                            refreshToken = refresh,
                        ),
                    )
                    accountStore.setActive(body.id)
                }
            }
            val accounts = accountStore.accounts()
            _state.value = UiState(
                loading = false,
                accounts = accounts,
                activeUserId = accountStore.activeId(),
            )
        }
    }

    fun switchTo(account: AccountStore.StoredAccount) {
        if (_state.value.busyUserId != null) return
        viewModelScope.launch {
            _state.value = _state.value.copy(busyUserId = account.userId, error = null)
            when (val result = safeApiCall { apiClient.refreshToken(RefreshTokenRequest(account.refreshToken)) }) {
                is Result.Success -> {
                    val tokens = result.data.body()
                    if (tokens == null) {
                        _state.value = _state.value.copy(
                            busyUserId = null,
                            error = "انتهت جلسة هذا الحساب. سجّل الدخول من جديد.",
                        )
                        return@launch
                    }
                    tokenManager.saveTokens(tokens.accessToken, tokens.refreshToken)
                    accountStore.upsert(account.copy(refreshToken = tokens.refreshToken))
                    accountStore.setActive(account.userId)
                    _state.value = _state.value.copy(busyUserId = null, switched = true)
                }
                is Result.Error -> _state.value = _state.value.copy(
                    busyUserId = null,
                    error = "تعذّر التبديل الآن. تحقق من الشبكة وحاول مجددًا.",
                )
                is Result.Loading -> Unit
            }
        }
    }

    fun remove(account: AccountStore.StoredAccount) {
        if (account.userId == _state.value.activeUserId) {
            _state.value = _state.value.copy(error = "لا يمكن حذف الحساب المستخدم الآن. سجّل الخروج منه أولًا.")
            return
        }
        viewModelScope.launch {
            accountStore.remove(account.userId)
            refresh()
        }
    }
}

/**
 * Bottom sheet listing the accounts kept on this device, with the current one
 * marked. "إضافة حساب" keeps the existing sessions and opens the sign-in flow.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSwitcherSheet(
    viewModel: AccountSwitcherViewModel,
    onDismiss: () -> Unit,
    onAddAccount: () -> Unit,
    onSwitched: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(state.switched) {
        if (state.switched) onSwitched()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HolocallColors.SurfaceDark,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "الحسابات على هذا الجهاز",
                color = HolocallColors.TextPrimary,
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                "بدّل بين الحسابات دون إعادة كتابة كلمة المرور.",
                color = HolocallColors.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )

            if (state.loading) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("جارٍ التحميل…", color = HolocallColors.TextSecondary)
                }
            }

            state.accounts.forEach { account ->
                AccountRow(
                    account = account,
                    isActive = account.userId == state.activeUserId,
                    busy = state.busyUserId == account.userId,
                    onSelect = { viewModel.switchTo(account) },
                    onRemove = { viewModel.remove(account) },
                )
            }

            state.error?.let { message ->
                Text(message, color = HolocallColors.Error, style = MaterialTheme.typography.bodySmall)
            }

            HorizontalDivider(color = HolocallColors.SurfaceCard)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .clickable { onAddAccount() }
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Add, contentDescription = null, tint = HolocallColors.PrimaryBlue)
                Spacer(Modifier.width(12.dp))
                Text("إضافة حساب آخر", color = HolocallColors.PrimaryBlue, fontWeight = FontWeight.Medium)
            }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                Text("إغلاق", color = HolocallColors.TextSecondary)
            }
        }
    }
}

@Composable
private fun AccountRow(
    account: AccountStore.StoredAccount,
    isActive: Boolean,
    busy: Boolean,
    onSelect: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
            .clickable(enabled = !isActive && !busy) { onSelect() }
            .padding(vertical = 10.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(HolocallColors.PrimaryBlue.copy(alpha = 0.20f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                account.label.trimStart('@').take(1).uppercase(),
                color = HolocallColors.PrimaryBlue,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(account.label, color = HolocallColors.TextPrimary, fontWeight = FontWeight.Medium)
            if (account.handle.isNotBlank() && account.handle != account.label) {
                Text(account.handle, color = HolocallColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
            }
        }
        when {
            busy -> CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            isActive -> Icon(Icons.Default.Check, contentDescription = "Current account", tint = HolocallColors.Success)
        }
        if (!isActive && !busy) {
            IconButton(onClick = onRemove) {
                Icon(Icons.Default.Delete, contentDescription = "Remove account", tint = HolocallColors.TextSecondary)
            }
        }
    }
}
