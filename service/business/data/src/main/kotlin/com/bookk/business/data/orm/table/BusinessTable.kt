package com.bookk.business.data.orm.table

import com.bookk.business.domain.api.business.entity.Business
import com.bookk.business.domain.api.business.entity.LogoImage
import com.bookk.core.domain.entity.DemoBusinessKind
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.isoDayNumber
import org.jetbrains.exposed.v1.core.dao.id.UuidTable
import org.jetbrains.exposed.v1.datetime.timestamp
import kotlin.experimental.or
import kotlin.time.Clock

private val MONDAY_TO_FRIDAY: Byte = DayOfWeek.entries
    .filter { it < DayOfWeek.SATURDAY }
    .fold(0) { acc, day -> acc or (1 shl day.isoDayNumber).toByte() }

object BusinessTable : UuidTable("business") {
    val userId = uuid("user_id").index()
    val name = varchar("name", 512)
    val description = varchar("description", 1024)
    val address = varchar("address", 512)
    val latitude = double("latitude").nullable()
    val longitude = double("longitude").nullable()
    val currency = varchar("currency", 3)
    val timezone = varchar("timezone", 255)
    val workingDays = byte("working_days").default(MONDAY_TO_FRIDAY)
    val instagram = varchar("instagram", 255).nullable()
    val telegram = varchar("telegram", 255).nullable()
    val viber = varchar("viber", 255).nullable()
    val whatsapp = varchar("whatsapp", 255).nullable()
    val phone = varchar("phone", 255).nullable()
    val clientDataRetentionMonths = integer(
        "client_data_retention_months",
    ).default(Business.DEFAULT_CLIENT_DATA_RETENTION_MONTHS)
    val maxEmployees = integer("max_employees").nullable()
    val maxClients = integer("max_clients").nullable()
    val maxServices = integer("max_services").nullable()
    val maxServiceGroups = integer("max_service_groups").nullable()
    val demo = bool("demo").default(false)
    val demoStartedAt = timestamp("demo_started_at").nullable()
    val demoExpiresAt = timestamp("demo_expires_at").nullable()
    val demoKind = enumerationByName("demo_kind", 16, DemoBusinessKind::class).nullable()
    val scheduleSet = bool("schedule_set").default(false)
    val logoVersion = varchar("logo_version", LogoImage.VERSION_LENGTH).nullable()
    val createdAt = timestamp("created_at").clientDefault { Clock.System.now() }
    val updatedAt = timestamp("updated_at").clientDefault { Clock.System.now() }
}
