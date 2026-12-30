package com.bookk.billing.domain.impl.event

import com.bookk.billing.domain.api.operation.DeleteUserBillingData
import com.bookk.core.data.eventstreaming.EventHandler
import com.bookk.core.data.eventstreaming.StandardEventConsumer
import com.bookk.core.data.eventstreaming.registerResultReceiver
import com.bookk.server.auth.client.AuthEvent
import kotlinx.coroutines.CoroutineScope

internal class BillingEventHandler(
    private val consumer: StandardEventConsumer,
    private val deleteUserBillingData: DeleteUserBillingData,
) : EventHandler {
    override fun start(scope: CoroutineScope) {
        consumer
            .registerResultReceiver(AuthEvent.UserDeleted.TOPIC) { event: AuthEvent.UserDeleted ->
                deleteUserBillingData(event.userId)
            }
            .start(scope)
    }
}
