package com.bookk.user.data.orm.table

import com.bookk.user.domain.api.entity.LegalDocument
import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table

object LegalDocumentNoticeTable : Table("legal_document_notice") {
    val document = enumerationByName<LegalDocument>("document", 32)
    val version = varchar("version", 32)
    val userId = reference("user_id", UserTable, onDelete = ReferenceOption.CASCADE)

    override val primaryKey = PrimaryKey(document, version, userId)

    init {
        foreignKey(
            document to LegalDocumentVersionTable.document,
            version to LegalDocumentVersionTable.version,
            onUpdate = ReferenceOption.RESTRICT,
            onDelete = ReferenceOption.RESTRICT,
            name = "fk_legal_document_notice_version",
        )
    }
}
