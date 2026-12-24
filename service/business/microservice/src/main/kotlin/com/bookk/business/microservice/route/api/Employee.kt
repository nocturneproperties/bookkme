package com.bookk.business.microservice.route.api

import com.bookk.business.domain.api.employee.entity.EmployeeUpdateModel
import com.bookk.business.domain.api.employee.operation.GetBookableEmployees
import com.bookk.business.domain.api.employee.operation.GetEmployee
import com.bookk.business.domain.api.employee.operation.GetEmployees
import com.bookk.business.domain.api.employee.operation.SetEmployeePermissions
import com.bookk.business.domain.api.employee.operation.SetEmployeeSuspension
import com.bookk.business.domain.api.employee.operation.UpdateEmployee
import com.bookk.business.domain.impl.di.BusinessScope
import com.bookk.business.microservice.route.BusinessRouting.Api
import com.bookk.business.microservice.route.api.model.EmployeePermissionsRequest
import com.bookk.business.microservice.route.api.model.EmployeeSuspensionRequest
import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.resources.get
import io.ktor.server.resources.put
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.application

fun Route.employeeCrud() {
    authenticate {
        /**
         * Get employees
         *
         * Summary: Get employees
         * Description: Returns the employees of the business, each with their own current view/update/delete grants for every business resource; with the query parameter active=true only employees who are not suspended are returned; only users who can view the employees resource may list them
         * Tag: employee
         * Security: jwt
         * Response: 200 application/protobuf [com.bookk.business.domain.api.employee.entity.Employee]+ List of employees
         * Response: 403 application/protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business - BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034)
         */
        get<Api.Employee> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val getEmployees by application.injectScoped<GetEmployees>(BusinessScope)

            call.respondWith(
                getEmployees(userId = principal.userId, businessId = it.businessId, activeOnly = it.active == true),
            )
        }

        /**
         * Get employee
         *
         * Summary: Get employee
         * Description: Returns one employee of the business by id, suspended or not, with the same fields as the employee list, their own current view/update/delete grants included; only users who can view the employees resource may read it
         * Tag: employee
         * Security: jwt
         * Response: 200 application/x-protobuf [com.bookk.business.domain.api.employee.entity.Employee] Employee entity
         * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Employee not found in this business or removed, or user is not allowed to read employees of this business<br>BUSINESS_EMPLOYEE_NOT_EXISTS (200024) Employee not found
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         */
        get<Api.Employee.Id> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val getEmployee by application.injectScoped<GetEmployee>(BusinessScope)

            call.respondWith(getEmployee(userId = principal.userId, businessId = it.parent.businessId, id = it.id))
        }

        /**
         * Get bookable employees
         *
         * Summary: Get bookable employees
         * Description: Returns the employees a client can book with in the business, every employee who is not suspended and is not leaving because their account deletion is scheduled, with only their name, label, provided services and schedule; any signed in user may list them
         * Tag: employee
         * Security: jwt
         * Response: 200 application/protobuf [com.bookk.business.domain.api.employee.entity.BookableEmployee]+ List of bookable employees
         */
        get<Api.Employee.Bookable> {
            val getBookableEmployees by application.injectScoped<GetBookableEmployees>(BusinessScope)

            call.respondWith(getBookableEmployees(it.parent.businessId))
        }

        /**
         * Update employee
         *
         * Summary: Update employee
         * Description: Updates the employee profile, label, schedule and provided services. Permissions are not part of the body and are changed only through the set employee permission endpoint. name takes 2 to 512 characters, lastName 0 to 512, so it may be empty or a single letter. label is the employee's role, such as Senior stylist, trimmed, a blank one stored as none, at most 100 characters; a body without a label clears it. scheduleFollowing picks what the employee takes from the business schedule and keeps in step with every business schedule change. WORKING_WEEK gives the business weekly hours and keeps the employee's own days off and extra working days, FULL gives an exact copy of the business schedule with its days off and extra working days, OWN keeps the current schedule as the employee's own, and a body without it keeps the stored value. While the mode stays the same, the followed part must equal the business's, so a FULL employee can't set their own days off; an employee who needs a vacation switches to WORKING_WEEK. schedule.extraWorkDays opens single dates outside the weekly hours, such as a working Sunday, each with its own hours, at most 30, one per date. An extra working day is a workday even inside a day-off range, and on an open weekday its hours replace that weekday's hours. A date before today in the business time zone is refused unless it is already stored, and past ones are deleted by a daily job
         * Tag: employee
         * Security: jwt
         * Body: application/x-protobuf [com.bookk.business.domain.api.employee.entity.EmployeeUpdateModel]
         * Response: 200 application/x-protobuf [com.bookk.business.domain.api.employee.entity.Employee] Updated employee
         * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Employee is not found or the caller has no rights to edit it
         * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Update employee errors<br>BUSINESS_EMPLOYEE_VALIDATION_ERROR (200021) Invalid employee name, last name, phone, email or label<br>BUSINESS_EMPLOYEE_ACTIVE_DAY_WITHOUT_WORK_HOURS (200022) Active day must have at least one work hour<br>BUSINESS_EMPLOYEE_EMPTY_WORK_HOUR_RANGE (200043) Working range must not start and end at the same time<br>BUSINESS_EMPLOYEE_INVALID_DAY_OFF_RANGE (200023) Day off range start date must not be after end date<br>BUSINESS_EMPLOYEE_EXTRA_WORK_DAY_WITHOUT_WORK_HOURS (200075) Extra working day must have at least one work hour<br>BUSINESS_EMPLOYEE_EXTRA_WORK_DAY_IN_PAST (200076) Extra working day must not be before today<br>BUSINESS_EMPLOYEE_DUPLICATE_EXTRA_WORK_DAY (200077) Only one extra working day is allowed per date<br>BUSINESS_EMPLOYEE_EXTRA_WORK_DAYS_LIMIT_REACHED (200078) At most 30 extra working days are allowed<br>BUSINESS_EMPLOYEE_SCHEDULE_FOLLOWS_BUSINESS (200070) The employee follows the business schedule, so the followed part can't be changed
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         * See: docs/operations/business/update-employee.md
         */
        put<Api.Employee.Id> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val body = call.receive<EmployeeUpdateModel>()
            val updateEmployee by application.injectScoped<UpdateEmployee>(BusinessScope)

            if (it.parent.businessId != body.businessId || it.id != body.id) {
                call.respond(HttpStatusCode.BadRequest, "Bad request")
            } else {
                call.respondWith(
                    updateEmployee(requestUserId = principal.userId, employee = body),
                )
            }
        }

        /**
         * Set employee permissions
         *
         * Summary: Set employee permissions
         * Description: Grants or revokes view/update/delete access to one or more business resources for an employee in a single request. The body has one optional field per business resource (business, employees, clients, services, appointments); an omitted field keeps that resource's current grant. Only the business owner can change employee permissions. The business owner always holds full access, so their permissions cannot be changed. A body with every field omitted changes nothing and returns the employee as is
         * Tag: employee
         * Security: jwt
         * Body: application/x-protobuf [com.bookk.business.microservice.route.api.model.EmployeePermissionsRequest]
         * Response: 200 application/x-protobuf [com.bookk.business.domain.api.employee.entity.Employee] Employee with updated permissions
         * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Employee is not found or the caller is not the business owner
         * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Set employee permissions errors<br>BUSINESS_OWNER_PERMISSIONS_IMMUTABLE (200030) Business owner always has full permissions
         * See: docs/operations/business/set-employee-permissions.md
         */
        put<Api.Employee.Id.Permissions> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val body = call.receive<EmployeePermissionsRequest>()
            val setEmployeePermissions by application.injectScoped<SetEmployeePermissions>(BusinessScope)

            call.respondWith(
                setEmployeePermissions(
                    requestUserId = principal.userId,
                    businessId = it.parent.parent.businessId,
                    employeeId = it.parent.id,
                    grants = body.grants(),
                ),
            )
        }

        /**
         * Suspend or reinstate employee
         *
         * Summary: Suspend or reinstate employee
         * Description: Suspends an employee, or reinstates a suspended one. A suspended employee keeps their stored permissions but is treated as having none, and cannot be booked by clients, until reinstated. Only the business owner can suspend employees, and the business owner cannot be suspended. Requesting the state the employee is already in changes nothing and returns the employee as is. Suspended employees don't count toward the business's employee limit, so reinstating one is refused while the business is full. Suspending is refused while the employee has appointments or pending requests that start later, which the reassign route moves to another employee first
         * Tag: employee
         * Security: jwt
         * Body: application/x-protobuf [com.bookk.business.microservice.route.api.model.EmployeeSuspensionRequest]
         * Response: 200 application/x-protobuf [com.bookk.business.domain.api.employee.entity.Employee] Employee with updated suspension state
         * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Employee is not found or the caller is not the business owner
         * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Set employee suspension errors<br>BUSINESS_OWNER_SUSPENSION_NOT_ALLOWED (200032) Business owner cannot be suspended<br>BUSINESS_EMPLOYEES_LIMIT_REACHED (200044) Reinstating would exceed the business's limit of active employees<br>BUSINESS_EMPLOYEE_HAS_UPCOMING_BOOKINGS (200063) Employee has upcoming appointments or pending requests, move them first
         * See: docs/operations/business/set-employee-suspension.md
         */
        put<Api.Employee.Id.Suspension> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val body = call.receive<EmployeeSuspensionRequest>()
            val setEmployeeSuspension by application.injectScoped<SetEmployeeSuspension>(BusinessScope)

            call.respondWith(
                setEmployeeSuspension(
                    requestUserId = principal.userId,
                    businessId = it.parent.parent.businessId,
                    employeeId = it.parent.id,
                    suspended = body.suspended,
                ),
            )
        }
    }
}
