package com.bookk.notifications.domain.impl.channel.telegram

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import kotlin.io.path.writeText

internal class TelegramMessengerFactoryTest {

    @Test
    fun `should call the Bot API when a bot token is set`() = runUnitTest {
        given()
        val environment = mapOf("APPLICATION_TELEGRAM_BOT_TOKEN" to "123456:secret-bot-token")

        whenn()
        val messenger = telegramMessenger(environment::get, MockEngine { respondOk() })

        then()
        assertTrue(messenger is TelegramBotApiMessenger)
    }

    @Test
    fun `should read the bot token from a file, where only a line end means none`() = runUnitTest {
        given()
        val environments = listOf("123456:secret-bot-token\n", "\n").map { text ->
            val file = Files.createTempFile("token", ".txt").apply { writeText(text) }
            mapOf("APPLICATION_TELEGRAM_BOT_TOKEN_FILE" to "$file")
        }

        whenn()
        val (configured, empty) = environments.map { telegramMessenger(it::get, MockEngine { respondOk() }) }

        then()
        assertTrue(configured is TelegramBotApiMessenger)
        assertEquals(TelegramDelivery.Dropped, empty.send(123456789, "Text"))
    }

    @Test
    fun `should drop every message when no bot token is set`() = runUnitTest {
        given()
        val environment = emptyMap<String, String>()

        whenn()
        val messenger = telegramMessenger(environment::get, MockEngine { respondOk() })

        then()
        assertEquals(TelegramDelivery.Dropped, messenger.send(123456789, "Text"))
    }

    @Test
    fun `should drop every message when the bot token is blank`() = runUnitTest {
        given()
        val environment = mapOf("APPLICATION_TELEGRAM_BOT_TOKEN" to " ")

        whenn()
        val messenger = telegramMessenger(environment::get, MockEngine { respondOk() })

        then()
        assertEquals(TelegramDelivery.Dropped, messenger.send(123456789, "Text"))
    }

    @Test
    fun `should neither edit nor delete messages when no bot token is set`() = runUnitTest {
        given()
        val environment = emptyMap<String, String>()
        val messenger = telegramMessenger(environment::get, MockEngine { respondOk() })

        whenn()
        val edited = messenger.edit(123456789, 77, "Confirmed")
        val deleted = messenger.delete(123456789, 77)

        then()
        assertFalse(edited)
        assertFalse(deleted)
    }
}
