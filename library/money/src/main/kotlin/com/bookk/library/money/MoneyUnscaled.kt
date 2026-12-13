package com.bookk.library.money

import org.joda.money.CurrencyUnit
import org.joda.money.Money
import java.math.BigDecimal
import java.math.BigInteger

fun Money.unscaled(): Long {
    return amount.unscaledValue().longValueExact()
}

fun moneyOfUnscaled(currencyCode: String, unscaled: Long, scale: Int): Money {
    return Money.of(CurrencyUnit.of(currencyCode), BigDecimal(BigInteger.valueOf(unscaled), scale))
}
