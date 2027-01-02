package com.bookk.billing.domain.datasource

sealed class StoreReadError : Exception() {
    class PurchasePending : StoreReadError()
    class ProductUnknown : StoreReadError()
}
