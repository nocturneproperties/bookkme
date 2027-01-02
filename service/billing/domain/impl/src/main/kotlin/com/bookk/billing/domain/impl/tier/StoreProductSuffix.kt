package com.bookk.billing.domain.impl.tier

private const val STORE_PRODUCT_SUFFIX = "APPLICATION_STORE_PRODUCT_SUFFIX"

internal fun storeProductSuffix(environment: (String) -> String?): String {
    return environment(STORE_PRODUCT_SUFFIX).orEmpty().trim()
}
