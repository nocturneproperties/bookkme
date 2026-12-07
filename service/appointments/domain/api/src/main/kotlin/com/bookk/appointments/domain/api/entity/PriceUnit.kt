package com.bookk.appointments.domain.api.entity

data class PriceUnit(
    val currency: String,
    val scale: Int,
) {
    companion object {
        fun stub(currency: String = "USD", scale: Int = 2): PriceUnit {
            return PriceUnit(currency = currency, scale = scale)
        }
    }
}
