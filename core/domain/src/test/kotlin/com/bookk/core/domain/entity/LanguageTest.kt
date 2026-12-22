package com.bookk.core.domain.entity

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

internal class LanguageTest {

    @Test
    fun `should resolve UK from a header naming Ukrainian first`() {
        assertEquals(Language.UK, Language.fromAcceptLanguage("uk-UA,uk;q=0.9,en;q=0.8"))
    }

    @Test
    fun `should resolve PL from a header naming Polish first`() {
        assertEquals(Language.PL, Language.fromAcceptLanguage("pl-PL,pl;q=0.9,en;q=0.8"))
    }

    @Test
    fun `should resolve EN from a header naming English first`() {
        assertEquals(Language.EN, Language.fromAcceptLanguage("en-US,en;q=0.9"))
    }

    @Test
    fun `should fall back to EN when header is null`() {
        assertEquals(Language.EN, Language.fromAcceptLanguage(null))
    }

    @Test
    fun `should fall back to EN when header is blank`() {
        assertEquals(Language.EN, Language.fromAcceptLanguage("   "))
    }

    @Test
    fun `should fall back to EN when header names an unsupported language`() {
        assertEquals(Language.EN, Language.fromAcceptLanguage("fr-FR,fr;q=0.9"))
    }

    @Test
    fun `should fall back to UK when header names Russian first`() {
        listOf("ru", "ru-RU,ru;q=0.9,en;q=0.8", "ru-PL", "ru_PL", "RU-ua").forEach { header ->
            assertEquals(Language.UK, Language.fromAcceptLanguage(header)) { header }
        }
    }

    @Test
    fun `should keep the first language when Russian comes later in the header`() {
        assertEquals(Language.EN, Language.fromAcceptLanguage("en-US,ru;q=0.9"))
    }
}
