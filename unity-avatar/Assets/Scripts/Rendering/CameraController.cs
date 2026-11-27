using UnityEngine;

namespace HOLOCALL.AvatarEngine
{
    /// <summary>
    /// Camera controller for the avatar view.
    /// Supports orbit, zoom, and view mode switching.
    /// </summary>
    public class CameraController : MonoBehaviour
    {
        [Header("Camera Settings")]
        [SerializeField] private Camera mainCamera;
        [SerializeField] private float minDistance = 0.5f;
        [SerializeField] private float maxDistance = 5.0f;
        [SerializeField] private float rotationSpeed = 5.0f;
        [SerializeField] private float zoomSpeed = 2.0f;

        [Header("View Positions")]
        [SerializeField] private Vector3 fullBodyPosition = new Vector3(0, 0, 3);
        [SerializeField] private Vector3 halfBodyPosition = new Vector3(0, 0.5f, 1.5f);
        [SerializeField] private Vector3 headOnlyPosition = new Vector3(0, 0.8f, 0.8f);

        private Transform target;
        private float currentYaw = 0f;
        private float currentPitch = 0f;
        private float currentDistance = 2f;
        private ViewMode currentViewMode = ViewMode.HalfBody;

        // Touch/drag state
        private bool isDragging = false;
        private Vector2 lastTouchPosition;

        public void SetupForAvatar(AvatarData avatarData)
        {
            if (avatarData?.headBone != null)
            {
                target = avatarData.headBone;
            }
            else if (avatarData?.modelInstance != null)
            {
                target = avatarData.modelInstance.transform;
            }

            SetViewMode(currentViewMode);
        }

        public void SetViewMode(ViewMode mode)
        {
            currentViewMode = mode;

            switch (mode)
            {
                case ViewMode.FullBody:
                    currentDistance = fullBodyPosition.z;
                    currentPitch = 0f;
                    break;
                case ViewMode.HalfBody:
                    currentDistance = halfBodyPosition.z;
                    currentPitch = 10f;
                    break;
                case ViewMode.HeadOnly:
                    currentDistance = headOnlyPosition.z;
                    currentPitch = 0f;
                    break;
            }

            UpdateCameraPosition();
        }

        public void SetAngle(float yaw, float pitch, float distance)
        {
            currentYaw = yaw;
            currentPitch = Mathf.Clamp(pitch, -45f, 45f);
            currentDistance = Mathf.Clamp(distance, minDistance, maxDistance);

            UpdateCameraPosition();
        }

        /// <summary>
        /// Handle touch drag for camera rotation.
        /// </summary>
        public void HandleDrag(Vector2 delta)
        {
            currentYaw += delta.x * rotationSpeed;
            currentPitch -= delta.y * rotationSpeed;
            currentPitch = Mathf.Clamp(currentPitch, -45f, 45f);

            UpdateCameraPosition();
        }

        /// <summary>
        /// Handle pinch zoom.
        /// </summary>
        public void HandleZoom(float zoomDelta)
        {
            currentDistance -= zoomDelta * zoomSpeed;
            currentDistance = Mathf.Clamp(currentDistance, minDistance, maxDistance);

            UpdateCameraPosition();
        }

        private void UpdateCameraPosition()
        {
            if (target == null || mainCamera == null) return;

            float yawRad = currentYaw * Mathf.Deg2Rad;
            float pitchRad = currentPitch * Mathf.Deg2Rad;

            Vector3 offset = new Vector3(
                Mathf.Sin(yawRad) * Mathf.Cos(pitchRad) * currentDistance,
                Mathf.Sin(pitchRad) * currentDistance,
                Mathf.Cos(yawRad) * Mathf.Cos(pitchRad) * currentDistance
            );

            mainCamera.transform.position = target.position + offset;
            mainCamera.transform.LookAt(target.position + new Vector3(0, 0.2f, 0));
        }

        private void LateUpdate()
        {
            if (target != null)
            {
                UpdateCameraPosition();
            }
        }
    }
}
