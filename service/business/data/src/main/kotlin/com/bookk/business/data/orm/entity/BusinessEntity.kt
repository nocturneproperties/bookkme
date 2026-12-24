package com.bookk.business.data.orm.entity

import com.bookk.business.data.orm.table.BusinessDayOffTable
import com.bookk.business.data.orm.table.BusinessExtraWorkDayTable
import com.bookk.business.data.orm.table.BusinessLogoTable
import com.bookk.business.data.orm.table.BusinessTable
import com.bookk.business.data.orm.table.BusinessWorkingHoursTable
import com.bookk.business.domain.api.business.entity.Business
import com.bookk.business.domain.api.business.entity.BusinessDemo
import com.bookk.business.domain.api.business.entity.BusinessLogo
import com.bookk.business.domain.api.business.entity.BusinessPermissions
import com.bookk.business.domain.api.business.entity.BusinessUpdateModel
import com.bookk.business.domain.api.business.entity.LogoImage
import com.bookk.core.data.DecoratorUuidEntityClass
import kotlinx.datetime.TimeZone
import library.schedule.Schedule
import library.schedule.toWorkingDays
import library.schedule.toWorkingDaysMask
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.statements.api.ExposedBlob
import org.jetbrains.exposed.v1.dao.UuidEntity
import org.jetbrains.exposed.v1.dao.with
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal class BusinessEntity(id: EntityID<Uuid>) : UuidEntity(id) {
    var userId by BusinessTable.userId
    var name by BusinessTable.name
    var description by BusinessTable.description
    var address by BusinessTable.address
    var latitude by BusinessTable.latitude
    var longitude by BusinessTable.longitude
    var timezone by BusinessTable.timezone
    var currency by BusinessTable.currency
    var instagram by BusinessTable.instagram
    var telegram by BusinessTable.telegram
    var viber by BusinessTable.viber
    var whatsapp by BusinessTable.whatsapp
    var phone by BusinessTable.phone
    var clientDataRetentionMonths by BusinessTable.clientDataRetentionMonths
    var createdAt by BusinessTable.createdAt
    var updatedAt by BusinessTable.updatedAt
    var workingDays by BusinessTable.workingDays
    var demo by BusinessTable.demo
    var demoStartedAt by BusinessTable.demoStartedAt
    var demoExpiresAt by BusinessTable.demoExpiresAt
    var demoKind by BusinessTable.demoKind
    var scheduleSet by BusinessTable.scheduleSet
    var logoVersion by BusinessTable.logoVersion
    val workingHours by BusinessWorkingHourEntity referrersOn BusinessWorkingHoursTable.businessId
    val dayOffs by BusinessDayOffEntity referrersOn BusinessDayOffTable.businessId
    val extraWorkDays by BusinessExtraWorkDayEntity referrersOn BusinessExtraWorkDayTable.businessId

    fun toDomain(): Business = Business(
        id = id.value,
        ownerId = userId,
        name = name,
        description = description,
        location = if (latitude != null && longitude != null) {
            Business.Location(latitude ?: 0.0, longitude ?: 0.0)
        } else {
            null
        },
        currencyCode = currency,
        address = address,
        timeZone = TimeZone.of(timezone),
        schedule = Schedule(
            workingDays = workingDays.toWorkingDays(),
            workingHours = workingHours.toWorkingHours(),
            dayOffs = dayOffs.map { it.domain() },
            extraWorkDays = extraWorkDays.toExtraWorkDays(),
        ),
        socials = listOf(
            Business.Social(Business.SocialKind.PHONE, phone.orEmpty()),
            Business.Social(Business.SocialKind.INSTAGRAM, instagram.orEmpty()),
            Business.Social(Business.SocialKind.TELEGRAM, telegram.orEmpty()),
            Business.Social(Business.SocialKind.WHATSAPP, whatsapp.orEmpty()),
            Business.Social(Business.SocialKind.VIBER, viber.orEmpty()),
        ),
        permissions = BusinessPermissions.NONE,
        employeeId = null,
        clientId = null,
        clientDataRetentionMonths = clientDataRetentionMonths,
        demo = demo,
        scheduleSet = scheduleSet,
        logo = logoVersion?.let { BusinessLogo.of(id.value, it) },
        demoDetails = demoDetails(),
    )

    private fun demoDetails(): BusinessDemo? {
        return BusinessDemo(
            startedAt = demoStartedAt ?: return null,
            expiresAt = demoExpiresAt ?: return null,
            kind = demoKind ?: return null,
        )
    }

    private fun replaceSchedule(schedule: Schedule) {
        workingDays = schedule.activeDays().toWorkingDaysMask()
        BusinessWorkingHourEntity.batchReplace(id.value, schedule.workingHours())
        BusinessDayOffEntity.batchReplace(id.value, schedule.dayOffs)
        BusinessExtraWorkDayEntity.batchReplace(id.value, schedule.extraWorkDays)
    }

    private fun updateSocials(socials: List<Business.Social>) {
        for (social in socials) {
            when (social.kind) {
                Business.SocialKind.INSTAGRAM -> instagram = social.value
                Business.SocialKind.TELEGRAM -> telegram = social.value
                Business.SocialKind.VIBER -> viber = social.value
                Business.SocialKind.WHATSAPP -> whatsapp = social.value
                Business.SocialKind.PHONE -> phone = social.value
            }
        }
    }

    companion object : DecoratorUuidEntityClass<BusinessEntity>(BusinessTable) {

        fun new(
            userId: Uuid,
            name: String,
            currencyCode: String,
            timeZone: TimeZone,
            demo: Boolean,
            demoDetails: BusinessDemo?,
        ): BusinessEntity = new {
            this.userId = userId
            this.demo = demo
            writeDemoDetails(this, demoDetails)
            scheduleSet = false
            this.name = name
            currency = currencyCode
            description = ""
            address = ""
            timezone = timeZone.id
        }.apply { replaceSchedule(Schedule()) }

        fun setMissingDemoDetails(ownerId: Uuid, details: BusinessDemo, updatedAt: Instant) {
            val hasNoDetails = BusinessTable.demoExpiresAt.isNull()
            find { (BusinessTable.userId eq ownerId) and (BusinessTable.demo eq true) and hasNoDetails }
                .forUpdate()
                .forEach {
                    writeDemoDetails(it, details)
                    it.updatedAt = updatedAt
                }
        }

        fun endDemoOfBusinessesOwnedBy(ownerId: Uuid, updatedAt: Instant) {
            find { (BusinessTable.userId eq ownerId) and (BusinessTable.demo eq true) }
                .forUpdate()
                .forEach {
                    it.demo = false
                    writeDemoDetails(it, null)
                    it.updatedAt = updatedAt
                }
        }

        fun findByIdAndUpdate(model: BusinessUpdateModel, updatedAt: Instant) = findByIdAndUpdate(model.id) {
            model.name?.let { name -> it.name = name }
            model.description?.let { description -> it.description = description }
            model.address?.let { address -> it.address = address }
            model.location?.let { location ->
                it.latitude = location.lat
                it.longitude = location.lng
            }
            model.timeZone?.let { timezone -> it.timezone = timezone.id }
            model.currencyCode?.let { currencyCode -> it.currency = currencyCode }
            model.socials?.let { socials -> it.updateSocials(socials) }
            model.schedule?.let { schedule ->
                it.replaceSchedule(schedule)
                it.scheduleSet = true
            }
            model.clientDataRetentionMonths?.let { months -> it.clientDataRetentionMonths = months }
            it.updatedAt = updatedAt
        }

        fun findByIdAndSetLogo(businessId: Uuid, logo: LogoImage?): BusinessEntity? = findByIdAndUpdate(businessId) {
            it.logoVersion = logo?.version()
            writeLogo(businessId, logo)
        }

        private fun writeDemoDetails(business: BusinessEntity, details: BusinessDemo?) {
            business.demoStartedAt = details?.startedAt
            business.demoExpiresAt = details?.expiresAt
            business.demoKind = details?.kind
        }

        private fun writeLogo(businessId: Uuid, logo: LogoImage?) {
            BusinessLogoTable.deleteWhere { BusinessLogoTable.businessId eq businessId }
            logo?.let { image ->
                BusinessLogoTable.insert {
                    it[this.businessId] = businessId
                    it[format] = image.format
                    it[this.image] = ExposedBlob(image.bytes)
                }
            }
        }
    }
}

internal fun <L : Iterable<BusinessEntity>> L.withSchedule(): L {
    return with(BusinessEntity::workingHours, BusinessEntity::dayOffs, BusinessEntity::extraWorkDays)
}
