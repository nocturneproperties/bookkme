package com.bookk.notifications.domain.impl.notification.renderer.account

import com.bookk.core.domain.entity.Language
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.domain.impl.notification.NotificationType
import com.bookk.server.auth.client.AuthEvent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class AccountRecoveryNotificationTest {

    @Test
    fun `should identify the restored access push by its type`() = runUnitTest {
        given()
        val event = AuthEvent.AccountRecovered(Uuid.random())

        whenn()
        val subject = event.notification.push(Language.EN).subject

        then()
        assertEquals("account_recovery", subject?.key)
        assertEquals(mapOf("type" to "account.access_restored"), subject?.data)
    }

    @Test
    fun `should send the notice as an account notification the user cannot switch off`() = runUnitTest {
        given()
        val event = AuthEvent.AccountRecovered(Uuid.random())

        whenn()
        val notification = event.notification

        then()
        assertEquals(NotificationType.ACCOUNT, notification.type)
        assertTrue(notification.priorityChannels.isEmpty())
    }

    @Test
    fun `should word every form of the notice differently in each language`() = runUnitTest {
        given()
        val notification = AuthEvent.AccountRecovered(Uuid.random()).notification

        whenn()
        val forms = listOf<(Language) -> String>(
            { notification.push(it).title },
            { notification.push(it).body },
            { notification.email(it).subject },
            { notification.email(it).body },
            { notification.text(it).text },
        )
        val wordings = forms.map { form -> Language.entries.map(form) }

        then()
        assertTrue(wordings.flatten().all { it.isNotBlank() }) { wordings.toString() }
        assertTrue(wordings.all { it.toSet().size == Language.entries.size }) { wordings.toString() }
    }

    @Test
    fun `should identify the recovery opened push and send it as an account notification`() = runUnitTest {
        given()
        val event = AuthEvent.AccountRecoveryOpened(Uuid.random(), Instant.parse("2027-01-02T10:30:00Z"))

        whenn()
        val notification = event.notification
        val subject = notification.push(Language.EN).subject

        then()
        assertEquals("account_recovery", subject?.key)
        assertEquals(mapOf("type" to "account.recovery_opened"), subject?.data)
        assertTrue(notification.needsRealEmail)
        assertEquals(NotificationType.ACCOUNT, notification.type)
    }

    @Test
    fun `should say until when recovery is open in every language`() = runUnitTest {
        given()
        val event = AuthEvent.AccountRecoveryOpened(Uuid.random(), Instant.parse("2027-01-02T10:30:00Z"))
        val end = mapOf(
            Language.EN to "Jan 2, 2027 10:30 AM UTC",
            Language.PL to "2 stycznia 2027, 10:30 UTC",
            Language.UK to "2 січня 2027 р., 10:30 UTC",
        )

        whenn()
        val texts = end.keys.associateWith { language ->
            val notification = event.notification
            listOf(
                notification.push(language).body,
                notification.email(language).body,
                notification.text(language).text,
            )
        }

        then()
        texts.forEach { (language, forms) ->
            assertTrue(forms.all { end.getValue(language) in it }) { forms.toString() }
        }
    }
}
