package com.example.helpers

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pixar-Grade Living 3D Plush Companion Renderer:
 * - Renders high-resolution, tightly-cropped 3D plush characters at full grand scale (no tiny shrunk look).
 * - ALWAYS alive: even when music is paused, gently breathes, tilts its head, blinks with adorable curved
 *   eyelashes, and subtly wiggles its paws like a real living cartoon companion.
 * - When music plays, tapped, dragged, or tilted: erupts into energetic full-body Pixar squash-and-stretch
 *   hops, lively arm waves, stomping leg kicks, rhythmic head bob, rosy cheek glow, floating beat sparkles,
 *   and a cute playful tongue peek!
 * - Zero recompositions per frame: reads MascotLiveMotionState strictly inside the Canvas draw phase.
 */
@Composable
internal fun RealPlush3DAnimatedMascot(
    breed: CompanionBreed,
    parts: ArticulatedMascotParts? = null,
    animTick: Float = 0f,
    walkStridePhase: Float = 0f,
    isMusicPlaying: Boolean = false,
    isActivelyWalking: Boolean = false,
    happyJumpTicks: Int = 0,
    landingSquashTicks: Int = 0,
    danceMode: MascotDanceMode = MascotDanceMode.AUTO_MIX,
    customFurColor: Color? = null,
    isLiftedInAir: Boolean = false,
    danceTransition: Float = if (isMusicPlaying || happyJumpTicks > 0) 1f else 0f,
    liveMotion: MascotLiveMotionState? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var loadedParts by remember(breed.drawableResId, parts) {
        mutableStateOf(parts ?: MascotTransparentBitmapCache.getCachedArticulatedMascot(breed))
    }
    LaunchedEffect(breed.drawableResId, parts) {
        if (parts != null) {
            loadedParts = parts
        } else if (loadedParts == null) {
            loadedParts = MascotTransparentBitmapCache.getOrLoadArticulatedMascot(context, breed)
        }
    }

    val faceRig = remember(breed.drawableResId) { getFaceRigForBreed(breed) }
    val tintFilter = remember(customFurColor) {
        customFurColor?.let { ColorFilter.tint(it, BlendMode.Modulate) }
    }
    val tonguePath = remember { Path() }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 4f || h <= 4f) return@Canvas
        val activeParts = loadedParts ?: return@Canvas

        // Read VSync motion state exclusively in Draw Phase -> 0 recompositions/sec!
        val t = liveMotion?.animTick ?: animTick
        val activeWalkStride = liveMotion?.walkStridePhase ?: walkStridePhase
        val activeWalking = liveMotion?.isActivelyWalking ?: isActivelyWalking
        val activeHappyJump = liveMotion?.happyJumpTicks ?: happyJumpTicks
        val activeLandingSquash = liveMotion?.landingSquashTicks ?: landingSquashTicks
        val activeLifted = liveMotion?.isLiftedInAir ?: isLiftedInAir
        val activeDanceTransition = liveMotion?.danceTransition ?: danceTransition
        val activeTonguePop = liveMotion?.tonguePopTicks ?: 0
        val activeUpsideDownOrFalling = liveMotion?.isUpsideDownOrFalling ?: false
        val activeVelX = liveMotion?.velX ?: 0f
        val activeVelY = liveMotion?.velY ?: 0f

        val activeStyle = if (danceMode == MascotDanceMode.AUTO_MIX) {
            when (((t / 5.5f).toInt()) % 6) {
                0 -> MascotDanceMode.TRAMPOLINE_ACROBAT
                1 -> MascotDanceMode.BHANGRA_GROOVE
                2 -> MascotDanceMode.DJ_BOUNCE
                3 -> MascotDanceMode.SPIN_3D
                4 -> MascotDanceMode.HEART_DISCO
                else -> MascotDanceMode.ZERO_G_FLOAT
            }
        } else {
            danceMode
        }

        // Smooth dance intensity (0f = living idle breathing/blinking/swaying, 1f = full cartoon dance!)
        val rawDanceWeight = if (activeHappyJump > 0) {
            max(activeDanceTransition, 0.95f).coerceIn(0f, 1f)
        } else {
            activeDanceTransition.coerceIn(0f, 1f)
        }
        val headGrooveW = (rawDanceWeight / 0.35f).coerceIn(0f, 1f)
        val armGrooveW = ((rawDanceWeight - 0.08f) / 0.45f).coerceIn(0f, 1f)
        val legDanceW = ((rawDanceWeight - 0.14f) / 0.60f).coerceIn(0f, 1f)
        val isDancingActive = rawDanceWeight > 0.01f

        val extraLandingSquash = if (activeLandingSquash > 0) sin(activeLandingSquash * 0.48f) * 0.19f else 0f
        val isPhysicsActive = activeLifted || activeUpsideDownOrFalling || abs(activeVelX) > 1.2f || abs(activeVelY) > 1.2f || activeTonguePop > 0

        // Grand, crisp aspect-preserving scale filling the box cleanly
        val bmpW = activeParts.fullCutoutBmp.width.coerceAtLeast(1).toFloat()
        val bmpH = activeParts.fullCutoutBmp.height.coerceAtLeast(1).toFloat()
        val scaleFit = min(w / bmpW, h / bmpH) * 0.94f
        val dstW = bmpW * scaleFit
        val dstH = bmpH * scaleFit
        val baseLeft = (w - dstW) * 0.5f
        val baseTop = (h - dstH) * 0.54f
        val dstSizeInt = IntSize(dstW.roundToInt().coerceAtLeast(1), dstH.roundToInt().coerceAtLeast(1))
        val dstOffsetInt = IntOffset(baseLeft.roundToInt(), baseTop.roundToInt())

        // Soft glowing beat floor shadow + joyful aura when actively dancing
        if (isDancingActive && !activeLifted && !activeUpsideDownOrFalling) {
            val beatPulse = (0.5f + 0.5f * sin(t * 6.4f)) * rawDanceWeight
            val floorCenter = Offset(baseLeft + dstW * 0.5f, baseTop + dstH * 0.95f)
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(
                        breed.headphoneAccent.copy(alpha = 0.30f * beatPulse),
                        Color.Transparent
                    ),
                    center = floorCenter,
                    radius = dstW * 0.46f
                ),
                topLeft = Offset(floorCenter.x - dstW * 0.42f, floorCenter.y - dstH * 0.09f),
                size = Size(dstW * 0.84f, dstH * 0.18f)
            )
        }

        // Energetic Pixar squash-and-stretch hop + lively idle breathing!
        val jumpSpeed = when {
            !isDancingActive -> 1.8f
            activeStyle == MascotDanceMode.TRAMPOLINE_ACROBAT -> 4.6f
            activeStyle == MascotDanceMode.BHANGRA_GROOVE -> 4.2f
            else -> 3.9f
        }
        val jumpCycle = t * jumpSpeed
        val normPhase = ((jumpCycle / 6.2831855f) % 1f + 1f) % 1f

        val airborneFactor: Float
        val crouchFactor: Float
        if (activeLifted || activeUpsideDownOrFalling) {
            airborneFactor = 1.0f
            crouchFactor = 0f
        } else if (!isDancingActive) {
            airborneFactor = 0f
            crouchFactor = 0f
        } else if (normPhase in 0.22f..0.86f) {
            val airU = (normPhase - 0.22f) / 0.64f
            airborneFactor = (sin(airU * 3.1415927f) * legDanceW).coerceIn(0f, 1f)
            crouchFactor = 0f
        } else {
            airborneFactor = 0f
            val groundU = if (normPhase < 0.22f) (normPhase + 0.14f) / 0.36f else (normPhase - 0.86f) / 0.36f
            crouchFactor = (sin(groundU * 3.1415927f) * legDanceW).coerceIn(0f, 1f)
        }

        val totalCrouch = (crouchFactor + extraLandingSquash).coerceIn(0f, 1.0f)
        val stuntBoost = if (activeHappyJump > 0) 1.24f else 1.0f
        val idleFloatY = if (!isDancingActive && !isPhysicsActive) sin(t * 2.1f) * dstH * 0.012f else 0f
        val hopY = when {
            activeLifted || activeUpsideDownOrFalling -> -dstH * 0.035f
            isDancingActive -> (-airborneFactor * dstH * 0.120f * stuntBoost + totalCrouch * dstH * 0.030f) * legDanceW
            else -> idleFloatY
        }
        val idleSwayX = if (!isDancingActive && !isPhysicsActive) sin(t * 1.4f) * dstW * 0.012f else 0f
        val bodySwayX = if (activeLifted) 0f else if (isDancingActive) sin(t * 3.2f) * dstW * 0.042f * legDanceW else idleSwayX
        val bodyTiltDeg = when {
            activeUpsideDownOrFalling -> sin(t * 11f) * 11f
            isDancingActive && activeStyle == MascotDanceMode.BHANGRA_GROOVE -> sin(t * 4.2f) * 10.5f * armGrooveW
            isDancingActive && activeStyle == MascotDanceMode.ZERO_G_FLOAT -> sin(t * 2.8f) * 9.0f * headGrooveW
            isDancingActive -> sin(t * 3.5f) * 7.5f * legDanceW
            else -> sin(t * 1.5f) * 2.6f // cute gentle alive idle sway!
        }

        val idleBreath = sin(t * 2.3f) * 0.024f
        val squashX = (1.0f - airborneFactor * 0.075f + totalCrouch * 0.125f) + (if (!isDancingActive) idleBreath else 0f)
        val stretchY = (1.0f + airborneFactor * 0.085f - totalCrouch * 0.110f) - (if (!isDancingActive) idleBreath * 0.85f else 0f)
        val torsoBreathScale = 1.0f + sin(t * (if (isDancingActive) 4.8f else 2.3f)) * (if (isDancingActive) 0.034f * headGrooveW else 0.022f)

        // Independent lively limb kinematics for all 6 real plush layers
        val legWave = if (activeLifted || activeUpsideDownOrFalling) {
            sin(t * 14.5f)
        } else if (activeWalking) {
            sin(activeWalkStride * 1.8f)
        } else {
            sin(t * 6.0f)
        }
        val leftLegDeg = when {
            activeLifted || activeUpsideDownOrFalling -> legWave * 28f
            isDancingActive -> legWave * 23f * legDanceW
            else -> sin(t * 1.9f) * 2.4f
        }
        val rightLegDeg = when {
            activeLifted || activeUpsideDownOrFalling -> -legWave * 28f
            isDancingActive -> -legWave * 23f * legDanceW
            else -> -sin(t * 1.9f) * 2.4f
        }
        val leftLegLiftY = when {
            activeLifted || activeUpsideDownOrFalling -> -max(0f, -legWave) * dstH * 0.042f
            isDancingActive -> -max(0f, -legWave) * dstH * 0.044f * legDanceW
            else -> 0f
        }
        val rightLegLiftY = when {
            activeLifted || activeUpsideDownOrFalling -> -max(0f, legWave) * dstH * 0.042f
            isDancingActive -> -max(0f, legWave) * dstH * 0.044f * legDanceW
            else -> 0f
        }

        val armWave = if (activeLifted || activeUpsideDownOrFalling) {
            sin(t * 15.5f)
        } else if (isDancingActive) {
            sin(t * 5.2f)
        } else {
            sin(t * 2.1f)
        }
        val cheerLiftDeg = if (airborneFactor > 0.20f || activeHappyJump > 0) 22f * armGrooveW else 0f
        val leftArmDeg = when {
            activeLifted || activeUpsideDownOrFalling -> (-armWave * 38f) + 18f
            isDancingActive -> (-armWave * 28f * armGrooveW) + cheerLiftDeg
            else -> -armWave * 5.5f // cute alive paw wiggle while idle!
        }
        val rightArmDeg = when {
            activeLifted || activeUpsideDownOrFalling -> (armWave * 38f) - 18f
            isDancingActive -> (armWave * 28f * armGrooveW) - cheerLiftDeg
            else -> armWave * 5.5f
        }

        val headBobDeg = when {
            activeUpsideDownOrFalling -> sin(t * 12f) * 13f
            isDancingActive && activeStyle == MascotDanceMode.DJ_BOUNCE -> sin(t * 5.6f) * 12.5f * headGrooveW
            isDancingActive -> sin(t * 4.2f) * 10.5f * headGrooveW
            else -> sin(t * 1.6f) * 4.8f // adorable curious head tilt even when paused!
        }
        val headBounceY = if (isDancingActive) {
            sin(t * 5.6f) * dstH * 0.022f * headGrooveW
        } else {
            sin(t * 2.3f) * dstH * 0.008f
        }

        val feetPivot = Offset(baseLeft + dstW * 0.5f, baseTop + dstH * 0.90f)
        val leftHipPivot = Offset(baseLeft + dstW * 0.37f, baseTop + dstH * 0.72f)
        val rightHipPivot = Offset(baseLeft + dstW * 0.63f, baseTop + dstH * 0.72f)
        val leftShoulderPivot = Offset(baseLeft + dstW * 0.30f, baseTop + dstH * 0.50f)
        val rightShoulderPivot = Offset(baseLeft + dstW * 0.70f, baseTop + dstH * 0.50f)
        val neckPivot = Offset(baseLeft + dstW * 0.50f, baseTop + dstH * 0.47f)

        withTransform({
            translate(left = bodySwayX, top = hopY)
            rotate(degrees = bodyTiltDeg, pivot = feetPivot)
            scale(scaleX = squashX, scaleY = stretchY, pivot = feetPivot)
        }) {
            // Layer 1: Left & Right Real Fluffy Plush Legs
            withTransform({
                translate(top = leftLegLiftY)
                rotate(degrees = leftLegDeg, pivot = leftHipPivot)
            }) {
                drawImage(
                    image = activeParts.leftFootLayerBmp,
                    dstOffset = dstOffsetInt,
                    dstSize = dstSizeInt,
                    colorFilter = tintFilter,
                    filterQuality = FilterQuality.Medium
                )
            }
            withTransform({
                translate(top = rightLegLiftY)
                rotate(degrees = rightLegDeg, pivot = rightHipPivot)
            }) {
                drawImage(
                    image = activeParts.rightFootLayerBmp,
                    dstOffset = dstOffsetInt,
                    dstSize = dstSizeInt,
                    colorFilter = tintFilter,
                    filterQuality = FilterQuality.Medium
                )
            }

            // Layer 2: Real Plush Torso with soft alive breathing pulse
            withTransform({
                scale(
                    scaleX = torsoBreathScale,
                    scaleY = 2f - torsoBreathScale,
                    pivot = Offset(baseLeft + dstW * 0.5f, baseTop + dstH * 0.62f)
                )
            }) {
                drawImage(
                    image = activeParts.torsoOnlyLayerBmp,
                    dstOffset = dstOffsetInt,
                    dstSize = dstSizeInt,
                    colorFilter = tintFilter,
                    filterQuality = FilterQuality.Medium
                )
            }

            // Layer 3: Left & Right Real Fluffy Plush Arms & Paws
            withTransform({
                rotate(degrees = leftArmDeg, pivot = leftShoulderPivot)
            }) {
                drawImage(
                    image = activeParts.leftArmLayerBmp,
                    dstOffset = dstOffsetInt,
                    dstSize = dstSizeInt,
                    colorFilter = tintFilter,
                    filterQuality = FilterQuality.Medium
                )
            }
            withTransform({
                rotate(degrees = rightArmDeg, pivot = rightShoulderPivot)
            }) {
                drawImage(
                    image = activeParts.rightArmLayerBmp,
                    dstOffset = dstOffsetInt,
                    dstSize = dstSizeInt,
                    colorFilter = tintFilter,
                    filterQuality = FilterQuality.Medium
                )
            }

            // Layer 4: Real Plush Head & Headphones with rhythmic bob, adorable natural blink & tongue peek
            withTransform({
                translate(top = headBounceY)
                rotate(degrees = headBobDeg, pivot = neckPivot)
            }) {
                drawImage(
                    image = activeParts.headLayerBmp,
                    dstOffset = dstOffsetInt,
                    dstSize = dstSizeInt,
                    colorFilter = tintFilter,
                    filterQuality = FilterQuality.Medium
                )

                // Soft natural fur-tinted blink with adorable curved Pixar smiling eyelash arcs
                val blinkPhase = ((t * 0.34f) % 1f + 1f) % 1f
                val blinkClose = if (blinkPhase > 0.91f) {
                    sin(((blinkPhase - 0.91f) / 0.09f) * 3.1415927f).coerceIn(0f, 1f)
                } else 0f
                if (blinkClose > 0.14f) {
                    val eyeR = dstW * faceRig.eyeRadiusRatio
                    val lidColor = (customFurColor ?: breed.primaryFur).copy(alpha = 0.95f * blinkClose)
                    val lashColor = Color(0xFF3E2723).copy(alpha = 0.82f * blinkClose)
                    val lashStroke = Stroke(width = (dstW * 0.012f).coerceAtLeast(1.5f), cap = StrokeCap.Round)
                    val lEye = Offset(baseLeft + dstW * faceRig.leftEyeX, baseTop + dstH * faceRig.leftEyeY)
                    val rEye = Offset(baseLeft + dstW * faceRig.rightEyeX, baseTop + dstH * faceRig.rightEyeY)
                    drawOval(
                        color = lidColor,
                        topLeft = Offset(lEye.x - eyeR * 1.06f, lEye.y - eyeR * 1.02f),
                        size = Size(eyeR * 2.12f, eyeR * 2.02f * blinkClose)
                    )
                    drawOval(
                        color = lidColor,
                        topLeft = Offset(rEye.x - eyeR * 1.06f, rEye.y - eyeR * 1.02f),
                        size = Size(eyeR * 2.12f, eyeR * 2.02f * blinkClose)
                    )
                    if (blinkClose > 0.50f) {
                        val arcTop = lEye.y - eyeR * 0.28f
                        drawArc(
                            color = lashColor,
                            startAngle = 205f,
                            sweepAngle = 130f,
                            useCenter = false,
                            topLeft = Offset(lEye.x - eyeR * 0.85f, arcTop),
                            size = Size(eyeR * 1.70f, eyeR * 1.15f),
                            style = lashStroke
                        )
                        drawArc(
                            color = lashColor,
                            startAngle = 205f,
                            sweepAngle = 130f,
                            useCenter = false,
                            topLeft = Offset(rEye.x - eyeR * 0.85f, arcTop),
                            size = Size(eyeR * 1.70f, eyeR * 1.15f),
                            style = lashStroke
                        )
                    }
                }

                // Joyful rosy cheek glow pulse during upbeat jumps & happy taps
                if (airborneFactor > 0.25f || activeHappyJump > 0) {
                    val blushAlpha = (0.24f * max(airborneFactor, if (activeHappyJump > 0) 0.90f else 0f)).coerceIn(0f, 0.28f)
                    val blushR = dstW * 0.068f
                    drawCircle(
                        color = Color(0xFFFF6E9C).copy(alpha = blushAlpha),
                        radius = blushR,
                        center = Offset(baseLeft + dstW * faceRig.leftCheekX, baseTop + dstH * faceRig.cheekY)
                    )
                    drawCircle(
                        color = Color(0xFFFF6E9C).copy(alpha = blushAlpha),
                        radius = blushR,
                        center = Offset(baseLeft + dstW * faceRig.rightCheekX, baseTop + dstH * faceRig.cheekY)
                    )
                }

                // Cute glossy pink tongue peek on tap, drag, upside-down flip, or joyful peak beat jump!
                val showCuteTongue = activeTonguePop > 0 || activeUpsideDownOrFalling || activeLifted || (activeHappyJump > 3) || (isDancingActive && airborneFactor > 0.78f)
                if (showCuteTongue) {
                    val tongueStrength = when {
                        activeUpsideDownOrFalling -> 1.0f
                        activeTonguePop > 0 -> (activeTonguePop / 20f).coerceIn(0.55f, 1.0f)
                        activeHappyJump > 3 -> 0.88f
                        else -> 0.75f
                    }
                    val mouthPos = Offset(baseLeft + dstW * faceRig.mouthX, baseTop + dstH * faceRig.mouthY)
                    val tongueW = dstW * 0.092f
                    val tongueH = dstH * 0.068f * tongueStrength
                    val wagX = sin(t * 14f) * dstW * 0.018f
                    tonguePath.reset()
                    tonguePath.moveTo(mouthPos.x - tongueW * 0.48f, mouthPos.y)
                    tonguePath.cubicTo(
                        mouthPos.x - tongueW * 0.56f + wagX * 0.4f, mouthPos.y + tongueH * 0.80f,
                        mouthPos.x - tongueW * 0.20f + wagX, mouthPos.y + tongueH,
                        mouthPos.x + wagX, mouthPos.y + tongueH
                    )
                    tonguePath.cubicTo(
                        mouthPos.x + tongueW * 0.20f + wagX, mouthPos.y + tongueH,
                        mouthPos.x + tongueW * 0.56f + wagX * 0.4f, mouthPos.y + tongueH * 0.80f,
                        mouthPos.x + tongueW * 0.48f, mouthPos.y
                    )
                    tonguePath.close()
                    drawPath(
                        path = tonguePath,
                        brush = Brush.verticalGradient(
                            colors = listOf(Color(0xFFFF80AB), Color(0xFFF06292), Color(0xFFD81B60)),
                            startY = mouthPos.y,
                            endY = mouthPos.y + tongueH
                        )
                    )
                    drawLine(
                        color = Color(0xFFAD1457).copy(alpha = 0.45f),
                        start = Offset(mouthPos.x, mouthPos.y + tongueH * 0.14f),
                        end = Offset(mouthPos.x + wagX * 0.65f, mouthPos.y + tongueH * 0.72f),
                        strokeWidth = (dstW * 0.009f).coerceAtLeast(1.1f),
                        cap = StrokeCap.Round
                    )
                }
            }
        }

        // Joyful floating beat sparkles orbiting near headphones ONLY when dancing or happy-jumping!
        if (isDancingActive || activeHappyJump > 0) {
            val sparkleIntensity = max(rawDanceWeight, if (activeHappyJump > 0) 0.9f else 0f)
            val notePhase1 = ((t * 0.55f) % 1f + 1f) % 1f
            val notePhase2 = (((t * 0.55f) + 0.5f) % 1f + 1f) % 1f
            val alpha1 = sin(notePhase1 * 3.1415927f) * 0.85f * sparkleIntensity
            val alpha2 = sin(notePhase2 * 3.1415927f) * 0.85f * sparkleIntensity
            val rDot = (dstW * 0.026f).coerceAtLeast(2.4f)
            val p1 = Offset(
                baseLeft + dstW * (0.14f + sin(t * 2.4f) * 0.04f),
                baseTop + dstH * (0.28f - notePhase1 * 0.22f)
            )
            val p2 = Offset(
                baseLeft + dstW * (0.86f + cos(t * 2.1f) * 0.04f),
                baseTop + dstH * (0.26f - notePhase2 * 0.22f)
            )
            drawCircle(color = breed.headphoneAccent.copy(alpha = alpha1), radius = rDot, center = p1)
            drawCircle(color = Color(0xFFFFD54F).copy(alpha = alpha2), radius = rDot * 0.9f, center = p2)
        }
    }
}
