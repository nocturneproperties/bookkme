package com.bookk.user.domain.api.entity

import com.bookk.core.domain.entity.Language
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class LegalDocumentChanges(
    @ProtoNumber(1) val en: String,
    @ProtoNumber(2) val uk: String,
    @ProtoNumber(3) val pl: String,
) {
    fun textIn(language: Language): String {
        return when (language) {
            Language.EN -> en
            Language.UK -> uk
            Language.PL -> pl
        }
    }

    companion object {
        fun stub(
            en: String = "What changed",
            uk: String = "Що змінилося",
            pl: String = "Co się zmieniło",
        ): LegalDocumentChanges {
            return LegalDocumentChanges(en, uk, pl)
        }
    }
}
