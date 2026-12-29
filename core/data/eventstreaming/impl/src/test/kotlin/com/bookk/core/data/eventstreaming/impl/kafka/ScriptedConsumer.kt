package com.bookk.core.data.eventstreaming.impl.kafka

import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.MockConsumer
import org.apache.kafka.clients.consumer.OffsetAndMetadata
import org.apache.kafka.common.KafkaException
import org.apache.kafka.common.TopicPartition

internal class ScriptedConsumer(private var failingCommits: Int = 0) : MockConsumer<String, ByteArray>("earliest") {
    private val published = mutableListOf<ConsumerRecord<String, ByteArray>>()
    val commits = mutableListOf<Map<String, Long>>()

    override fun addRecord(record: ConsumerRecord<String, ByteArray>) {
        super.addRecord(record)
        published += record
    }

    override fun seek(partition: TopicPartition, offset: Long) {
        super.seek(partition, offset)
        for (record in published) {
            if (record.topic() == partition.topic() && record.offset() >= offset) super.addRecord(record)
        }
    }

    override fun commitSync(offsets: Map<TopicPartition, OffsetAndMetadata>) {
        if (failingCommits-- > 0) throw KafkaException("commit failed")
        super.commitSync(offsets)
        commits += offsets.entries.associate { (partition, offset) -> partition.topic() to offset.offset() }
    }
}
