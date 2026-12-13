package com.bookk.appointments.domain.impl.operation

import com.bookk.appointments.domain.api.entity.ClientContact
import com.bookk.server.business.client.api.event.ClientDetails

internal fun ClientDetails.toClientContact(): ClientContact {
    return ClientContact(clientFullName(name, lastName), phone, email, updatedAt)
}

internal fun clientFullName(name: String, lastName: String): String {
    return "$name $lastName".trim()
}
