using UnityEngine;
using System;

namespace HOLOCALL.AvatarEngine
{
    /// <summary>
    /// Applies avatar customization received from the HOLOCALL backend
    /// (Avatar.customization JSON): clothing colors, standing pose and the
    /// background scene behind the character during a call.
    ///
    /// Expected JSON shape (matches PATCH /avatars/me/customization):
    /// {
    ///   "outfit":     { "style": "FORMAL", "primaryColor": "#1E293B", "secondaryColor": "#64748B" },
    ///   "pose":       { "style": "CONFIDENT", "facingAngle": 15 },
    ///   "background": { "scene": "STUDIO", "color": "#0B1120" }
    /// }
    /// All fields are optional and applied defensively: a missing or invalid
    /// value never breaks the call rendering.
    /// </summary>
    public class CustomizationController : MonoBehaviour
    {
        [Header("Scene Backgrounds (per scene id)")]
        [SerializeField] private Color studioColor = new Color(0.043f, 0.067f, 0.125f);
        [SerializeField] private Color gradientColor = new Color(0.10f, 0.11f, 0.16f);
        [SerializeField] private Color officeColor = new Color(0.15f, 0.16f, 0.18f);
        [SerializeField] private Color outdoorColor = new Color(0.35f, 0.55f, 0.75f);
        [SerializeField] private Color nebulaColor = new Color(0.08f, 0.04f, 0.15f);
        [SerializeField] private Color sunsetColor = new Color(0.85f, 0.45f, 0.25f);

        [Header("Camera backdrop")]
        [SerializeField] private Camera backdropCamera;

        private AvatarData currentAvatar;

        /// <summary>
        /// Apply a customization payload built by the Android app.
        /// </summary>
        public void ApplyPayload(CustomizationPayload payload)
        {
            SetAvatar(currentAvatar);
            if (payload == null) return;

            if (payload.outfit != null)
            {
                ApplyOutfitColors(payload.outfit.primaryColor, payload.outfit.secondaryColor);
            }

            if (payload.pose != null)
            {
                ApplyFacingAngle(payload.pose.facingAngle);
            }

            if (payload.background != null)
            {
                ApplyBackground(payload.background.scene, payload.background.color);
            }
        }

        /// <summary>
        /// Bind the customization controller to the currently loaded avatar.
        /// Call right after AvatarEngineController finishes loading the GLB.
        /// </summary>
        public void SetAvatar(AvatarData avatarData)
        {
            currentAvatar = avatarData;
        }

        // ------------------------------------------------------------------
        // Outfit
        // ------------------------------------------------------------------

        private void ApplyOutfitColors(string primaryHex, string secondaryHex)
        {
            if (currentAvatar?.bodyMesh == null) return;

            var renderers = currentAvatar.bodyMesh.GetComponentsInChildren<Renderer>(true);
            var primary = ParseColor(primaryHex, Color.clear);
            var secondary = ParseColor(secondaryHex, Color.clear);

            foreach (var renderer in renderers)
            {
                if (renderer == null || renderer.material == null) continue;
                if (renderer.material.HasProperty("_PrimaryColor") && primary != Color.clear)
                {
                    renderer.material.SetColor("_PrimaryColor", primary);
                }
                if (renderer.material.HasProperty("_SecondaryColor") && secondary != Color.clear)
                {
                    renderer.material.SetColor("_SecondaryColor", secondary);
                }
            }
        }

        // ------------------------------------------------------------------
        // Pose
        // ------------------------------------------------------------------

        private void ApplyFacingAngle(int facingAngle)
        {
            if (currentAvatar?.modelInstance == null) return;

            float clamped = Mathf.Repeat(facingAngle, 360f);
            var t = currentAvatar.modelInstance.transform;
            Vector3 baseEuler = t.localEulerAngles;
            t.localEulerAngles = new Vector3(baseEuler.x, clamped, baseEuler.z);
        }

        // ------------------------------------------------------------------
        // Background
        // ------------------------------------------------------------------

        private void ApplyBackground(string scene, string colorHex)
        {
            Color color;
            switch (scene)
            {
                case "GRADIENT": color = gradientColor; break;
                case "OFFICE": color = officeColor; break;
                case "OUTDOOR": color = outdoorColor; break;
                case "NEBULA": color = nebulaColor; break;
                case "SUNSET": color = sunsetColor; break;
                case "STUDIO": color = studioColor; break;
                default:
                    color = ParseColor(colorHex, studioColor);
                    break;
            }

            if (backdropCamera != null)
            {
                backdropCamera.backgroundColor = color;
            }
            else if (Camera.main != null)
            {
                Camera.main.backgroundColor = color;
            }
        }

        // ------------------------------------------------------------------
        // Helpers
        // ------------------------------------------------------------------

        private static Color ParseColor(string hex, Color fallback)
        {
            if (string.IsNullOrEmpty(hex)) return fallback;
            try
            {
                string value = hex.TrimStart('#');
                if (value.Length == 6)
                {
                    float r = int.Parse(value.Substring(0, 2), System.Globalization.NumberStyles.HexNumber) / 255f;
                    float g = int.Parse(value.Substring(2, 2), System.Globalization.NumberStyles.HexNumber) / 255f;
                    float b = int.Parse(value.Substring(4, 2), System.Globalization.NumberStyles.HexNumber) / 255f;
                    return new Color(r, g, b);
                }
            }
            catch (Exception)
            {
                // fall through to fallback color
            }
            return fallback;
        }

        [Serializable]
        public class CustomizationPayload
        {
            public OutfitPayload outfit;
            public PosePayload pose;
            public BackgroundPayload background;
        }

        [Serializable]
        public class OutfitPayload
        {
            public string style;
            public string primaryColor;
            public string secondaryColor;
        }

        [Serializable]
        public class PosePayload
        {
            public string style;
            public int facingAngle;
        }

        [Serializable]
        public class BackgroundPayload
        {
            public string scene;
            public string color;
        }
    }
}
