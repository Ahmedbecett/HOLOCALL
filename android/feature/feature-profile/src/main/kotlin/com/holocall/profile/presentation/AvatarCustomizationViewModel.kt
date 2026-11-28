package com.holocall.profile.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.holocall.network.data.model.AvatarAppearance
import com.holocall.network.data.model.AvatarBackground
import com.holocall.network.data.model.AvatarCustomization
import com.holocall.network.data.model.AvatarOutfit
import com.holocall.network.data.model.AvatarPose
import com.holocall.network.data.remote.HolocallApiClient
import com.holocall.network.data.model.UpdateAvatarCustomizationRequest
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/**
 * Selecting clothing, appearance, standing pose and background for the
 * user's 3D avatar. Values persist on the backend (Avatar.customization)
 * and are read by the peer's app when rendering the avatar during calls.
 */
@HiltViewModel
class AvatarCustomizationViewModel @Inject constructor(
    private val apiClient: HolocallApiClient,
) : ViewModel() {

    private val _state = MutableStateFlow<AvatarCustomizationState>(AvatarCustomizationState.Loading)
    val state: StateFlow<AvatarCustomizationState> = _state.asStateFlow()

    private val _outfit = MutableStateFlow(AvatarOutfit())
    val outfit: StateFlow<AvatarOutfit> = _outfit.asStateFlow()

    private val _appearance = MutableStateFlow(AvatarAppearance())
    val appearance: StateFlow<AvatarAppearance> = _appearance.asStateFlow()

    private val _pose = MutableStateFlow(AvatarPose())
    val pose: StateFlow<AvatarPose> = _pose.asStateFlow()

    private val _background = MutableStateFlow(AvatarBackground())
    val background: StateFlow<AvatarBackground> = _background.asStateFlow()

    init {
        loadCurrent()
    }

    fun loadCurrent() {
        _state.value = AvatarCustomizationState.Loading
        viewModelScope.launch {
            try {
                val response = apiClient.getMyAvatar()
                if (response.isSuccessful) {
                    response.body()?.customization?.let { apply(it) }
                    _state.value = AvatarCustomizationState.Ready
                } else if (response.code() == 404) {
                    // No avatar yet — customization still allowed (applies once created)
                    _state.value = AvatarCustomizationState.Ready
                } else {
                    _state.value = AvatarCustomizationState.Error("Failed to load avatar (${response.code()})")
                }
            } catch (t: Throwable) {
                Timber.w(t, "loadCurrent failed")
                _state.value = AvatarCustomizationState.Error("Network error while loading avatar")
            }
        }
    }

    // ---- Outfit ----
    fun setOutfitStyle(style: String) {
        _outfit.value = _outfit.value.copy(style = style)
        save()
    }

    fun setOutfitShoes(shoes: String) {
        _outfit.value = _outfit.value.copy(shoes = shoes)
        save()
    }

    fun setOutfitAccessory(accessory: String) {
        _outfit.value = _outfit.value.copy(accessory = accessory)
        save()
    }

    // ---- Appearance ----
    fun setHairStyle(hairStyle: String) {
        _appearance.value = _appearance.value.copy(hairStyle = hairStyle)
        save()
    }

    fun setBodyBuild(bodyBuild: String) {
        _appearance.value = _appearance.value.copy(bodyBuild = bodyBuild)
        save()
    }

    // ---- Pose ----
    fun setPoseStyle(style: String) {
        _pose.value = _pose.value.copy(style = style)
        save()
    }

    fun setFacingAngle(angle: Int) {
        _pose.value = _pose.value.copy(facingAngle = angle)
        save()
    }

    // ---- Background ----
    fun setScene(scene: String) {
        _background.value = _background.value.copy(scene = scene)
        save()
    }

    private fun apply(customization: AvatarCustomization) {
        customization.outfit?.let { _outfit.value = it }
        customization.appearance?.let { _appearance.value = it }
        customization.pose?.let { _pose.value = it }
        customization.background?.let { _background.value = it }
    }

    private fun save() {
        viewModelScope.launch {
            try {
                val response = apiClient.updateAvatarCustomization(
                    UpdateAvatarCustomizationRequest(
                        outfit = _outfit.value,
                        appearance = _appearance.value,
                        pose = _pose.value,
                        background = _background.value,
                    ),
                )
                if (response.isSuccessful) {
                    _state.value = AvatarCustomizationState.Ready
                } else {
                    Timber.w("Customization save failed: ${response.code()}")
                    _state.value = AvatarCustomizationState.Error("Failed to save customization (${response.code()})")
                }
            } catch (t: Throwable) {
                Timber.w(t, "Customization save failed")
                _state.value = AvatarCustomizationState.Error("Network error while saving")
            }
        }
    }
}

sealed class AvatarCustomizationState {
    data object Loading : AvatarCustomizationState()
    data object Ready : AvatarCustomizationState()
    data class Error(val message: String) : AvatarCustomizationState()
}
