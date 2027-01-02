package com.bookk.billing.domain.api.error

object BillingErrorCodes {
    private const val BASE = 500000

    const val BILLING_DEMO_RESTRICTED = BASE + 1
    const val BILLING_PURCHASE_USED_BY_ANOTHER_ACCOUNT = BASE + 2
    const val BILLING_PURCHASE_NOT_FOUND = BASE + 3
    const val BILLING_STORE_UNAVAILABLE = BASE + 4
    const val BILLING_PURCHASE_INVALID = BASE + 5
    const val BILLING_PRODUCT_UNKNOWN = BASE + 6
    const val BILLING_NOTIFICATION_INVALID = BASE + 7
    const val BILLING_PURCHASE_PENDING = BASE + 8
}
