package com.bookk.business.domain.impl.operation.business

import com.bookk.business.domain.api.business.entity.LogoFormat
import com.bookk.business.domain.api.business.entity.LogoImage
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageReader
import javax.imageio.ImageWriteParam
import javax.imageio.ImageWriter
import javax.imageio.stream.MemoryCacheImageInputStream
import javax.imageio.stream.MemoryCacheImageOutputStream

internal class UploadedLogo private constructor(
    val format: LogoFormat,
    val width: Int,
    val height: Int,
    private val bytes: ByteArray,
) {
    fun isSquare(): Boolean {
        return width == height
    }

    fun fitsIn(size: Int): Boolean {
        return width <= size && height <= size
    }

    fun reencode(): LogoImage? {
        val image = withReader(format, bytes) { it.read(0) } ?: return null
        val encoded = encode(image) ?: return null
        return LogoImage(format, encoded)
    }

    private fun encode(image: BufferedImage): ByteArray? {
        val writer = ImageIO.getImageWritersByFormatName(format.imageIoName()).asSequence().firstOrNull()
            ?: return null
        val output = ByteArrayOutputStream()
        val written = runCatching {
            MemoryCacheImageOutputStream(output).use { stream ->
                writer.output = stream
                writer.write(null, IIOImage(image, null, null), writeParam(writer))
            }
        }
        writer.dispose()
        return written.map { output.toByteArray() }.getOrNull()
    }

    private fun writeParam(writer: ImageWriter): ImageWriteParam {
        val param = writer.defaultWriteParam
        if (format == LogoFormat.JPEG) {
            param.compressionMode = ImageWriteParam.MODE_EXPLICIT
            param.compressionQuality = JPEG_QUALITY
        }
        return param
    }

    companion object {
        private const val JPEG_QUALITY = 0.9f
        private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        private val JPEG_SIGNATURE = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())

        fun read(bytes: ByteArray): UploadedLogo? {
            val format = formatOf(bytes) ?: return null
            return withReader(format, bytes) { reader ->
                UploadedLogo(format, reader.getWidth(0), reader.getHeight(0), bytes)
            }
        }

        private fun formatOf(bytes: ByteArray): LogoFormat? {
            return when {
                bytes.startsWith(PNG_SIGNATURE) -> LogoFormat.PNG
                bytes.startsWith(JPEG_SIGNATURE) -> LogoFormat.JPEG
                else -> null
            }
        }
    }
}

private fun <T> withReader(format: LogoFormat, bytes: ByteArray, block: (ImageReader) -> T): T? {
    val reader = ImageIO.getImageReadersByFormatName(format.imageIoName()).asSequence().firstOrNull() ?: return null
    val result = runCatching {
        MemoryCacheImageInputStream(bytes.inputStream()).use { stream ->
            reader.setInput(stream, true, true)
            block(reader)
        }
    }
    reader.dispose()
    return result.getOrNull()
}

private fun LogoFormat.imageIoName(): String {
    return when (this) {
        LogoFormat.PNG -> "png"
        LogoFormat.JPEG -> "jpeg"
    }
}

private fun ByteArray.startsWith(prefix: ByteArray): Boolean {
    return size >= prefix.size && prefix.indices.all { this[it] == prefix[it] }
}
