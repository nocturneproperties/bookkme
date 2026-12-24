package com.bookk.business.microservice.route.api

import com.bookk.business.domain.api.business.entity.BusinessLogo
import com.bookk.business.domain.api.business.entity.LogoFormat
import com.bookk.business.domain.api.business.entity.LogoImage
import com.bookk.business.domain.api.business.operation.DeleteBusinessLogo
import com.bookk.business.domain.api.business.operation.GetBusinessLogo
import com.bookk.business.domain.api.business.operation.SetBusinessLogo
import com.bookk.business.domain.api.error.BusinessErrorCodes
import com.bookk.business.microservice.route.BusinessRouting
import com.bookk.business.microservice.route.api.model.BusinessLogoRequest
import com.bookk.core.domain.entity.BusinessError
import com.bookk.core.domain.entity.Error
import com.bookk.core.domain.entity.SimpleServerError
import com.bookk.core.service.test.createTestClient
import com.bookk.core.service.test.routeTest
import com.bookk.core.service.test.setupApplication
import com.bookk.core.test.given
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.client.call.body
import io.ktor.client.plugins.resources.delete
import io.ktor.client.plugins.resources.get
import io.ktor.client.plugins.resources.put
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.bearer
import io.ktor.server.testing.ApplicationTestBuilder
import io.mockk.coEvery
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.koin.dsl.module
import kotlin.uuid.Uuid

internal class BusinessLogoTest {

    private class SutFixture {
        val userId = Uuid.random()
        val businessId = Uuid.random()
        val setBusinessLogo = mockk<SetBusinessLogo>()
        val deleteBusinessLogo = mockk<DeleteBusinessLogo>()
        val getBusinessLogo = mockk<GetBusinessLogo>()
        val image = byteArrayOf(1, 2, 3)

        fun logoResource(version: String? = null): BusinessRouting.Api.Business.Id.Logo {
            return BusinessRouting.Api.Business.Id.Logo(BusinessRouting.Api.Business.Id(id = businessId), version)
        }

        fun ApplicationTestBuilder.serve(authenticated: Boolean = true) {
            setupApplication(
                extension = { if (authenticated) authenticateAs(userId) else rejectEveryToken() },
                diModule = module {
                    single { setBusinessLogo }
                    single { deleteBusinessLogo }
                    single { getBusinessLogo }
                },
                routeUnderTest = { businessLogo() },
            )
        }

        fun failToSet(error: Throwable) {
            coEvery { setBusinessLogo(userId, businessId, any()) } returns Result.failure(error)
        }
    }

    @Test
    fun `should set the logo and answer where to load it from`() = routeTest {
        given()
        val fixture = SutFixture()
        val logo = BusinessLogo.stub(fixture.businessId)
        coEvery { fixture.setBusinessLogo(fixture.userId, fixture.businessId, fixture.image) } returns
            Result.success(logo)
        with(fixture) { serve() }

        whenn()
        val response = createTestClient().put(fixture.logoResource()) { setBody(BusinessLogoRequest(fixture.image)) }

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertEquals(logo, response.body<BusinessLogo>())
    }

    @Test
    fun `should answer 422 with its own code for every rejected image`() = routeTest {
        given()
        val fixture = SutFixture()
        val errors: List<BusinessError> = listOf(
            SetBusinessLogo.Error.FileTooLarge(),
            SetBusinessLogo.Error.FormatUnsupported(),
            SetBusinessLogo.Error.NotSquare(),
            SetBusinessLogo.Error.DimensionsTooLarge(),
        )
        with(fixture) { serve() }
        val client = createTestClient()

        whenn()
        val answers = errors.map { error ->
            fixture.failToSet(error)
            val response = client.put(fixture.logoResource()) { setBody(BusinessLogoRequest(fixture.image)) }
            response.status to response.body<SimpleServerError>().errorCode
        }

        then()
        assertEquals(
            listOf(
                HttpStatusCode.UnprocessableEntity to BusinessErrorCodes.BUSINESS_LOGO_FILE_TOO_LARGE,
                HttpStatusCode.UnprocessableEntity to BusinessErrorCodes.BUSINESS_LOGO_FORMAT_UNSUPPORTED,
                HttpStatusCode.UnprocessableEntity to BusinessErrorCodes.BUSINESS_LOGO_NOT_SQUARE,
                HttpStatusCode.UnprocessableEntity to BusinessErrorCodes.BUSINESS_LOGO_DIMENSIONS_TOO_LARGE,
            ),
            answers,
        )
    }

    @Test
    fun `should answer 404 when the caller may not update the business`() = routeTest {
        given()
        val fixture = SutFixture()
        fixture.failToSet(Error.OperationNotAllowed())
        coEvery { fixture.deleteBusinessLogo(fixture.userId, fixture.businessId) } returns
            Result.failure(Error.OperationNotAllowed())
        with(fixture) { serve() }

        whenn()
        val client = createTestClient()
        val statuses = listOf(
            client.put(fixture.logoResource()) { setBody(BusinessLogoRequest(fixture.image)) }.status,
            client.delete(fixture.logoResource()).status,
        )

        then()
        assertEquals(List(2) { HttpStatusCode.NotFound }, statuses)
    }

    @Test
    fun `should remove the logo`() = routeTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.deleteBusinessLogo(fixture.userId, fixture.businessId) } returns Result.success(Unit)
        with(fixture) { serve() }

        whenn()
        val response = createTestClient().delete(fixture.logoResource())

        then()
        assertEquals(HttpStatusCode.NoContent, response.status)
    }

    @Test
    fun `should require a signed-in caller to set or remove the logo`() = routeTest {
        given()
        val fixture = SutFixture()
        with(fixture) { serve(authenticated = false) }

        whenn()
        val client = createTestClient()
        val statuses = listOf(
            client.put(fixture.logoResource()) { setBody(BusinessLogoRequest(fixture.image)) }.status,
            client.delete(fixture.logoResource()).status,
        )

        then()
        assertEquals(List(2) { HttpStatusCode.Unauthorized }, statuses)
    }

    @Test
    fun `should serve the logo to anyone, revalidated when no version is asked for`() = routeTest {
        given()
        val fixture = SutFixture()
        val logo = LogoImage(LogoFormat.PNG, byteArrayOf(7, 8, 9))
        coEvery { fixture.getBusinessLogo(fixture.businessId) } returns Result.success(logo)
        with(fixture) { serve(authenticated = false) }

        whenn()
        val response = createTestClient().get(fixture.logoResource())

        then()
        assertEquals(HttpStatusCode.OK, response.status)
        assertArrayEquals(logo.bytes, response.bodyAsBytes())
        assertEquals("image/png", response.headers[HttpHeaders.ContentType])
        assertEquals("\"${logo.version()}\"", response.headers[HttpHeaders.ETag])
        assertEquals("public, no-cache", response.headers[HttpHeaders.CacheControl])
        assertEquals("nosniff", response.headers["X-Content-Type-Options"])
        assertEquals("cross-origin", response.headers["Cross-Origin-Resource-Policy"])
    }

    @Test
    fun `should let the logo be cached for good when its current version is asked for`() = routeTest {
        given()
        val fixture = SutFixture()
        val logo = LogoImage(LogoFormat.JPEG, byteArrayOf(7, 8, 9))
        coEvery { fixture.getBusinessLogo(fixture.businessId) } returns Result.success(logo)
        with(fixture) { serve(authenticated = false) }

        whenn()
        val client = createTestClient()
        val current = client.get(fixture.logoResource(version = logo.version()))
        val outdated = client.get(fixture.logoResource(version = "0000000000000000"))

        then()
        assertEquals("image/jpeg", current.headers[HttpHeaders.ContentType])
        assertEquals("public, max-age=31536000, immutable", current.headers[HttpHeaders.CacheControl])
        assertEquals("public, no-cache", outdated.headers[HttpHeaders.CacheControl])
    }

    @Test
    fun `should answer 304 when the caller already has the current logo`() = routeTest {
        given()
        val fixture = SutFixture()
        val logo = LogoImage(LogoFormat.PNG, byteArrayOf(7, 8, 9))
        coEvery { fixture.getBusinessLogo(fixture.businessId) } returns Result.success(logo)
        with(fixture) { serve(authenticated = false) }

        whenn()
        val response = createTestClient().get(fixture.logoResource()) {
            header(HttpHeaders.IfNoneMatch, "\"${logo.version()}\"")
        }

        then()
        assertEquals(HttpStatusCode.NotModified, response.status)
        assertEquals(0, response.bodyAsBytes().size)
        assertEquals("\"${logo.version()}\"", response.headers[HttpHeaders.ETag])
    }

    @Test
    fun `should answer 404 when the business has no logo`() = routeTest {
        given()
        val fixture = SutFixture()
        coEvery { fixture.getBusinessLogo(fixture.businessId) } returns Result.failure(GetBusinessLogo.Error.NotFound())
        with(fixture) { serve(authenticated = false) }

        whenn()
        val response = createTestClient().get(fixture.logoResource())

        then()
        assertEquals(HttpStatusCode.NotFound, response.status)
        assertEquals(BusinessErrorCodes.BUSINESS_LOGO_NOT_FOUND, response.body<SimpleServerError>().errorCode)
    }
}

private fun Application.authenticateAs(userId: Uuid) {
    install(Authentication) {
        provider {
            authenticate { it.principal(AppPrincipal(Uuid.random(), userId, Uuid.random())) }
        }
    }
}

private fun Application.rejectEveryToken() {
    install(Authentication) { bearer { authenticate { null } } }
}
