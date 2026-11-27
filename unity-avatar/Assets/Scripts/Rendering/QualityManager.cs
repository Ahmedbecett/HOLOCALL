using UnityEngine;
using UnityEngine.Rendering;
using UnityEngine.Rendering.Universal;

namespace HOLOCALL.AvatarEngine
{
    /// <summary>
    /// Manages quality levels for the avatar rendering.
    /// Automatically adjusts based on device capabilities while
    /// allowing user override.
    /// </summary>
    public class QualityManager : MonoBehaviour
    {
        [Header("Quality Settings")]
        [SerializeField] private Volume postProcessVolume;
        [SerializeField] private UniversalRenderPipelineAsset urpAsset;

        // Quality presets
        private QualityPreset[] presets;
        private QualityLevel currentQuality = QualityLevel.Medium;

        [System.Serializable]
        public class QualityPreset
        {
            public string name;
            public int shadowDistance;
            public int shadowResolution;
            public bool ssao;
            public bool bloom;
            public int renderScale; // percentage
            public int targetFPS;
        }

        public void SetQuality(QualityLevel quality)
        {
            currentQuality = quality;

            switch (quality)
            {
                case QualityLevel.Low:
                    ApplyLowQuality();
                    break;
                case QualityLevel.Medium:
                    ApplyMediumQuality();
                    break;
                case QualityLevel.High:
                    ApplyHighQuality();
                    break;
            }

            Debug.Log($"[HOLOCALL] Quality set to: {quality}");
        }

        private void ApplyLowQuality()
        {
            // Reduce render resolution
            if (urpAsset != null)
            {
                urpAsset.renderScale = 0.75f;
                urpAsset.shadowDistance = 5f;
            }

            // Disable post-processing
            if (postProcessVolume != null)
            {
                postProcessVolume.enabled = false;
            }

            // Reduce animation quality
            Application.targetFrameRate = 30;
        }

        private void ApplyMediumQuality()
        {
            if (urpAsset != null)
            {
                urpAsset.renderScale = 1.0f;
                urpAsset.shadowDistance = 10f;
            }

            if (postProcessVolume != null)
            {
                postProcessVolume.enabled = true;
            }

            Application.targetFrameRate = 45;
        }

        private void ApplyHighQuality()
        {
            if (urpAsset != null)
            {
                urpAsset.renderScale = 1.25f;
                urpAsset.shadowDistance = 15f;
            }

            if (postProcessVolume != null)
            {
                postProcessVolume.enabled = true;
            }

            Application.targetFrameRate = 60;
        }

        /// <summary>
        /// Auto-detect appropriate quality level based on device capabilities.
        /// </summary>
        public QualityLevel DetectOptimalQuality()
        {
            int systemMemory = SystemInfo.systemMemorySize;
            int graphicsMemory = SystemInfo.graphicsMemorySize;

            if (systemMemory >= 6000 && graphicsMemory >= 4000)
                return QualityLevel.High;
            else if (systemMemory >= 4000 && graphicsMemory >= 2000)
                return QualityLevel.Medium;
            else
                return QualityLevel.Low;
        }
    }
}
