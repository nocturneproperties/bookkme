package com.bookk.business.microservice.route.api.model

import com.bookk.business.domain.api.business.entity.BusinessResource
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import library.permissions.ResourcePermission

@Serializable
internal class EmployeePermissionsRequest(
    @ProtoNumber(1) val business: ResourcePermission?,
    @ProtoNumber(2) val employees: ResourcePermission?,
    @ProtoNumber(3) val clients: ResourcePermission?,
    @ProtoNumber(4) val services: ResourcePermission?,
    @ProtoNumber(5) val appointments: ResourcePermission?,
) {
    fun grants(): Map<BusinessResource, ResourcePermission> = buildMap {
        business?.let { put(BusinessResource.BUSINESS, it) }
        employees?.let { put(BusinessResource.EMPLOYEES, it) }
        clients?.let { put(BusinessResource.CLIENTS, it) }
        services?.let { put(BusinessResource.SERVICES, it) }
        appointments?.let { put(BusinessResource.APPOINTMENTS, it) }
    }
}
