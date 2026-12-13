package com.bookk.library.money

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.joda.money.CurrencyUnit
import org.joda.money.Money
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.math.BigDecimal

internal class MoneyUnscaledTest {

    @Test
    fun `should return the amount in minor units of the currency`() = runUnitTest {
        given()
        val price = Money.of(CurrencyUnit.EUR, BigDecimal("25.5"))

        whenn()
        val unscaled = price.unscaled()

        then()
        assertEquals(2550, unscaled)
    }

    @Test
    fun `should return the whole amount for a currency without decimals`() = runUnitTest {
        given()
        val price = Money.of(CurrencyUnit.JPY, BigDecimal("1200"))

        whenn()
        val unscaled = price.unscaled()

        then()
        assertEquals(1200, unscaled)
    }

    @Test
    fun `should throw when the amount does not fit in a long`() = runUnitTest {
        given()
        val price = Money.of(CurrencyUnit.EUR, BigDecimal(Long.MAX_VALUE))

        whenn()
        val call = { price.unscaled() }

        then()
        assertThrows(ArithmeticException::class.java) { call() }
    }

    @Test
    fun `should build money from the unscaled amount and its scale`() = runUnitTest {
        given()
        val currencyCode = "EUR"

        whenn()
        val money = moneyOfUnscaled(currencyCode, unscaled = 2550, scale = 2)

        then()
        assertEquals(Money.of(CurrencyUnit.EUR, BigDecimal("25.50")), money)
    }

    @Test
    fun `should pad an amount stored with fewer decimals than the currency has`() = runUnitTest {
        given()
        val currencyCode = "EUR"

        whenn()
        val money = moneyOfUnscaled(currencyCode, unscaled = 255, scale = 1)

        then()
        assertEquals(Money.of(CurrencyUnit.EUR, BigDecimal("25.50")), money)
    }

    @Test
    fun `should throw when the amount has more decimals than the currency allows`() = runUnitTest {
        given()
        val currencyCode = "EUR"

        whenn()
        val call = { moneyOfUnscaled(currencyCode, unscaled = 25505, scale = 3) }

        then()
        assertThrows(ArithmeticException::class.java) { call() }
    }

    @Test
    fun `should give back the same unscaled amount it was built from`() = runUnitTest {
        given()
        val unscaled = 123456L

        whenn()
        val money = moneyOfUnscaled("EUR", unscaled, scale = 2)

        then()
        assertEquals(unscaled, money.unscaled())
    }
}
