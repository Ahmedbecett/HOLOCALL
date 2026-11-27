package com.holocall.avatar

/**
 * HOLOCALL Avatar Engine Interface
 *
 * This interface abstracts the 3D avatar rendering engine.
 * The actual rendering can be done via:
 * - Unity as a Library (primary approach)
 * - SceneView / 3D model viewer (fallback)
 *
 * The engine handles:
 * - Loading GLB models
 * - Rendering the avatar
 * - Lip sync with audio input
 * - Facial expressions
 * - Body animations
 * - Camera control
 */
interface AvatarEngine {

    /**
     * Initialize the engine with the given quality level.
     */
    fun initialize(qualityLevel: QualityLevel)

    /**
     * Load an avatar model from a URL or local path.
     */
    fun loadModel(modelUrl: String, callback: ModelLoadCallback)

    /**
     * Start lip sync with audio data.
     */
    fun startLipSync(audioData: ByteArray, sampleRate: Int)

    /**
     * Stop lip sync.
     */
    fun stopLipSync()

    /**
     * Set a facial expression.
     */
    fun setExpression(expression: FacialExpression, intensity: Float = 1.0f)

    /**
     * Set camera angle.
     */
    fun setCameraAngle(yaw: Float, pitch: Float, distance: Float)

    /**
     * Toggle full body / half body view.
     */
    fun setViewMode(viewMode: ViewMode)

    /**
     * Set background.
     */
    fun setBackground(backgroundType: BackgroundType, value: String? = null)

    /**
     * Pause rendering to save battery.
     */
    fun pause()

    /**
     * Resume rendering.
     */
    fun resume()

    /**
     * Release all resources.
     */
    fun destroy()
}

enum class QualityLevel {
    LOW,
    MEDIUM,
    HIGH,
}

enum class FacialExpression {
    NEUTRAL,
    HAPPY,
    SAD,
    SURPRISED,
    ANGRY,
    TALKING,
}

enum class ViewMode {
    FULL_BODY,
    HALF_BODY,
    HEAD_ONLY,
}

enum class BackgroundType {
    DEFAULT_DARK,
    GRADIENT,
    CUSTOM_COLOR,
    BLURRED,
}

interface ModelLoadCallback {
    fun onSuccess()
    fun onError(error: String)
    fun onProgress(progress: Float)
}
