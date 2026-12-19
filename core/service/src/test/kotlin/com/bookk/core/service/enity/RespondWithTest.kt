package com.bookk.core.service.enity

import com.bookk.core.domain.entity.BusinessError
import com.bookk.core.domain.entity.SimpleServerError
import com.bookk.core.service.test.createTestClient
import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.setupApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.http.HttpStatusCode
import io.ktor.server.routing.get
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber
import org.junit.jupiter.api.Assertions.assertEquals
import org.koin.dsl.module
import kotlin.test.Test

internal class RespondWithTest {

    @Test
    fun `should answer a business error with its code and message`() = routeTest {
        given()
        val error = BusinessError(HttpStatusCode.UnprocessableEntity.value, CODE, "Plain error")
        setupApplication(
            extension = { },
            diModule = module { },
            routeUnderTest = { get("/fail") { call.respondWith(Result.failure<Unit>(error)) } },
        )

        whenn()
        val response = createTestClient().get("/fail")

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(SimpleServerError(CODE, "Plain error"), response.body<SimpleServerError>())
    }

    @Test
    fun `should answer a business error with the body it builds itself`() = routeTest {
        given()
        val error = DetailedError(details = listOf(3, 5))
        setupApplication(
            extension = { },
            diModule = module { },
            routeUnderTest = { get("/fail") { call.respondWith(Result.failure<Unit>(error)) } },
        )

        whenn()
        val response = createTestClient().get("/fail")

        then()
        assertEquals(HttpStatusCode.UnprocessableEntity, response.status)
        assertEquals(DetailedServerError(CODE, "Detailed error", listOf(3, 5)), response.body<DetailedServerError>())
        assertEquals(SimpleServerError(CODE, "Detailed error"), response.body<SimpleServerError>())
    }

    private class DetailedError(val details: List<Int>) : BusinessError(
        statusCode = HttpStatusCode.UnprocessableEntity.value,
        code = CODE,
        message = "Detailed error",
    ) {
        override fun toServerError(): Any {
            return DetailedServerError(code, message, details)
        }
    }

    @Serializable
    private data class DetailedServerError(
        @ProtoNumber(1) val errorCode: Int,
        @ProtoNumber(2) val message: String,
        @ProtoNumber(3) val details: List<Int>,
    )

    private companion object {
        const val CODE = 1
    }
}
