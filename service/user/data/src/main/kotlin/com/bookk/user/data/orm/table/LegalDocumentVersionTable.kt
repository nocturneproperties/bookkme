package com.bookk.user.data.orm.table

import com.bookk.user.domain.api.entity.LegalDocument
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.datetime.timestamp

private const val CHANGE_LENGTH = 400

object LegalDocumentVersionTable : Table("legal_document_version") {
    val document = enumerationByName<LegalDocument>("document", 32)
    val version = varchar("version", 32)
    val url = varchar("url", 512)
    val effectiveAt = timestamp("effective_at")
    val announcedAt = timestamp("announced_at").nullable()
    val changeEn = varchar("change_en", CHANGE_LENGTH).nullable()
    val changeUk = varchar("change_uk", CHANGE_LENGTH).nullable()
    val changePl = varchar("change_pl", CHANGE_LENGTH).nullable()

    override val primaryKey = PrimaryKey(document, version)
}
