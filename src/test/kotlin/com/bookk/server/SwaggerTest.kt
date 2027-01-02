package com.bookk.server

import com.bookk.appointments.microservice.route.appointmentsRoute
import com.bookk.auth.microservice.route.authRoute
import com.bookk.billing.microservice.route.billingRoute
import com.bookk.business.microservice.route.businessRoute
import com.bookk.core.service.ServiceConfig
import com.bookk.core.service.installNegotiation
import com.bookk.core.service.installSwagger
import com.bookk.core.service.test.routeTest
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.notifications.microservice.route.notificationsRoute
import com.bookk.user.microservice.route.userRoute
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.bearer
import io.ktor.server.resources.Resources
import io.ktor.server.routing.Routing
import io.ktor.server.routing.routing
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import kotlin.test.Test

internal class SwaggerTest {

    private class SutFixture(val services: List<Service>) {
        val serviceName = services.singleOrNull()?.name?.lowercase() ?: "monolith"
        val swaggerPath = "/api/$serviceName/internal/swagger"

        fun install(routing: Routing) {
            routing.installSwagger(ServiceConfig(title = "Test", version = "test", root = "api/$serviceName"))
            if (services.size == 1) {
                services.single().routes(routing)
            } else {
                routing.monolithRoute()
            }
        }
    }

    private enum class Service(val routes: Routing.() -> Unit, val requests: Set<String>) {
        AUTH(
            Routing::authRoute,
            setOf(
                "post /api/auth/passkey/sign_up/challenge",
                "post /api/auth/sign_up",
                "post /api/auth/sign_in",
                "post /api/auth/telegram/sign_in",
                "post /api/auth/demo",
                "post /api/auth/demo/upgrade/challenge",
                "post /api/auth/demo/upgrade",
                "post /api/auth/passkey/add/finish",
                "post /api/auth/passkey/confirm_action",
                "post /api/auth/telegram/confirm_action/start",
                "post /api/auth/telegram/confirm_action",
                "delete /api/auth/account",
                "post /api/auth/email",
                "post /api/auth/email/confirm",
                "post /api/auth/recovery/start",
                "post /api/auth/recovery/challenge",
                "post /api/auth/recovery/finish",
            ),
        ),
        USER(
            Routing::userRoute,
            setOf(
                "post /api/internal/user/{id}/email",
                "post /api/internal/user/{id}/telegram_username",
                "post /api/internal/user/{id}/demo_upgrade",
                "get /api/internal/user/email",
                "post /api/internal/user",
                "patch /api/user/me",
                "post /api/user/me/legal",
                "post /api/user/export",
            ),
        ),
        BUSINESS(
            Routing::businessRoute,
            setOf(
                "post /api/business",
                "post /api/business/bulk",
                "put /api/business/{id}",
                "put /api/business/{id}/link",
                "put /api/business/{id}/logo",
                "post /api/business/{id}/export",
                "post /api/business/{businessId}/clients/import",
                "post /api/business/{businessId}/clients/bulk",
                "post /api/business/{businessId}/clients",
                "delete /api/business/{businessId}/clients/{id}",
                "patch /api/business/{businessId}/clients/{id}",
                "post /api/business/{businessId}/service",
                "put /api/business/{businessId}/service/{id}",
                "post /api/business/{businessId}/service_group",
                "put /api/business/{businessId}/service_group/{id}",
                "post /api/business/{businessId}/service/quote",
                "post /api/business/employee_invitation/redeem",
                "put /api/business/{businessId}/employee/{id}",
                "put /api/business/{businessId}/employee/{id}/permissions",
                "put /api/business/{businessId}/employee/{id}/suspension",
                "post /api/internal/business/{id}/appointment-booking-context",
                "post /api/internal/business/{id}/staff-booking-context",
                "post /api/internal/business/{id}/appointment-reschedule-context",
                "post /api/internal/business/{id}/services",
            ),
        ),
        APPOINTMENTS(
            Routing::appointmentsRoute,
            setOf(
                "put /api/appointments/{id}",
                "post /api/appointments",
                "post /api/appointments/instant",
                "post /api/appointments/{id}/cancel",
                "post /api/appointments/{id}/complete",
                "post /api/appointments/reassign/{businessId}",
                "put /api/appointments/settings/{businessId}",
                "post /api/appointments/request",
                "put /api/appointments/request/{id}",
                "post /api/appointments/request/{id}/decline",
                "post /api/appointments/slots",
            ),
        ),
        NOTIFICATIONS(
            Routing::notificationsRoute,
            setOf(
                "put /api/notifications/{deviceUuid}/token",
                "put /api/notifications/settings",
                "post /api/internal/telegram/action_confirmation/{userId}",
            ),
        ),
        BILLING(
            Routing::billingRoute,
            setOf(
                "post /api/billing/app-store/purchases",
                "post /api/billing/google-play/purchases",
                APP_STORE_NOTIFICATIONS,
                GOOGLE_PLAY_NOTIFICATIONS,
            ),
        ),
    }

    @Test
    fun `should publish auth request bodies and operation documentation`() = assertSwagger(Service.AUTH)

    @Test
    fun `should publish user request bodies and operation documentation`() = assertSwagger(Service.USER)

    @Test
    fun `should publish business request bodies and operation documentation`() = assertSwagger(Service.BUSINESS)

    @Test
    fun `should publish appointment request bodies and operation documentation`() = assertSwagger(Service.APPOINTMENTS)

    @Test
    fun `should publish notification request bodies and operation documentation`() = assertSwagger(
        Service.NOTIFICATIONS,
    )

    @Test
    fun `should publish the billing operation documentation`() = assertSwagger(Service.BILLING)

    @Test
    fun `should preserve every service contract in the monolith swagger document`() = assertSwagger(
        *Service.entries.toTypedArray(),
    )

    private val listResponses = mapOf(
        Service.APPOINTMENTS to mapOf(
            "get /api/appointments/list/{businessId}" to "Appointment",
            "get /api/appointments/businesses" to "SavedBusiness",
            "post /api/appointments/slots" to "DaySlots",
            "get /api/appointments/request/{businessId}/mine" to "AppointmentRequest",
        ),
        Service.BUSINESS to mapOf(
            "post /api/business/bulk" to "Business",
            "post /api/business/{businessId}/clients/bulk" to "ClientRemote",
            "get /api/business/{businessId}/employee" to "Employee",
            "get /api/business/{businessId}/employee/bookable" to "BookableEmployee",
            "get /api/business/{businessId}/employee_invitation" to "EmployeeInvitation",
            "get /api/business/{businessId}/service" to "Service",
            "get /api/business/{businessId}/service_group" to "ServiceGroup",
            "post /api/internal/business/{id}/services" to "Service",
            "get /api/internal/owner/{userId}/members" to "Uuid",
        ),
        Service.USER to mapOf(
            "get /api/user/legal" to "LegalDocumentVersion",
            "get /api/user/me/legal" to "LegalDocumentStatus",
        ),
    )

    private val pageResponses = mapOf(
        Service.APPOINTMENTS to mapOf(
            "get /api/appointments/history/{businessId}" to "AppointmentPage",
            "get /api/appointments/request/history/{businessId}" to "AppointmentRequestPage",
        ),
        Service.BUSINESS to mapOf(
            "get /api/business/{businessId}/clients" to "ClientPage",
        ),
    )

    private fun assertSwagger(vararg services: Service) = routeTest {
        given()
        val fixture = SutFixture(services.toList())
        application {
            install(Resources)
            install(Authentication) {
                bearer { authenticate { null } }
            }
            routing {
                installNegotiation()
                fixture.install(this)
            }
        }

        whenn()
        val response = client.get("${fixture.swaggerPath}/documentation.yaml")
        val document = Json.parseToJsonElement(response.bodyAsText()).jsonObject

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        val operations = document.getValue("paths").jsonObject.flatMap { (path, methods) ->
            methods.jsonObject.filterKeys { it in setOf("get", "post", "put", "patch", "delete") }
                .map { (method, operation) -> "$method $path" to operation.jsonObject }
        }.toMap()
        val expectedRequests = services.flatMap { it.requests }.toSet()
        val actualRequests = operations.filterValues { "requestBody" in it }.keys
        assertEquals(expectedRequests, actualRequests, "Operations with a documented request body")
        services.forEach { service ->
            val healthCheck = "get /api/${service.name.lowercase()}/healthcheck"
            assertTrue(healthCheck in operations, "$healthCheck must be served")
        }
        expectedRequests.forEach { operation ->
            val body = operations.getValue(operation).getValue("requestBody").jsonObject
            val content = body.getValue("content").jsonObject
            val contentType = if (operation in STORE_NOTIFICATIONS) {
                "application/json"
            } else {
                "application/x-protobuf"
            }
            assertTrue(contentType in content, "$operation must document the request content type $contentType")
            val mediaType = content.getValue(contentType).jsonObject
            assertTrue("schema" in mediaType, "$operation must document its request schema")
            val schema = mediaType.getValue("schema").jsonObject
            val resolved = resolveSchema(document, schema)
            assertFalse(
                resolved["properties"]?.jsonObject.isNullOrEmpty(),
                "$operation must describe the request fields",
            )
        }
        operations.filterKeys {
            !it.endsWith("/healthcheck") && !it.endsWith("/jwks.json")
        }.forEach { (operation, metadata) ->
            assertFalse(metadata["summary"]?.jsonPrimitive?.content.isNullOrBlank(), "$operation must have a summary")
            assertFalse(metadata["responses"]?.jsonObject.isNullOrEmpty(), "$operation must document its responses")
        }
        services.flatMap { listResponses[it].orEmpty().entries }.forEach { (operation, itemType) ->
            val responseSchema = operations.getValue(
                operation,
            ).getValue("responses").jsonObject.getValue("200").jsonObject
                .getValue(
                    "content",
                ).jsonObject.getValue("application/protobuf").jsonObject.getValue("schema").jsonObject
            assertEquals("array", responseSchema.getValue("type").jsonPrimitive.content, operation)
            val items = responseSchema.getValue("items").jsonObject
            if (itemType == "Uuid") {
                assertEquals("string", items.getValue("type").jsonPrimitive.content, operation)
                assertEquals("uuid", items.getValue("format").jsonPrimitive.content, operation)
            } else {
                assertEquals("#/components/schemas/$itemType", items.getValue("\$ref").jsonPrimitive.content, operation)
                assertFalse(
                    resolveSchema(document, items)["properties"]?.jsonObject.isNullOrEmpty(),
                    "$operation must describe the list item fields",
                )
            }
        }
        services.flatMap { pageResponses[it].orEmpty().entries }.forEach { (operation, pageType) ->
            val responses = operations.getValue(operation).getValue("responses").jsonObject
            val schema = responses.getValue("200").jsonObject.getValue("content").jsonObject
                .getValue("application/x-protobuf").jsonObject.getValue("schema").jsonObject
            assertEquals("#/components/schemas/$pageType", schema.getValue("\$ref").jsonPrimitive.content, operation)
            val properties = resolveSchema(document, schema).getValue("properties").jsonObject
            assertTrue(properties.keys.containsAll(setOf("data", "nextCursor")), "$operation must describe the page")
            assertTrue("422" in responses, "$operation must document the page errors")
        }
        assertSchemaReferences(document, document)
        if (Service.APPOINTMENTS in services) {
            val appointment = operations.getValue("get /api/appointments/{id}")
            assertTrue(appointment.getValue("responses").jsonObject.keys.containsAll(setOf("200", "401", "403", "404")))
            val schema = appointment.getValue("responses").jsonObject.getValue("200").jsonObject
                .getValue(
                    "content",
                ).jsonObject.getValue("application/x-protobuf").jsonObject.getValue("schema").jsonObject
            assertEquals("#/components/schemas/Appointment", schema.getValue("\$ref").jsonPrimitive.content)
            val appointmentFields = resolveSchema(document, schema).getValue("properties").jsonObject
            assertEquals(
                mapOf(
                    "createdAt" to "Protobuf field 15",
                    "requestedAt" to "Protobuf field 16",
                    "resolvedAt" to "Protobuf field 17",
                    "employee" to "Protobuf field 4",
                    "status" to "Protobuf field 7. Protobuf values: SCHEDULED 0, COMPLETED 1, CANCELLED 2, " +
                        "NO_SHOW 3, UNRESOLVED 4",
                ),
                appointmentFields.descriptionsOf("createdAt", "requestedAt", "resolvedAt", "employee", "status"),
            )
            val employee = appointmentFields.getValue("employee").jsonObject.getValue("allOf").jsonArray.single()
            assertEquals(
                "#/components/schemas/EmployeeSnapshot",
                employee.jsonObject.getValue("\$ref").jsonPrimitive.content,
            )
            val request = document.getValue("components").jsonObject.getValue("schemas").jsonObject
                .getValue("AppointmentRequest").jsonObject.getValue("properties").jsonObject
            assertEquals(
                mapOf("createdAt" to "Protobuf field 12", "resolvedAt" to "Protobuf field 13"),
                request.descriptionsOf("createdAt", "resolvedAt"),
            )
            assertFalse(appointment["security"]?.let { it as JsonArray }.isNullOrEmpty())
            val notFoundContent = appointment.getValue(
                "responses",
            ).jsonObject.getValue("404").jsonObject.getValue("content").jsonObject
            assertTrue("text/plain" in notFoundContent)
            assertAnalyticsDays(document, operations.getValue("get /api/appointments/analytics/{businessId}/days"))
            assertAnalyticsVisits(
                document,
                operations.getValue("get /api/appointments/analytics/{businessId}/visits"),
            )
            assertBookingErrors(document, operations)
        }
        if (Service.NOTIFICATIONS in services) {
            val update = operations.getValue("put /api/notifications/settings")
            val schema = update.getValue("requestBody").jsonObject.getValue("content").jsonObject
                .getValue("application/x-protobuf").jsonObject.getValue("schema").jsonObject
            assertEquals(
                "#/components/schemas/NotificationSettingsUpdate",
                schema.getValue("\$ref").jsonPrimitive.content,
            )
            assertEquals(
                setOf("id", "channels", "personal", "business"),
                resolveSchema(document, schema).getValue("properties").jsonObject.keys,
            )
        }
        if (Service.BILLING in services) {
            assertSubscriptionPlans(document, operations.getValue("get /api/billing/plans"))
        }
        if (Service.AUTH in services) {
            val signUp = operations.getValue("post /api/auth/sign_up")
            val schema = signUp.getValue("requestBody").jsonObject.getValue("content").jsonObject
                .getValue("application/x-protobuf").jsonObject.getValue("schema").jsonObject
            val resolved = resolveSchema(document, schema)
            assertTrue("acceptedDocuments" in resolved.getValue("properties").jsonObject)
            assertTrue(JsonPrimitive("acceptedDocuments") in (resolved.getValue("required") as JsonArray))
            assertTrue(
                listOf("verificationId", "emailCode").all {
                    JsonPrimitive(it) in
                        (resolved.getValue("required") as JsonArray)
                },
            ) { resolved.toString() }
            val challenge = operations.getValue("post /api/auth/passkey/sign_up/challenge")
            val challengeSchema = challenge.getValue(
                "responses",
            ).jsonObject.getValue("200").jsonObject.getValue("content").jsonObject
                .getValue("application/x-protobuf").jsonObject.getValue("schema").jsonObject
            assertTrue(
                "emailVerification" in resolveSchema(document, challengeSchema).getValue("properties").jsonObject,
            ) {
                challengeSchema.toString()
            }
            assertTrue(challenge.getValue("responses").jsonObject.keys.containsAll(setOf("200", "422", "429")))
            val confirmEmail = operations.getValue("post /api/auth/email/confirm")
            val confirmSchema = confirmEmail.getValue("requestBody").jsonObject.getValue("content").jsonObject
                .getValue("application/x-protobuf").jsonObject.getValue("schema").jsonObject
            assertEquals(
                setOf("verificationId", "code"),
                resolveSchema(document, confirmSchema).getValue("properties").jsonObject.keys,
            )
            val finishRecovery = operations.getValue("post /api/auth/recovery/finish")
            val finishSchema = finishRecovery.getValue("requestBody").jsonObject.getValue("content").jsonObject
                .getValue("application/x-protobuf").jsonObject.getValue("schema").jsonObject
            assertEquals(
                setOf("requestId", "publicKeyCredentialJson", "deviceInfo", "cookieSession"),
                resolveSchema(document, finishSchema).getValue("properties").jsonObject.keys,
            )
            assertTrue(finishRecovery.getValue("responses").jsonObject.keys.containsAll(setOf("200", "422")))
            val startRecovery = operations.getValue("post /api/auth/recovery/start")
            assertTrue(
                startRecovery.getValue("responses").jsonObject.keys.containsAll(setOf("200", "422", "429")),
            )
            val deletion = operations.getValue("delete /api/auth/account")
            val deletionSchema = deletion.getValue("requestBody").jsonObject.getValue("content").jsonObject
                .getValue("application/x-protobuf").jsonObject.getValue("schema").jsonObject
            assertEquals(
                "#/components/schemas/DeleteAccountRequest",
                deletionSchema.getValue("\$ref").jsonPrimitive.content,
            )
            assertEquals(
                setOf("confirmationToken"),
                resolveSchema(document, deletionSchema).getValue("properties").jsonObject.keys,
            )
            val deletionResponses = deletion.getValue("responses").jsonObject
            assertTrue(deletionResponses.keys.containsAll(setOf("200", "403", "422")))
            val scheduledSchema = deletionResponses.getValue("200").jsonObject.getValue("content").jsonObject
                .getValue("application/x-protobuf").jsonObject.getValue("schema").jsonObject
            assertEquals(
                setOf("deletesAt"),
                resolveSchema(document, scheduledSchema).getValue("properties").jsonObject.keys,
            )
            val status = operations.getValue("get /api/auth/account/deletion")
            val statusSchema = status.getValue("responses").jsonObject.getValue("200").jsonObject
                .getValue("content").jsonObject.getValue("application/x-protobuf").jsonObject
                .getValue("schema").jsonObject
            assertEquals(
                "#/components/schemas/AccountDeletionStatus",
                statusSchema.getValue("\$ref").jsonPrimitive.content,
            )
            val cancel = operations.getValue("delete /api/auth/account/deletion")
            assertTrue("204" in cancel.getValue("responses").jsonObject)
        }
    }

    private fun assertSubscriptionPlans(document: JsonObject, operation: JsonObject) {
        assertTrue(operation["security"]?.jsonArray.isNullOrEmpty())
        val schema = operation.getValue("responses").jsonObject.getValue("200").jsonObject.getValue("content")
            .jsonObject.getValue("application/x-protobuf").jsonObject.getValue("schema").jsonObject
        assertEquals("#/components/schemas/SubscriptionPlans", schema.getValue("\$ref").jsonPrimitive.content)
        val plans = resolveSchema(document, schema).getValue("properties").jsonObject
        assertEquals(setOf("tiers"), plans.keys)
        val tier = plans.getValue("tiers").jsonObject.getValue("items").jsonObject
        val tierProperties = resolveSchema(document, tier).getValue("properties").jsonObject
        assertEquals(setOf("id", "order", "benefits", "appStore", "googlePlay"), tierProperties.keys)
        val benefits = tierProperties.getValue("benefits").jsonObject.getValue("allOf").jsonArray.single().jsonObject
        assertEquals(
            setOf("features", "maxBusinesses", "maxEmployees"),
            resolveSchema(document, benefits).getValue("properties").jsonObject.keys,
        )
    }

    private fun assertBookingErrors(document: JsonObject, operations: Map<String, JsonObject>) {
        val bookingRoutes = listOf(
            "post /api/appointments",
            "post /api/appointments/request",
            "post /api/appointments/instant",
            "put /api/appointments/{id}",
            "put /api/appointments/request/{id}",
        )
        bookingRoutes.forEach { operation ->
            val schema = unprocessableSchemaOf(operations.getValue(operation))
            assertEquals("#/components/schemas/BookingServerError", schema.getValue("\$ref").jsonPrimitive.content)
            assertEquals(
                mapOf(
                    "errorCode" to "Protobuf field 1",
                    "message" to "Protobuf field 2",
                    "conflicts" to "Protobuf field 3",
                    "breakMinutes" to "Protobuf field 4",
                    "workingHours" to "Protobuf field 5",
                ),
                resolveSchema(document, schema).getValue("properties").jsonObject
                    .descriptionsOf("errorCode", "message", "conflicts", "breakMinutes", "workingHours"),
                operation,
            )
        }
    }

    private fun unprocessableSchemaOf(operation: JsonObject): JsonObject {
        return operation
            .getValue("responses")
            .jsonObject
            .getValue("422")
            .jsonObject
            .getValue("content")
            .jsonObject
            .getValue("application/x-protobuf")
            .jsonObject
            .getValue("schema")
            .jsonObject
    }

    private fun assertAnalyticsDays(document: JsonObject, operation: JsonObject) {
        val responses = operation.getValue("responses").jsonObject
        assertTrue(responses.keys.containsAll(setOf("200", "403", "404", "422")), responses.keys.toString())
        assertFalse(operation["security"]?.let { it as JsonArray }.isNullOrEmpty())
        val queryParameters = operation.getValue("parameters").jsonArray.map { it.jsonObject }
            .filter { it.getValue("in").jsonPrimitive.content == "query" }
            .map { it.getValue("name").jsonPrimitive.content }
        assertEquals(setOf("from", "to"), queryParameters.toSet())
        val schema = responses.getValue("200").jsonObject.getValue("content").jsonObject
            .getValue("application/x-protobuf").jsonObject.getValue("schema").jsonObject
        assertEquals("#/components/schemas/AnalyticsDays", schema.getValue("\$ref").jsonPrimitive.content)
        val daysFields = resolveSchema(document, schema).getValue("properties").jsonObject
        assertEquals(
            mapOf(
                "currency" to "Protobuf field 1",
                "scale" to "Protobuf field 2",
                "days" to "Protobuf field 3",
            ),
            daysFields.descriptionsOf("currency", "scale", "days"),
        )
        val day = daysFields.getValue("days").jsonObject.getValue("items").jsonObject
        assertEquals("#/components/schemas/AnalyticsDay", day.getValue("\$ref").jsonPrimitive.content)
        assertEquals(analyticsDayFields, resolveSchema(document, day).getValue("properties").jsonObject.keys)
    }

    private val analyticsDayFields = setOf(
        "day",
        "employeeId",
        "completed",
        "cancelled",
        "noShow",
        "unresolved",
        "scheduled",
        "earned",
        "lost",
        "scheduledValue",
        "upsellValue",
        "upsellVisits",
        "bookedMinutes",
        "fromNow",
        "onlineCount",
        "lastMinuteCancellations",
        "leadTimeDays",
        "completedByHour",
        "services",
        "requests",
    )

    private fun assertAnalyticsVisits(document: JsonObject, operation: JsonObject) {
        val responses = operation.getValue("responses").jsonObject
        assertTrue(responses.keys.containsAll(setOf("200", "403", "404", "422")), responses.keys.toString())
        assertFalse(operation["security"]?.let { it as JsonArray }.isNullOrEmpty())
        val queryParameters = operation.getValue("parameters").jsonArray.map { it.jsonObject }
            .filter { it.getValue("in").jsonPrimitive.content == "query" }
            .map { it.getValue("name").jsonPrimitive.content }
        assertEquals(setOf("since"), queryParameters.toSet())
        val schema = responses.getValue("200").jsonObject.getValue("content").jsonObject
            .getValue("application/x-protobuf").jsonObject.getValue("schema").jsonObject
        assertEquals("#/components/schemas/AnalyticsVisits", schema.getValue("\$ref").jsonPrimitive.content)
        val visitsFields = resolveSchema(document, schema).getValue("properties").jsonObject
        assertEquals(analyticsVisitsFields, visitsFields.keys)
        val client = visitsFields.getValue("clients").jsonObject.getValue("items").jsonObject
        val clientFields = resolveSchema(document, client).getValue("properties").jsonObject
        assertEquals(setOf("clientId", "visits"), clientFields.keys)
        val visit = clientFields.getValue("visits").jsonObject.getValue("items").jsonObject
        assertEquals(
            setOf("dayDelta", "employee", "status", "finalPrice", "hasAccount"),
            resolveSchema(document, visit).getValue("properties").jsonObject.keys,
        )
    }

    private val analyticsVisitsFields = setOf(
        "currency",
        "scale",
        "full",
        "visitsFrom",
        "syncToken",
        "employeeIds",
        "clients",
        "scheduledClientIds",
    )

    private fun JsonObject.descriptionsOf(vararg names: String): Map<String, String?> {
        return names.associateWith { getValue(it).jsonObject["description"]?.jsonPrimitive?.content }
    }

    private fun resolveSchema(document: JsonObject, schema: JsonObject): JsonObject {
        val reference = schema["\$ref"]?.jsonPrimitive?.content ?: return schema
        return document.getValue("components").jsonObject.getValue("schemas").jsonObject
            .getValue(reference.removePrefix("#/components/schemas/")).jsonObject
    }

    private fun assertSchemaReferences(document: JsonObject, element: JsonElement) {
        when (element) {
            is JsonObject -> {
                element["\$ref"]?.jsonPrimitive?.content?.let { reference ->
                    assertTrue(reference.startsWith("#/components/schemas/"), "Unexpected schema reference $reference")
                    assertFalse(resolveSchema(document, element).isEmpty(), "Unresolved schema reference $reference")
                }
                (element["description"] as? JsonPrimitive)?.content?.let { description ->
                    assertFalse(description.startsWith("Failed to resolve schema"), description)
                }
                element.values.forEach { assertSchemaReferences(document, it) }
            }

            is JsonArray -> element.forEach { assertSchemaReferences(document, it) }

            else -> Unit
        }
    }

    private companion object {
        const val APP_STORE_NOTIFICATIONS = "post /api/billing/app-store/notifications"
        const val GOOGLE_PLAY_NOTIFICATIONS = "post /api/billing/google-play/notifications"
        val STORE_NOTIFICATIONS = setOf(APP_STORE_NOTIFICATIONS, GOOGLE_PLAY_NOTIFICATIONS)
    }
}
