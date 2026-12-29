package com.bookk.core.data.eventstreaming.impl.embedded

import com.bookk.core.data.eventstreaming.EventStreaming.Event
import kotlinx.coroutines.CompletableDeferred

class Delivery<Key : Any> private constructor(
    val event: Event<Key>,
    private val isSettled: CompletableDeferred<Boolean>,
) {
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

    suspend fun awaitSettled(): Boolean {
        return isSettled.await()
    }
}

internal suspend fun List<Delivery<*>>.awaitAllSettled(): Boolean {
    return map { it.awaitSettled() }.all { it }
}
