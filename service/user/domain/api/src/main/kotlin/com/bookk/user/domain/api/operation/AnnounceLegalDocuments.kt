package com.bookk.user.domain.api.operation

interface AnnounceLegalDocuments {
    suspend operator fun invoke(): Result<Unit>
}
