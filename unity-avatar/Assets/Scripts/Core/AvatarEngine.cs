using UnityEngine;
using System;

namespace HOLOCALL.AvatarEngine
{
    /// <summary>
    /// Main avatar engine controller.
    /// Manages loading, rendering, and interaction with 3D digital human avatars.
    /// </summary>
    public class AvatarEngineController : MonoBehaviour
    {
        [Header("References")]
        [SerializeField] private ModelLoader modelLoader;
        [SerializeField] private LipSyncController lipSync;
        [SerializeField] private FacialExpressionController facialExpressions;
        [SerializeField] private BodyAnimationController bodyAnimation;
        [SerializeField] private CameraController cameraController;
        [SerializeField] private QualityManager qualityManager;
        [SerializeField] private CustomizationController customization;

        [Header("Settings")]
        [SerializeField] private QualityLevel defaultQuality = QualityLevel.Medium;
        [SerializeField] private bool autoLoadLastAvatar = true;

        // Events
        public event Action OnAvatarLoaded;
        public event Action<string> OnAvatarLoadFailed;
        public event Action<float> OnLoadProgress;

        private AvatarData currentAvatar;
        private bool isInitialized = false;

        /// <summary>
        /// Initialize the avatar engine with the specified quality level.
        /// </summary>
        public void Initialize(QualityLevel quality = QualityLevel.Medium)
        {
            if (isInitialized) return;

            qualityManager.SetQuality(quality);
            modelLoader.Initialize();
            lipSync.Initialize();
            facialExpressions.Initialize();
            bodyAnimation.Initialize();

            isInitialized = true;
            Debug.Log("[HOLOCALL] Avatar Engine initialized");
        }

        /// <summary>
        /// Load an avatar model from a URL.
        /// </summary>
        public void LoadAvatar(string modelUrl, Action onSuccess, Action<string> onError)
        {
            if (!isInitialized)
            {
                onError?.Invoke("Engine not initialized");
                return;
            }

            modelLoader.LoadModel(modelUrl,
                onLoadProgress: (progress) => OnLoadProgress?.Invoke(progress),
                onSuccess: (avatarData) =>
                {
                    currentAvatar = avatarData;
                    SetupAvatar(avatarData);
                    OnAvatarLoaded?.Invoke();
                    onSuccess?.Invoke();
                },
                onError: (error) =>
                {
                    OnAvatarLoadFailed?.Invoke(error);
                    onError?.Invoke(error);
                }
            );
        }

        private void SetupAvatar(AvatarData avatarData)
        {
            facialExpressions.SetAvatar(avatarData);
            bodyAnimation.SetAvatar(avatarData);
            lipSync.SetAvatar(avatarData);
            cameraController.SetupForAvatar(avatarData);
            if (customization != null)
            {
                customization.SetAvatar(avatarData);
            }
        }

        /// <summary>
        /// Apply the peer's customization JSON (Avatar.customization from the
        /// backend): outfit colors, standing pose, background scene.
        /// Invalid or missing fields are ignored — never breaks the call.
        /// </summary>
        public void ApplyCustomization(string customizationJson)
        {
            if (customization == null || currentAvatar == null) return;

            try
            {
                var payload = JsonUtility.FromJson<CustomizationController.CustomizationPayload>(customizationJson);
                customization.ApplyPayload(payload);
            }
            catch (Exception e)
            {
                Debug.LogWarning($"[HOLOCALL] Customization apply failed (defaults kept): {e.Message}");
            }
        }

        /// <summary>
        /// Process audio data for lip sync.
        /// </summary>
        public void ProcessAudio(float[] audioData, int sampleRate)
        {
            if (currentAvatar == null) return;
            lipSync.ProcessAudio(audioData, sampleRate);
        }

        /// <summary>
        /// Set a facial expression.
        /// </summary>
        public void SetExpression(FacialExpressionType expression, float intensity = 1.0f)
        {
            facialExpressions.SetExpression(expression, intensity);
        }

        /// <summary>
        /// Set camera view mode.
        /// </summary>
        public void SetViewMode(ViewMode mode)
        {
            cameraController.SetViewMode(mode);
        }

        /// <summary>
        /// Update camera angles.
        /// </summary>
        public void SetCameraAngle(float yaw, float pitch, float distance)
        {
            cameraController.SetAngle(yaw, pitch, distance);
        }

        /// <summary>
        /// Set quality level.
        /// </summary>
        public void SetQuality(QualityLevel quality)
        {
            qualityManager.SetQuality(quality);
        }

        /// <summary>
        /// Pause rendering to save resources.
        /// </summary>
        public void PauseRendering()
        {
            bodyAnimation.Pause();
            enabled = false;
        }

        /// <summary>
        /// Resume rendering.
        /// </summary>
        public void ResumeRendering()
        {
            enabled = true;
            bodyAnimation.Resume();
        }

        /// <summary>
        /// Clean up all resources.
        /// </summary>
        public void DestroyAvatar()
        {
            if (currentAvatar != null)
            {
                modelLoader.UnloadModel(currentAvatar);
                currentAvatar = null;
            }
        }

        private void OnDestroy()
        {
            DestroyAvatar();
        }
    }

    // Data structures
    public enum QualityLevel { Low, Medium, High }
    public enum ViewMode { FullBody, HalfBody, HeadOnly }
    public enum FacialExpressionType { Neutral, Happy, Sad, Surprised, Angry, Talking }

    public class AvatarData
    {
        public GameObject modelInstance;
        public SkinnedMeshRenderer headMesh;
        public SkinnedMeshRenderer bodyMesh;
        public Transform headBone;
        public BlendShapeData blendShapes;
    }

    public class BlendShapeData
    {
        public int mouthOpen;
        public int smile;
        public int browRaise;
        public int eyeBlinkLeft;
        public int eyeBlinkRight;
        public int eyeLookLeft;
        public int eyeLookRight;
    }
}
