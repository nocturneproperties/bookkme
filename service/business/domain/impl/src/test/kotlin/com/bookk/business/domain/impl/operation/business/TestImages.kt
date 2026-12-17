package com.bookk.business.domain.impl.operation.business

import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import javax.imageio.ImageIO

internal object TestImages {
    fun png(width: Int, height: Int, type: Int = BufferedImage.TYPE_INT_ARGB): ByteArray {
        return encode(filled(width, height, type), "png")
    }

    fun jpeg(width: Int, height: Int): ByteArray {
        return encode(filled(width, height, BufferedImage.TYPE_INT_RGB), "jpeg")
    }

    fun gif(width: Int, height: Int): ByteArray {
        return encode(filled(width, height, BufferedImage.TYPE_INT_RGB), "gif")
    }

    fun pngWithText(width: Int, height: Int, text: String): ByteArray {
        val png = png(width, height)
        val afterHeader = PNG_SIGNATURE_LENGTH + PNG_HEADER_CHUNK_LENGTH
        return png.copyOfRange(0, afterHeader) + pngChunk("tEXt", "Comment\u0000$text".encodeToByteArray()) +
            png.copyOfRange(afterHeader, png.size)
    }

    fun jpegWithExif(width: Int, height: Int, text: String): ByteArray {
        val jpeg = jpeg(width, height)
        val exif = "Exif\u0000\u0000$text".encodeToByteArray()
        val segment = byteArrayOf(0xFF.toByte(), 0xE1.toByte()) +
            ByteBuffer.allocate(2).putShort((exif.size + 2).toShort()).array() + exif
        return jpeg.copyOfRange(0, 2) + segment + jpeg.copyOfRange(2, jpeg.size)
    }

    fun decode(bytes: ByteArray): BufferedImage {
        return requireNotNull(ImageIO.read(bytes.inputStream()))
    }

    private fun filled(width: Int, height: Int, type: Int): BufferedImage {
        val image = BufferedImage(width, height, type)
        val graphics = image.createGraphics()
        graphics.color = Color(200, 40, 40, 128)
        graphics.fillRect(0, 0, width, height / 2)
        graphics.dispose()
        return image
    }

    private fun encode(image: BufferedImage, format: String): ByteArray {
        val output = ByteArrayOutputStream()
        check(ImageIO.write(image, format, output))
        return output.toByteArray()
    }

    private fun pngChunk(type: String, data: ByteArray): ByteArray {
        val typeAndData = type.encodeToByteArray() + data
        val crc = CRC32().apply { update(typeAndData) }.value.toInt()
        return ByteBuffer.allocate(4).putInt(data.size).array() + typeAndData +
            ByteBuffer.allocate(4).putInt(crc).array()
    }

    private const val PNG_SIGNATURE_LENGTH = 8
    private const val PNG_HEADER_CHUNK_LENGTH = 25
}
