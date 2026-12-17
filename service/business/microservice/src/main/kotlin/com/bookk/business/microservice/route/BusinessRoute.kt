package com.bookk.business.microservice.route

import com.bookk.business.microservice.route.api.businessCrud
import com.bookk.business.microservice.route.api.businessDataExport
import com.bookk.business.microservice.route.api.businessLink
import com.bookk.business.microservice.route.api.businessLogo
import com.bookk.business.microservice.route.api.clientAnalytics
import com.bookk.business.microservice.route.api.clientCrud
import com.bookk.business.microservice.route.api.employeeCrud
import com.bookk.business.microservice.route.api.employeeInvitationCrud
import com.bookk.business.microservice.route.api.healthCheck
import com.bookk.business.microservice.route.api.internal.exportUserBusinessData
import com.bookk.business.microservice.route.api.internal.getAppointmentBookingContext
import com.bookk.business.microservice.route.api.internal.getAppointmentRescheduleContext
import com.bookk.business.microservice.route.api.internal.getBusinessDetails
import com.bookk.business.microservice.route.api.internal.getBusinessPermission
import com.bookk.business.microservice.route.api.internal.getOwnedBusinessMemberIds
import com.bookk.business.microservice.route.api.internal.getServicesByIds
import com.bookk.business.microservice.route.api.internal.getStaffBookingContext
import com.bookk.business.microservice.route.api.quote
import com.bookk.business.microservice.route.api.serviceCrud
import com.bookk.business.microservice.route.api.serviceGroupCrud
import io.ktor.server.routing.Routing

fun Routing.businessRoute() {
    healthCheck()
    businessCrud()
    businessLink()
    businessLogo()
    businessDataExport()
    getBusinessDetails()
    getBusinessPermission()
    getAppointmentBookingContext()
    getStaffBookingContext()
    getAppointmentRescheduleContext()
    getServicesByIds()
    getOwnedBusinessMemberIds()
    exportUserBusinessData()
    clientCrud()
    clientAnalytics()
    serviceCrud()
    serviceGroupCrud()
    quote()
    employeeInvitationCrud()
    employeeCrud()
}
