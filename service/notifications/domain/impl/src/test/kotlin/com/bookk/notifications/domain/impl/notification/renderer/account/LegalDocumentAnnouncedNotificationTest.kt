package com.bookk.notifications.domain.impl.notification.renderer.account

import com.bookk.core.domain.entity.Language
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.domain.impl.notification.NotificationType
import com.bookk.server.user.client.api.event.UserEvent
import com.bookk.user.domain.api.entity.LegalDocument
import com.bookk.user.domain.api.entity.LegalDocumentChanges
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class LegalDocumentAnnouncedNotificationTest {

    private companion object {
        const val URL = "https://bookkme.com/privacy/2027-03-01"
        val CHANGES = LegalDocumentChanges(
            en = "New provider: Example, 100% hosting.",
            uk = "Новий постачальник: Example.",
            pl = "Nowy dostawca: Example.",
        )
        val TITLES = mapOf(
            LegalDocument.PRIVACY_POLICY to mapOf(
                Language.EN to "Privacy Policy",
                Language.PL to "Polityka prywatności",
                Language.UK to "Політика конфіденційності",
            ),
            LegalDocument.TERMS_OF_SERVICE to mapOf(
                Language.EN to "Terms of Service",
                Language.PL to "Regulamin",
                Language.UK to "Умови використання",
            ),
            LegalDocument.DATA_PROCESSING_AGREEMENT to mapOf(
                Language.EN to "Data Processing Agreement",
                Language.PL to "Umowa powierzenia przetwarzania danych",
                Language.UK to "Договір про обробку даних",
            ),
        )
        val DATES = mapOf(
            Language.EN to "takes effect on Mar 1, 2027. ",
            Language.PL to "acznie obowiązywać 1 marca 2027. ",
            Language.UK to "набуде чинності 1 березня 2027 року. ",
        )
    }

    private fun announced(document: LegalDocument = LegalDocument.PRIVACY_POLICY): UserEvent.LegalDocumentAnnounced {
        return UserEvent.LegalDocumentAnnounced(
            userId = Uuid.random(),
            document = document,
            version = "2027-03-01",
            url = URL,
            effectiveAt = Instant.parse("2027-03-01T00:00:00Z"),
            changes = CHANGES,
        )
    }

    @Test
    fun `should name the document and say the date it takes effect in every form and language`() = runUnitTest {
        given()
        val notices = LegalDocument.entries.associateWith { announced(it).notification }

        whenn()
        val forms = notices.flatMap { (document, notice) ->
            Language.entries.flatMap { language ->
                val push = notice.push(language)
                val email = notice.email(language)
                listOf(push.title + push.body, email.subject + email.body, notice.text(language).text)
                    .map { Triple(document, language, it) }
            }
        }

        then()
        forms.forEach { (document, language, text) ->
            assertTrue(TITLES.getValue(document).getValue(language) in text) { text }
            assertTrue(DATES.getValue(language) in text) { text }
            assertFalse("%s" in text) { text }
        }
    }

    @Test
    fun `should link to the announced version in every form`() = runUnitTest {
        given()
        val notice = announced().notification

        whenn()
        val emails = Language.entries.map { notice.email(it) }
        val texts = Language.entries.map { notice.text(it).text }
        val subject = notice.push(Language.EN).subject

        then()
        emails.forEach { assertTrue(it.link == URL && URL in it.body) { it.body } }
        texts.forEach { assertTrue(URL in it) { it } }
        assertEquals("legal_document:PRIVACY_POLICY", subject.key)
        assertEquals(
            mapOf(
                "type" to "account.legal_document_announced",
                "document" to "PRIVACY_POLICY",
                "version" to "2027-03-01",
                "url" to URL,
            ),
            subject.data,
        )
    }

    @Test
    fun `should say what changed in the reader's language for every document`() = runUnitTest {
        given()
        val notices = LegalDocument.entries.map { announced(it).notification }
        val changes = mapOf(
            Language.EN to "\n\nWhat changed: ${CHANGES.en}",
            Language.UK to "\n\nЩо змінилося: ${CHANGES.uk}",
            Language.PL to "\n\nCo się zmieniło: ${CHANGES.pl}",
        )

        whenn()
        val texts = notices.flatMap { notice ->
            Language.entries.flatMap { listOf(it to notice.email(it).body, it to notice.text(it).text) }
        }

        then()
        texts.forEach { (language, text) -> assertTrue(text.endsWith(changes.getValue(language))) { text } }
    }

    @Test
    fun `should always be emailed, whatever the user switched off`() = runUnitTest {
        given()
        val event = announced()

        whenn()
        val notice = event.notification

        then()
        assertEquals(NotificationType.ACCOUNT, notice.type)
        assertTrue(notice.mustBeEmailed)
        assertFalse(notice.needsRealEmail)
        assertTrue(notice.priorityChannels.isEmpty())
    }
}
