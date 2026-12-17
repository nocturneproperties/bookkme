package com.bookk.business.microservice.route

import com.bookk.business.domain.api.business.entity.BusinessResource
import io.ktor.resources.Resource
import kotlinx.datetime.LocalDate
import kotlin.uuid.Uuid

object BusinessRouting {
    @Resource("api")
    class Api {

        @Resource("/internal")
        class Internal(val parent: Api = Api()) {
            @Resource("/business")
            class Business(val parent: Internal = Internal()) {
                @Resource("/{id}")
                class Id(val parent: Business = Business(), val id: Uuid) {
                    @Resource("/permissions/{userId}/{resource}")
                    class Permissions(val parent: Id, val userId: Uuid, val resource: BusinessResource)

                    @Resource("/appointment-booking-context")
                    class AppointmentBookingContext(val parent: Id)

                    @Resource("/staff-booking-context")
                    class StaffBookingContext(val parent: Id)

                    @Resource("/appointment-reschedule-context")
                    class AppointmentRescheduleContext(val parent: Id)

                    @Resource("/services")
                    class Services(val parent: Id)
                }
            }

            @Resource("/export")
            class Export(val parent: Internal = Internal()) {
                @Resource("/business/{userId}")
                class User(val parent: Export = Export(), val userId: Uuid)
            }

            @Resource("/owner")
            class Owner(val parent: Internal = Internal()) {
                @Resource("/{userId}/members")
                class Members(val parent: Owner = Owner(), val userId: Uuid)
            }
        }

        @Resource("/business")
        class Business(val parent: Api = Api()) {

            @Resource("/healthcheck")
            class HealthCheck(val parent: Business = Business())

            @Resource("/mine")
            class Mine(val parent: Business = Business())

            @Resource("/bulk")
            class Bulk(val parent: Business = Business())

            @Resource("/link/{name}")
            class LinkName(val parent: Business = Business(), val name: String)

            @Resource("/{id}")
            class Id(val parent: Business = Business(), val id: Uuid) {
                @Resource("/dashboard")
                class Dashboard(val parent: Id)

                @Resource("/link")
                class Link(val parent: Id)

                @Resource("/logo")
                class Logo(val parent: Id, val version: String? = null)

                @Resource("/export")
                class Export(val parent: Id) {
                    @Resource("/download")
                    class Download(val parent: Export)
                }
            }
        }

        @Resource("/business/{businessId}/clients")
        class ClientList(
            val parent: Api = Api(),
            val businessId: Uuid,
            val limit: Int? = null,
            val cursor: String? = null,
            val query: String? = null,
        )

        @Resource("/business/{businessId}/clients")
        class Clients(val parent: Api = Api(), val businessId: Uuid) {
            @Resource("/{id}")
            class Id(val parent: Clients, val id: Uuid)

            @Resource("/import")
            class Import(val parent: Clients)

            @Resource("/bulk")
            class Bulk(val parent: Clients)
        }

        @Resource("/business/{businessId}/analytics/clients")
        class ClientAnalytics(val parent: Api = Api(), val businessId: Uuid, val from: LocalDate, val to: LocalDate)

        @Resource("/business/{businessId}/service")
        class Service(val parent: Api = Api(), val businessId: Uuid) {
            @Resource("/{id}")
            class Id(val parent: Service, val id: Uuid)

            @Resource("/quote")
            class Quote(val parent: Service)
        }

        @Resource("/business/{businessId}/employee_invitation")
        class EmployeeInvitation(val parent: Api = Api(), val businessId: Uuid) {
            @Resource("/{id}/revoke")
            class Revoke(val parent: EmployeeInvitation, val id: Uuid)
        }

        @Resource("/business/employee_invitation/redeem")
        class RedeemEmployeeInvitation(val parent: Api = Api())

        @Resource("/business/{businessId}/employee")
        class Employee(val parent: Api = Api(), val businessId: Uuid, val active: Boolean? = null) {
            @Resource("/bookable")
            class Bookable(val parent: Employee)

            @Resource("/{id}")
            class Id(val parent: Employee, val id: Uuid) {
                @Resource("/permissions")
                class Permissions(val parent: Id)

                @Resource("/suspension")
                class Suspension(val parent: Id)
            }
        }

        @Resource("/business/{businessId}/service_group")
        class ServiceGroup(val parent: Api = Api(), val businessId: Uuid) {
            @Resource("/{id}")
            class Id(val parent: ServiceGroup, val id: Uuid)
        }
    }
}
