package com.bookk.business.data.orm.table

import com.bookk.business.domain.api.business.entity.LogoFormat
import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table

object BusinessLogoTable : Table("business_logo") {
    val businessId = reference("business_id", BusinessTable, onDelete = ReferenceOption.CASCADE)
    val format = enumerationByName("format", 8, LogoFormat::class)
    val image = blob("image")

    override val primaryKey = PrimaryKey(businessId)
}
