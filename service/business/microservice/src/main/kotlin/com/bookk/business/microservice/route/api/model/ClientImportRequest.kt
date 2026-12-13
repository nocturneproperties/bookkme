package com.bookk.business.microservice.route.api.model

import com.bookk.business.microservice.route.api.model.ClientImportEntry
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
internal class ClientImportRequest(
    @ProtoNumber(1) val clients: List<ClientImportEntry>,
)
