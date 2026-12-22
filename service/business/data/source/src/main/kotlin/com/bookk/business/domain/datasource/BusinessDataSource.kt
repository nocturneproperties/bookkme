package com.bookk.business.domain.datasource

import com.bookk.business.domain.api.business.entity.Business
import com.bookk.business.domain.api.business.entity.BusinessDemo
import com.bookk.business.domain.api.business.entity.BusinessUpdateModel
import com.bookk.business.domain.api.business.entity.LogoImage
import com.bookk.business.domain.api.business.entity.UserBusinesses
import kotlinx.datetime.TimeZone
import kotlin.time.Instant
import kotlin.uuid.Uuid

interface BusinessDataSource {
    suspend fun createBusiness(
        userId: Uuid,
        name: String,
        currencyCode: String,
        timeZone: TimeZone,
        demo: Boolean = false,
        demoDetails: BusinessDemo? = null,
    ): Business
    suspend fun setMissingDemoDetails(ownerId: Uuid, details: BusinessDemo)
    suspend fun endDemoOfBusinessesOwnedBy(userId: Uuid)
    suspend fun updateBusiness(model: BusinessUpdateModel, updatedAt: Instant): Business
    suspend fun getBusinessById(id: Uuid): Business?
    suspend fun getBusinessesByIds(ids: Collection<Uuid>): List<Business>
    suspend fun lockBusiness(id: Uuid, lock: RowLock): LockedBusiness?
    suspend fun countBusinessesOwnedBy(userId: Uuid): Long
    suspend fun isOwner(userId: Uuid, businessId: Uuid): Boolean
    suspend fun getUserBusinessIdsForUpdate(userId: Uuid): List<Uuid>
    suspend fun deleteBusinesses(businessIds: Collection<Uuid>)
    suspend fun getDashboardBusiness(userId: Uuid): Business?
    suspend fun setDashboardBusiness(userId: Uuid, businessId: Uuid)
    suspend fun getUserBusinesses(userId: Uuid): UserBusinesses
    suspend fun deletePastScheduleDays()
    suspend fun getClientDataRetentionMonths(): Map<Uuid, Int>
    suspend fun setLogo(businessId: Uuid, logo: LogoImage)
    suspend fun deleteLogo(businessId: Uuid)
    suspend fun getLogo(businessId: Uuid): LogoImage?
}
