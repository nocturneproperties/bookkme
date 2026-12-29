package com.bookk.core.data.eventstreaming.impl.embedded

import com.bookk.core.data.eventstreaming.EventStreaming.Event
import com.bookk.core.data.eventstreaming.Publication
import kotlinx.coroutines.CompletableDeferred

class Delivery<Key : Any> private constructor(
    val event: Event<Key>,
    private val isSettled: CompletableDeferred<Boolean>,
) : Publication {
    override val isFinished: Boolean get() = isSettled.isCompleted

    constructor(event: Event<Key>) : this(event, CompletableDeferred())

    fun settle() {
        isSettled.complete(true)
    }

    fun giveUp() {
        isSettled.complete(false)
    }

    fun retriedAs(retry: Event<Key>): Delivery<Key> {
        return Delivery(retry, isSettled)
    }

    override suspend fun awaitSettled(): Boolean {
        return isSettled.await()
    }
}

internal class DeliveryToSubscribers(private val deliveries: List<Delivery<*>>) : Publication {
    override val isFinished: Boolean get() = deliveries.all { it.isFinished }

    override suspend fun awaitSettled(): Boolean {
        return deliveries.map { it.awaitSettled() }.all { it }
    }
}
