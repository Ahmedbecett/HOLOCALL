package com.holocall.avatar

/**
 * Expressive full-body and head motion targets for the scanned 3D human stage.
 *
 * All angles are in degrees; gesture intensities are normalized 0..1:
 *  - [headYaw]:        + turns head right, - turns head left
 *  - [headPitch]:      + nods chin down, - raises chin slightly (thinking)
 *  - [headRoll]:       + tilts head right, - tilts head left (curious/empathetic)
 *  - [torsoPitch]:     + leans upper body forward (attentive / emphatic)
 *  - [torsoYaw]:       + turns upper torso gently right, - left
 *  - [leftArmLift]:    0 = relaxed at side, 1 = raised conversationally (avatar's left / viewer's right)
 *  - [rightArmLift]:   0 = relaxed at side, 1 = raised conversationally (avatar's right / viewer's left)
 *  - [leftElbowBend]:  0 = relaxed hanging, 1 = forearm gestured forward/upward
 *  - [rightElbowBend]: 0 = relaxed hanging, 1 = forearm gestured forward/upward
 *  - [smile]:          0..1 subtle warmth on cheeks/mouth corners
 *  - [breathRate]:     breathing speed multiplier (1.0 calm .. 1.3 active speech)
 */
data class ScanMotion(
    val headYaw: Float = 0f,
    val headPitch: Float = 0f,
    val headRoll: Float = 0f,
    val torsoPitch: Float = 0f,
    val torsoYaw: Float = 0f,
    val leftArmLift: Float = 0f,
    val rightArmLift: Float = 0f,
    val leftElbowBend: Float = 0f,
    val rightElbowBend: Float = 0f,
    val smile: Float = 0f,
    val breathRate: Float = 1f,
)
