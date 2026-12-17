package com.bookk.business.data.datasource

import com.bookk.business.data.orm.table.BusinessLinkTable
import com.bookk.business.data.orm.table.BusinessTable
import com.bookk.business.data.orm.table.ServiceTable
import com.bookk.business.domain.api.business.entity.BusinessOnboardingCounts
import com.bookk.business.domain.datasource.BusinessOnboardingDataSource
import com.bookk.core.data.DataSource
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.exists
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll

internal class BusinessOnboardingDataSourceImpl : DataSource(), BusinessOnboardingDataSource {

    override suspend fun countStages(): BusinessOnboardingCounts = dbQuery {
        val hasService = exists(
            ServiceTable.select(ServiceTable.id).where { ServiceTable.businessId eq BusinessTable.id },
        )
        val hasCurrentLink = exists(
            BusinessLinkTable.select(BusinessLinkTable.id).where {
                (BusinessLinkTable.businessId eq BusinessTable.id) and BusinessLinkTable.releasedAt.isNull()
            },
        )
        BusinessOnboardingCounts(
            created = countRealBusinesses(Op.TRUE),
            withService = countRealBusinesses(hasService),
            withWorkHours = countRealBusinesses(BusinessTable.scheduleSet eq true),
            withLink = countRealBusinesses(hasCurrentLink),
        )
    }

    private fun countRealBusinesses(stageReached: Op<Boolean>): Long {
        return BusinessTable
            .selectAll()
            .where { (BusinessTable.demo eq false) and stageReached }
            .count()
    }
}
