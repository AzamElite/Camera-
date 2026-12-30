package com.example.webrtc

import androidx.camera.core.ImageProxy
import org.webrtc.JavaI420Buffer
import org.webrtc.VideoFrame
import java.nio.ByteBuffer

object YuvFrameConverter {

    /**
     * Converts CameraX ImageProxy (ImageFormat.YUV_420_888) into a WebRTC VideoFrame backed by
     * JavaI420Buffer. Caller must release the returned VideoFrame after onFrameCaptured().
     */
    fun toVideoFrame(image: ImageProxy): VideoFrame {
        val width = image.width
        val height = image.height
        val i420Buffer = JavaI420Buffer.allocate(width, height)

        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        copyPlane(
            src = yPlane.buffer,
            srcRowStride = yPlane.rowStride,
            srcPixelStride = yPlane.pixelStride,
            dst = i420Buffer.dataY,
            dstStride = i420Buffer.strideY,
            width = width,
            height = height
        )

        val chromaWidth = (width + 1) / 2
        val chromaHeight = (height + 1) / 2

        copyPlane(
            src = uPlane.buffer,
            srcRowStride = uPlane.rowStride,
            srcPixelStride = uPlane.pixelStride,
            dst = i420Buffer.dataU,
            dstStride = i420Buffer.strideU,
            width = chromaWidth,
            height = chromaHeight
        )

        copyPlane(
            src = vPlane.buffer,
            srcRowStride = vPlane.rowStride,
            srcPixelStride = vPlane.pixelStride,
            dst = i420Buffer.dataV,
            dstStride = i420Buffer.strideV,
            width = chromaWidth,
            height = chromaHeight
        )

        return VideoFrame(
            i420Buffer,
            image.imageInfo.rotationDegrees,
            image.imageInfo.timestamp
        )
    }

    private val rowScratch = ThreadLocal<ByteArray>()

    private fun copyPlane(
        src: ByteBuffer,
        srcRowStride: Int,
        srcPixelStride: Int,
        dst: ByteBuffer,
        dstStride: Int,
        width: Int,
        height: Int
    ) {
        val srcDup = src.duplicate()
        val dstDup = dst.duplicate()
        var rowBytes = rowScratch.get()
        if (rowBytes == null || rowBytes.size < width) {
            rowBytes = ByteArray(width)
            rowScratch.set(rowBytes)
        }

        val srcLimit = srcDup.limit()
        val dstLimit = dstDup.limit()
        for (row in 0 until height) {
            val srcOffset = row * srcRowStride
            val dstOffset = row * dstStride
            if (srcOffset >= srcLimit || dstOffset >= dstLimit) break
            srcDup.position(srcOffset)

            if (srcPixelStride == 1) {
                val safeCount = minOf(width, srcLimit - srcOffset, dstLimit - dstOffset)
                if (safeCount <= 0) break
                srcDup.get(rowBytes, 0, safeCount)
                dstDup.position(dstOffset)
                dstDup.put(rowBytes, 0, safeCount)
            } else {
                var colOffset = srcOffset
                var copied = 0
                for (col in 0 until width) {
                    if (colOffset >= srcLimit) break
                    rowBytes[col] = srcDup.get(colOffset)
                    colOffset += srcPixelStride
                    copied++
                }
                val safeDstCount = minOf(copied, dstLimit - dstOffset)
                if (safeDstCount > 0) {
                    dstDup.position(dstOffset)
                    dstDup.put(rowBytes, 0, safeDstCount)
                }
            }
        }
    }
}
