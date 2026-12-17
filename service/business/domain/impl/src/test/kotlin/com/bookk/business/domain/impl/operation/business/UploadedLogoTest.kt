package com.bookk.business.domain.impl.operation.business

import com.bookk.business.domain.api.business.entity.LogoFormat
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal class UploadedLogoTest {

    @Test
    fun `should read the format and size of a PNG`() = runUnitTest {
        given()
        val bytes = TestImages.png(width = 128, height = 64)

        whenn()
        val logo = UploadedLogo.read(bytes)

        then()
        assertEquals(LogoFormat.PNG, logo?.format)
        assertEquals(128, logo?.width)
        assertEquals(64, logo?.height)
    }

    @Test
    fun `should read the format and size of a JPEG`() = runUnitTest {
        given()
        val bytes = TestImages.jpeg(width = 100, height = 100)

        whenn()
        val logo = UploadedLogo.read(bytes)

        then()
        assertEquals(LogoFormat.JPEG, logo?.format)
        assertEquals(100, logo?.width)
        assertEquals(100, logo?.height)
    }

    @Test
    fun `should not read a GIF`() = runUnitTest {
        given()
        val bytes = TestImages.gif(width = 64, height = 64)

        whenn()
        val logo = UploadedLogo.read(bytes)

        then()
        assertNull(logo)
    }

    @Test
    fun `should not read bytes that are no image`() = runUnitTest {
        given()
        val bytes = "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".encodeToByteArray()

        whenn()
        val logo = UploadedLogo.read(bytes)

        then()
        assertNull(logo)
    }

    @Test
    fun `should not read an empty upload`() = runUnitTest {
        given()
        val bytes = ByteArray(0)

        whenn()
        val logo = UploadedLogo.read(bytes)

        then()
        assertNull(logo)
    }

    @Test
    fun `should not read a PNG cut off inside its header`() = runUnitTest {
        given()
        val bytes = TestImages.png(width = 64, height = 64).copyOfRange(0, 12)

        whenn()
        val logo = UploadedLogo.read(bytes)

        then()
        assertNull(logo)
    }

    @Test
    fun `should tell a square image from one that is not`() = runUnitTest {
        given()
        val square = requireNotNull(UploadedLogo.read(TestImages.png(width = 64, height = 64)))
        val wide = requireNotNull(UploadedLogo.read(TestImages.png(width = 65, height = 64)))

        whenn()
        val squareness = listOf(square.isSquare(), wide.isSquare())

        then()
        assertEquals(listOf(true, false), squareness)
    }

    @Test
    fun `should fit within the size only when neither side exceeds it`() = runUnitTest {
        given()
        val fitting = requireNotNull(UploadedLogo.read(TestImages.png(width = 256, height = 256)))
        val tooTall = requireNotNull(UploadedLogo.read(TestImages.png(width = 256, height = 257)))

        whenn()
        val fits = listOf(fitting.fitsIn(256), tooTall.fitsIn(256))

        then()
        assertEquals(listOf(true, false), fits)
    }

    @Test
    fun `should re-encode a PNG without its metadata and with its pixels and transparency`() = runUnitTest {
        given()
        val upload = requireNotNull(UploadedLogo.read(TestImages.pngWithText(width = 32, height = 32, "Secret")))

        whenn()
        val logo = upload.reencode()

        then()
        assertNotNull(logo)
        assertEquals(LogoFormat.PNG, logo?.format)
        assertFalse(logo!!.bytes.decodeToString().contains("Secret"))
        val decoded = TestImages.decode(logo.bytes)
        assertEquals(32, decoded.width)
        assertTrue(decoded.colorModel.hasAlpha())
        assertEquals(TestImages.decode(TestImages.png(32, 32)).getRGB(0, 0), decoded.getRGB(0, 0))
    }

    @Test
    fun `should re-encode a JPEG without its EXIF data`() = runUnitTest {
        given()
        val upload = requireNotNull(UploadedLogo.read(TestImages.jpegWithExif(width = 48, height = 48, "GPSLatitude")))

        whenn()
        val logo = upload.reencode()

        then()
        assertEquals(LogoFormat.JPEG, logo?.format)
        assertFalse(logo!!.bytes.decodeToString().contains("GPSLatitude"))
        assertEquals(48, TestImages.decode(logo.bytes).width)
    }

    @Test
    fun `should not re-encode a PNG whose pixel data is cut off`() = runUnitTest {
        given()
        val png = TestImages.png(width = 64, height = 64)
        val upload = requireNotNull(UploadedLogo.read(png.copyOfRange(0, 40)))

        whenn()
        val logo = upload.reencode()

        then()
        assertNull(logo)
    }
}
