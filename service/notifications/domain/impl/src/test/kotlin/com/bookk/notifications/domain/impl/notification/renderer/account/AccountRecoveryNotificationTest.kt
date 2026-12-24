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
}
