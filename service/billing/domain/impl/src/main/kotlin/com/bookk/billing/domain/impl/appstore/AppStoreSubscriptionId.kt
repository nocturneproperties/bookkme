package com.bookk.billing.domain.impl.appstore

import com.apple.itunes.storekit.model.Environment
import com.bookk.billing.domain.api.entity.SourceSubscriptionId

internal data class AppStoreSubscriptionId(
    val environment: Environment,
    val originalTransactionId: String,
) {

    fun toSourceId(): SourceSubscriptionId {
        return if (environment == Environment.SANDBOX) {
            SourceSubscriptionId(SANDBOX_PREFIX + originalTransactionId)
        } else {
            SourceSubscriptionId(originalTransactionId)
        }
    }

    override fun toString(): String {
        return "AppStoreSubscriptionId(hidden)"
    }

    companion object {
        private const val SANDBOX_PREFIX = "sandbox:"

        fun of(sourceId: SourceSubscriptionId): AppStoreSubscriptionId {
            val isSandbox = sourceId.value.startsWith(SANDBOX_PREFIX)
            return AppStoreSubscriptionId(
                environment = if (isSandbox) {
                    Environment.SANDBOX
                } else {
                    Environment.PRODUCTION
                },
                originalTransactionId = sourceId.value.removePrefix(SANDBOX_PREFIX),
            )
        }
    }
}
