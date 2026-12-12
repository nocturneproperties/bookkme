package com.bookk.business.domain.api.client.entity

import kotlin.uuid.Uuid

data class ClientDetailsChange(
    val businessId: Uuid,
    val client: Client.Integrated,
) {
    companion object {
        fun stub(
            businessId: Uuid = Uuid.random(),
            client: Client.Integrated = Client.Integrated.stub(),
        ) = ClientDetailsChange(businessId = businessId, client = client)
    }
}
