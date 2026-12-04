package com.bookk.server.user.client.api

import com.bookk.user.domain.api.entity.FounderProfile

class FounderSnapshot(
    val user: UserSnapshot,
    val legalDocumentsAccepted: Boolean,
) {
    companion object {
        internal fun fromProfile(profile: FounderProfile): FounderSnapshot {
            return FounderSnapshot(UserSnapshot.fromUser(profile.user), profile.legalDocumentsAccepted)
        }

        fun stub(user: UserSnapshot = UserSnapshot.stub(), legalDocumentsAccepted: Boolean = true): FounderSnapshot {
            return FounderSnapshot(user, legalDocumentsAccepted)
        }
    }
}
