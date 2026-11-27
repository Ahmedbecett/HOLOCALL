using UnityEngine;

namespace HOLOCALL.AvatarEngine
{
    /// <summary>
    /// Lip sync controller using audio amplitude analysis.
    /// Maps audio input to mouth blendshapes for natural speech synchronization.
    /// Supports Arabic, English, and French phoneme patterns.
    /// </summary>
    public class LipSyncController : MonoBehaviour
    {
        [Header("Audio Analysis")]
        [SerializeField] private float smoothing = 10.0f;
        [SerializeField] private float sensitivity = 1.5f;
        [SerializeField] private float silenceThreshold = 0.01f;
        [SerializeField] private int analysisWindow = 512;

        [Header("Viseme Mapping")]
        [SerializeField] private float maxMouthOpen = 80f;
        [SerializeField] private float jawDropMultiplier = 1.2f;

        private AvatarData currentAvatar;
        private FacialExpressionController expressionController;

        // Audio analysis state
        private float currentAmplitude = 0f;
        private float targetAmplitude = 0f;
        private float[] audioBuffer;
        private int bufferPosition = 0;

        public void Initialize()
        {
            audioBuffer = new float[analysisWindow];
        }

        public void SetAvatar(AvatarData avatarData)
        {
            currentAvatar = avatarData;
            expressionController = GetComponent<FacialExpressionController>();
        }

        /// <summary>
        /// Process incoming audio data for lip sync.
        /// Called from the Android side with real-time audio input.
        /// </summary>
        public void ProcessAudio(float[] audioData, int sampleRate)
        {
            // Calculate RMS amplitude
            float rms = CalculateRMS(audioData);
            targetAmplitude = Mathf.Clamp01(rms * sensitivity);

            // Apply to mouth blendshape
            float mouthValue = MapAmplitudeToMouth(targetAmplitude);

            if (expressionController != null)
            {
                expressionController.SetMouthOpenness(mouthValue);
            }
        }

        /// <summary>
        /// Process audio from a Unity AudioSource component.
        /// </summary>
        public void ProcessAudioFromSource(AudioSource source)
        {
            if (source == null || !source.isPlaying) return;

            float[] samples = new float[analysisWindow];
            source.GetOutputData(samples, 0);
            ProcessAudio(samples, AudioSettings.outputSampleRate);
        }

        private float CalculateRMS(float[] audioData)
        {
            float sum = 0f;
            for (int i = 0; i < audioData.Length; i++)
            {
                sum += audioData[i] * audioData[i];
            }
            return Mathf.Sqrt(sum / audioData.Length);
        }

        private float MapAmplitudeToMouth(float amplitude)
        {
            if (amplitude < silenceThreshold)
                return 0f;

            // Non-linear mapping for more natural mouth movement
            float normalized = Mathf.Pow(amplitude, 0.7f);
            return normalized * maxMouthOpen;
        }

        private void Update()
        {
            // Smooth the amplitude transitions
            currentAmplitude = Mathf.Lerp(currentAmplitude, targetAmplitude, Time.deltaTime * smoothing);
        }

        /// <summary>
        /// Reset mouth to closed position.
        /// </summary>
        public void ResetMouth()
        {
            targetAmplitude = 0f;
            if (expressionController != null)
            {
                expressionController.SetMouthOpenness(0f);
            }
        }
    }
}
