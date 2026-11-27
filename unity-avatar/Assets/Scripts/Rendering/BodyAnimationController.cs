using UnityEngine;

namespace HOLOCALL.AvatarEngine
{
    /// <summary>
    /// Controls body animations including idle, breathing, and gestures.
    /// Provides natural, non-exaggerated movement.
    /// </summary>
    public class BodyAnimationController : MonoBehaviour
    {
        [Header("Animation Settings")]
        [SerializeField] private float breathingAmplitude = 0.005f;
        [SerializeField] private float breathingSpeed = 1.2f;
        [SerializeField] private float idleSwayAmount = 0.5f;
        [SerializeField] private float headMovementSpeed = 0.3f;
        [SerializeField] private float weightShiftSpeed = 0.2f;

        private Animator animator;
        private Transform spineBone;
        private Transform headBone;
        private bool isPaused = false;

        // State
        private float breathPhase = 0f;
        private float idleTimer = 0f;
        private Vector3 headLookTarget = Vector3.zero;
        private float nextHeadLookTime = 0f;

        public void Initialize()
        {
            // Find animation components
        }

        public void SetAvatar(AvatarData avatarData)
        {
            if (avatarData?.modelInstance != null)
            {
                animator = avatarData.modelInstance.GetComponent<Animator>();
                if (avatarData.bodyMesh != null)
                {
                    spineBone = avatarData.bodyMesh.transform;
                }
                headBone = avatarData.headBone;
            }
        }

        private void Update()
        {
            if (isPaused) return;
            if (spineBone == null && headBone == null) return;

            // Breathing animation
            ApplyBreathing();

            // Idle body sway
            ApplyIdleSway();

            // Subtle head movement
            ApplyHeadMovement();
        }

        private void ApplyBreathing()
        {
            breathPhase += Time.deltaTime * breathingSpeed;
            float breathOffset = Mathf.Sin(breathPhase) * breathingAmplitude;

            if (spineBone != null)
            {
                Vector3 scale = spineBone.localScale;
                scale.y = 1.0f + breathOffset;
                scale.x = 1.0f + breathOffset * 0.5f;
                spineBone.localScale = scale;
            }
        }

        private void ApplyIdleSway()
        {
            idleTimer += Time.deltaTime;

            if (spineBone != null)
            {
                float swayX = Mathf.Sin(idleTimer * weightShiftSpeed) * idleSwayAmount * Mathf.Deg2Rad;
                float swayZ = Mathf.Cos(idleTimer * weightShiftSpeed * 0.7f) * idleSwayAmount * 0.5f * Mathf.Deg2Rad;

                spineBone.localRotation = Quaternion.Euler(swayX, 0, swayZ);
            }
        }

        private void ApplyHeadMovement()
        {
            if (headBone == null) return;

            if (Time.time >= nextHeadLookTime)
            {
                // Pick a new look target
                headLookTarget = new Vector3(
                    Random.Range(-5f, 5f),
                    Random.Range(-2f, 2f),
                    0f
                ) * Mathf.Deg2Rad;

                nextHeadLookTime = Time.time + Random.Range(2f, 5f);
            }

            // Smoothly move toward target
            Vector3 currentRot = headBone.localEulerAngles;
            float targetYaw = headLookTarget.x * Mathf.Rad2Deg;
            float targetPitch = headLookTarget.y * Mathf.Rad2Deg;

            float newYaw = Mathf.LerpAngle(currentRot.y, targetYaw, Time.deltaTime * headMovementSpeed);
            float newPitch = Mathf.LerpAngle(currentRot.x, targetPitch, Time.deltaTime * headMovementSpeed);

            headBone.localEulerAngles = new Vector3(newPitch, newYaw, 0f);
        }

        public void Pause()
        {
            isPaused = true;
            if (animator != null)
            {
                animator.speed = 0f;
            }
        }

        public void Resume()
        {
            isPaused = false;
            if (animator != null)
            {
                animator.speed = 1f;
            }
        }

        /// <summary>
        /// Trigger a gesture animation.
        /// </summary>
        public void TriggerGesture(string gestureName)
        {
            if (animator != null)
            {
                animator.SetTrigger(gestureName);
            }
        }
    }
}
