using UnityEngine;
using System.Collections.Generic;

namespace HOLOCALL.AvatarEngine
{
    /// <summary>
    /// Controls facial expressions using blendshapes.
    /// Supports natural, non-exaggerated expressions.
    /// </summary>
    public class FacialExpressionController : MonoBehaviour
    {
        [Header("BlendShape Indices")]
        [SerializeField] private int mouthOpenIndex = 0;
        [SerializeField] private int smileIndex = 1;
        [SerializeField] private int browRaiseIndex = 2;
        [SerializeField] private int eyeBlinkLeftIndex = 3;
        [SerializeField] private int eyeBlinkRightIndex = 4;

        [Header("Settings")]
        [SerializeField] private float expressionSmoothing = 5.0f;
        [SerializeField] private float blinkInterval = 4.0f;
        [SerializeField] private float blinkDuration = 0.15f;

        private AvatarData currentAvatar;
        private SkinnedMeshRenderer headRenderer;

        // Current expression targets
        private float targetMouthOpen = 0f;
        private float targetSmile = 0f;
        private float targetBrowRaise = 0f;

        // Blink state
        private float blinkTimer = 0f;
        private bool isBlinking = false;
        private float blinkPhase = 0f;

        public void Initialize()
        {
            // Reset all blendshapes
        }

        public void SetAvatar(AvatarData avatarData)
        {
            currentAvatar = avatarData;
            if (avatarData?.headMesh != null)
            {
                headRenderer = avatarData.headMesh;
            }
        }

        public void SetExpression(FacialExpressionType expression, float intensity = 1.0f)
        {
            intensity = Mathf.Clamp01(intensity);

            switch (expression)
            {
                case FacialExpressionType.Neutral:
                    targetMouthOpen = 0f;
                    targetSmile = 0f;
                    targetBrowRaise = 0f;
                    break;

                case FacialExpressionType.Happy:
                    targetMouthOpen = 10f * intensity;
                    targetSmile = 80f * intensity;
                    targetBrowRaise = 20f * intensity;
                    break;

                case FacialExpressionType.Sad:
                    targetMouthOpen = 0f;
                    targetSmile = -30f * intensity;
                    targetBrowRaise = -20f * intensity;
                    break;

                case FacialExpressionType.Surprised:
                    targetMouthOpen = 60f * intensity;
                    targetSmile = 0f;
                    targetBrowRaise = 70f * intensity;
                    break;

                case FacialExpressionType.Angry:
                    targetMouthOpen = 15f * intensity;
                    targetSmile = -40f * intensity;
                    targetBrowRaise = -50f * intensity;
                    break;

                case FacialExpressionType.Talking:
                    targetSmile = 10f * intensity;
                    targetBrowRaise = 5f * intensity;
                    break;
            }
        }

        /// <summary>
        /// Set mouth openness for lip sync (0-100).
        /// </summary>
        public void SetMouthOpenness(float value)
        {
            targetMouthOpen = Mathf.Clamp(value, 0f, 100f);
        }

        private void Update()
        {
            if (headRenderer == null) return;

            // Smooth transitions
            float currentMouth = headRenderer.GetBlendShapeWeight(mouthOpenIndex);
            float currentSmile = headRenderer.GetBlendShapeWeight(smileIndex);
            float currentBrow = headRenderer.GetBlendShapeWeight(browRaiseIndex);

            float newMouth = Mathf.Lerp(currentMouth, targetMouthOpen, Time.deltaTime * expressionSmoothing);
            float newSmile = Mathf.Lerp(currentSmile, targetSmile, Time.deltaTime * expressionSmoothing);
            float newBrow = Mathf.Lerp(currentBrow, targetBrowRaise, Time.deltaTime * expressionSmoothing);

            headRenderer.SetBlendShapeWeight(mouthOpenIndex, newMouth);
            headRenderer.SetBlendShapeWeight(smileIndex, newSmile);
            headRenderer.SetBlendShapeWeight(browRaiseIndex, newBrow);

            // Automatic blinking
            HandleBlinking();
        }

        private void HandleBlinking()
        {
            blinkTimer += Time.deltaTime;

            if (!isBlinking && blinkTimer >= blinkInterval)
            {
                isBlinking = true;
                blinkPhase = 0f;
                blinkTimer = 0f;
            }

            if (isBlinking)
            {
                blinkPhase += Time.deltaTime / blinkDuration;

                float blinkValue;
                if (blinkPhase < 0.5f)
                {
                    blinkValue = blinkPhase * 2f; // Close
                }
                else
                {
                    blinkValue = (1f - blinkPhase) * 2f; // Open
                }

                blinkValue = Mathf.Clamp01(blinkValue) * 100f;

                if (headRenderer != null)
                {
                    headRenderer.SetBlendShapeWeight(eyeBlinkLeftIndex, blinkValue);
                    headRenderer.SetBlendShapeWeight(eyeBlinkRightIndex, blinkValue);
                }

                if (blinkPhase >= 1f)
                {
                    isBlinking = false;
                    // Randomize next blink interval
                    blinkInterval = Random.Range(2f, 6f);
                }
            }
        }
    }
}
