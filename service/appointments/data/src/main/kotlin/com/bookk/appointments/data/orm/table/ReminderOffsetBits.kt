package com.bookk.appointments.data.orm.table

import com.bookk.appointments.domain.api.entity.ReminderOffset
import kotlin.experimental.and
import kotlin.experimental.or

internal object ReminderOffsetBits {
    val ONE_DAY: Byte = bit(ReminderOffset.ONE_DAY)

    fun of(offsets: Collection<ReminderOffset>): Byte {
        return offsets.fold(0.toByte()) { bits, offset -> bits or bit(offset) }
    }

    fun offsets(bits: Byte): List<ReminderOffset> {
        return ReminderOffset.entries.filter { bits and bit(it) != 0.toByte() }
    }

    fun bit(offset: ReminderOffset): Byte {
        val position = when (offset) {
            ReminderOffset.ONE_HOUR -> 0
            ReminderOffset.TWO_HOURS -> 1
            ReminderOffset.ONE_DAY -> 2
            ReminderOffset.TWO_DAYS -> 3
        }
        return (1 shl position).toByte()
    }
}
