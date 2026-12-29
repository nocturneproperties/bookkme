package com.bookk.core.data.eventstreaming.impl.embedded

import com.bookk.core.data.eventstreaming.EventStreaming.Event
import io.ktor.util.collections.ConcurrentMap
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import java.util.concurrent.CopyOnWriteArrayList

class TopicQueueHolder<Key : Any> {

    private val subscribersByTopic = ConcurrentMap<Key, CopyOnWriteArrayList<Channel<Delivery<Key>>>>()

    fun subscribe(topic: Key): ReceiveChannel<Delivery<Key>> {
        val channel = Channel<Delivery<Key>>(Channel.UNLIMITED)
        subscribersByTopic.getOrPut(topic) { CopyOnWriteArrayList() }.add(channel)
        return channel
    }

    suspend fun publish(event: Event<Key>): List<Delivery<Key>> {
        return subscribersOf(event.topic).map { subscriber -> Delivery(event).also { subscriber.send(it) } }
    }

    suspend fun requeue(delivery: Delivery<Key>) {
        val subscribers = subscribersOf(delivery.event.topic)
        if (subscribers.isEmpty()) return delivery.giveUp()

        subscribers.forEach { it.send(delivery) }
    }

    private fun subscribersOf(topic: Key): List<Channel<Delivery<Key>>> {
        return subscribersByTopic[topic].orEmpty()
    }
}
