/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.videogen

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.view.Surface
import com.example.imagegen.ImageGenAspectRatio
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max

/**
 * Hardware/Surface-backed H.264 MP4 encoder that stitches AI-generated keyframes with smooth
 * Ken Burns camera motion and cross-dissolve transitions into a standard playable MP4 video.
 */
@Singleton
class VideoMp4Encoder @Inject constructor() {

    fun dimensionsForAspectRatio(aspectRatio: ImageGenAspectRatio): Pair<Int, Int> = when (aspectRatio) {
        ImageGenAspectRatio.LANDSCAPE_16_9 -> 960 to 544
        ImageGenAspectRatio.PORTRAIT_9_16 -> 544 to 960
        ImageGenAspectRatio.CLASSIC_4_3 -> 800 to 608
        ImageGenAspectRatio.SQUARE_1_1 -> 720 to 720
    }

    /**
     * Computes scene index, normalized scene progress [0, 1], and cross-fade blend toward next scene.
     */
    internal fun computeFrameBlendState(
        frameIndex: Int,
        totalFrames: Int,
        sceneCount: Int
    ): SceneBlendState {
        require(totalFrames > 0) { "totalFrames must be positive" }
        require(sceneCount > 0) { "sceneCount must be positive" }
        if (sceneCount == 1) {
            val t = frameIndex.toFloat() / max(1, totalFrames - 1).toFloat()
            return SceneBlendState(
                currentScene = 0,
                nextScene = 0,
                sceneProgress = t.coerceIn(0f, 1f),
                transitionAlpha = 0f
            )
        }
        val framesPerScene = totalFrames.toFloat() / sceneCount.toFloat()
        val rawSceneFloat = frameIndex.toFloat() / framesPerScene
        val currentScene = rawSceneFloat.toInt().coerceIn(0, sceneCount - 1)
        val localProgress = (rawSceneFloat - currentScene).coerceIn(0f, 1f)
        val nextScene = (currentScene + 1).coerceAtMost(sceneCount - 1)
        val fadeStart = 0.78f
        val transitionAlpha = if (currentScene < sceneCount - 1 && localProgress >= fadeStart) {
            smoothStep(((localProgress - fadeStart) / (1f - fadeStart)).coerceIn(0f, 1f))
        } else {
            0f
        }
        return SceneBlendState(
            currentScene = currentScene,
            nextScene = nextScene,
            sceneProgress = localProgress,
            transitionAlpha = transitionAlpha
        )
    }

    internal fun encodeKeyframesToMp4(
        keyframes: List<Bitmap>,
        outputFile: File,
        aspectRatio: ImageGenAspectRatio,
        durationSeconds: Int = DEFAULT_DURATION_SECONDS,
        fps: Int = DEFAULT_FPS,
        onProgress: (Float) -> Unit = {}
    ): File {
        require(keyframes.isNotEmpty()) { "At least one keyframe bitmap is required." }
        outputFile.parentFile?.mkdirs()
        if (outputFile.exists()) outputFile.delete()

        val primaryDims = dimensionsForAspectRatio(aspectRatio)
        val candidateConfigs = listOf(
            Triple(primaryDims.first, primaryDims.second, BITRATE_BPS),
            Triple(
                ((primaryDims.first * 2) / 3 / 16).coerceAtLeast(20) * 16,
                ((primaryDims.second * 2) / 3 / 16).coerceAtLeast(20) * 16,
                1_200_000
            )
        ).distinct()

        var lastCodecError: Throwable? = null
        for ((idx, cfg) in candidateConfigs.withIndex()) {
            val (width, height, bitrateBps) = cfg
            if (outputFile.exists()) outputFile.delete()
            val attempt = runCatching {
                encodeInternal(
                    keyframes = keyframes,
                    outputFile = outputFile,
                    width = width,
                    height = height,
                    bitrateBps = bitrateBps,
                    durationSeconds = durationSeconds,
                    fps = fps,
                    onProgress = onProgress
                )
            }
            if (attempt.isSuccess) {
                return attempt.getOrThrow()
            }
            lastCodecError = attempt.exceptionOrNull()
            if (idx == candidateConfigs.lastIndex) {
                throw (lastCodecError ?: IllegalStateException("MP4 encoding failed."))
            }
        }
        return outputFile
    }

    private fun encodeInternal(
        keyframes: List<Bitmap>,
        outputFile: File,
        width: Int,
        height: Int,
        bitrateBps: Int,
        durationSeconds: Int,
        fps: Int,
        onProgress: (Float) -> Unit
    ): File {
        val totalFrames = (durationSeconds * fps).coerceAtLeast(fps * 2)
        val frameDurationUs = 1_000_000L / fps.toLong()

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
            )
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        var inputSurface: Surface? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var trackIndex = -1
        var nextPtsUs = 0L

        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = codec.createInputSurface()
            codec.start()

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val bufferInfo = MediaCodec.BufferInfo()
            val drawPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            val vignettePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    width / 2f,
                    height / 2f,
                    max(width, height) * 0.72f,
                    intArrayOf(Color.TRANSPARENT, Color.argb(46, 0, 0, 0)),
                    floatArrayOf(0.55f, 1f),
                    Shader.TileMode.CLAMP
                )
            }

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) {
                    codec.signalEndOfInputStream()
                }
                while (true) {
                    val outputIndex = codec.dequeueOutputBuffer(bufferInfo, DRAIN_TIMEOUT_US)
                    when {
                        outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream) break
                        }
                        outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (muxerStarted) {
                                throw IllegalStateException("Encoder output format changed twice.")
                            }
                            val activeMuxer = checkNotNull(muxer) { "MediaMuxer not initialized." }
                            trackIndex = activeMuxer.addTrack(codec.outputFormat)
                            activeMuxer.start()
                            muxerStarted = true
                        }
                        outputIndex >= 0 -> {
                            val encodedData = codec.getOutputBuffer(outputIndex)
                                ?: throw IllegalStateException("Encoder returned null output buffer.")
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                                bufferInfo.size = 0
                            }
                            if (bufferInfo.size > 0 && muxerStarted) {
                                encodedData.position(bufferInfo.offset)
                                encodedData.limit(bufferInfo.offset + bufferInfo.size)
                                bufferInfo.presentationTimeUs = nextPtsUs
                                nextPtsUs += frameDurationUs
                                checkNotNull(muxer) { "MediaMuxer not initialized." }
                                    .writeSampleData(trackIndex, encodedData, bufferInfo)
                            }
                            codec.releaseOutputBuffer(outputIndex, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                break
                            }
                        }
                    }
                }
            }

            for (frameIdx in 0 until totalFrames) {
                val blend = computeFrameBlendState(frameIdx, totalFrames, keyframes.size)
                val canvas = lockSurfaceCanvas(inputSurface)
                try {
                    canvas.drawColor(Color.BLACK)
                    drawPaint.alpha = 255
                    drawSceneFrame(
                        canvas = canvas,
                        bitmap = keyframes[blend.currentScene],
                        width = width,
                        height = height,
                        sceneIndex = blend.currentScene,
                        progress = blend.sceneProgress,
                        paint = drawPaint
                    )
                    if (blend.transitionAlpha > 0.01f && blend.nextScene != blend.currentScene) {
                        drawPaint.alpha = (blend.transitionAlpha * 255f).toInt().coerceIn(0, 255)
                        drawSceneFrame(
                            canvas = canvas,
                            bitmap = keyframes[blend.nextScene],
                            width = width,
                            height = height,
                            sceneIndex = blend.nextScene,
                            progress = 0f,
                            paint = drawPaint
                        )
                    }
                    canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), vignettePaint)
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }

                drainEncoder(endOfStream = false)
                if (frameIdx % 12 == 0) {
                    onProgress(frameIdx.toFloat() / totalFrames.toFloat())
                }
            }

            drainEncoder(endOfStream = true)
            onProgress(1f)
            return outputFile
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { inputSurface?.release() }
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
        }
    }

    private fun lockSurfaceCanvas(surface: Surface): Canvas {
        return try {
            surface.lockHardwareCanvas()
        } catch (_: Throwable) {
            surface.lockCanvas(null)
        }
    }

    private fun drawSceneFrame(
        canvas: Canvas,
        bitmap: Bitmap,
        width: Int,
        height: Int,
        sceneIndex: Int,
        progress: Float,
        paint: Paint
    ) {
        val bw = bitmap.width.toFloat().coerceAtLeast(1f)
        val bh = bitmap.height.toFloat().coerceAtLeast(1f)
        val baseScale = max(width.toFloat() / bw, height.toFloat() / bh)
        val eased = smoothStep(progress)

        // Alternate subtle cinematic Ken Burns motions per scene
        val (zoom, panXFrac, panYFrac) = when (sceneIndex % 4) {
            0 -> Triple(1.04f + eased * 0.14f, -0.02f + eased * 0.04f, 0f)
            1 -> Triple(1.16f - eased * 0.10f, 0.03f - eased * 0.06f, -0.015f + eased * 0.03f)
            2 -> Triple(1.05f + eased * 0.12f, 0f, 0.025f - eased * 0.05f)
            else -> Triple(1.15f - eased * 0.11f, -0.025f + eased * 0.05f, 0.01f - eased * 0.02f)
        }

        val scale = baseScale * zoom
        val scaledW = bw * scale
        val scaledH = bh * scale
        val dx = (width - scaledW) / 2f + (panXFrac * width)
        val dy = (height - scaledH) / 2f + (panYFrac * height)

        val matrix = Matrix().apply {
            postScale(scale, scale)
            postTranslate(dx, dy)
        }
        canvas.drawBitmap(bitmap, matrix, paint)
    }

    private fun smoothStep(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return (0.5f - 0.5f * cos(t * PI)).toFloat()
    }

    data class SceneBlendState(
        val currentScene: Int,
        val nextScene: Int,
        val sceneProgress: Float,
        val transitionAlpha: Float
    )

    companion object {
        const val DEFAULT_FPS = 24
        const val DEFAULT_DURATION_SECONDS = 6
        private const val BITRATE_BPS = 2_200_000
        private const val DRAIN_TIMEOUT_US = 10_000L
    }
}
