package com.bookk.business.microservice.route.api

import com.bookk.business.domain.api.business.entity.LogoImage
import com.bookk.business.domain.api.business.operation.DeleteBusinessLogo
import com.bookk.business.domain.api.business.operation.GetBusinessLogo
import com.bookk.business.domain.api.business.operation.SetBusinessLogo
import com.bookk.business.domain.impl.di.BusinessScope
import com.bookk.business.microservice.route.BusinessRouting.Api
import com.bookk.business.microservice.route.api.model.BusinessLogoRequest
import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.resources.delete
import io.ktor.server.resources.get
import io.ktor.server.resources.put
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import io.ktor.server.routing.RoutingCall
import io.ktor.server.routing.application

internal fun Route.businessLogo() {
    /**
     * Download business logo
     *
     * Summary: Download business logo
     * Description: The business's logo image, PNG or JPEG as its content type says, for anyone and without sign-in, so a page can show it in a plain image tag. nginx allows 60 downloads a minute per address, with a burst of 100. Load it from the path in the business's logo, which carries the logo's version. When the version asked for is the current one the image may be cached for a year, otherwise it is sent with no-cache. The ETag is the version in quotes, a request whose If-None-Match holds it gets 304
     * Tag: business
     * Response: 200 image/png The logo image, image/png or image/jpeg
     * Response: 304 The caller already has the current logo
     * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Download business logo errors<br>BUSINESS_LOGO_NOT_FOUND (200069) The business has no logo
     * Response: 429 Too many downloads from this address
     */
    get<Api.Business.Id.Logo> { path ->
        val getBusinessLogo by application.injectScoped<GetBusinessLogo>(BusinessScope)

        getBusinessLogo(path.parent.id)
            .onSuccess { call.respondLogo(it, path.version) }
            .onFailure { call.respondWith(Result.failure<Unit>(it)) }
    }
    authenticate {
        /**
         * Set business logo
         *
         * Summary: Set business logo
         * Description: Set or replace the business's logo, with the business update permission. The image must be a square PNG or JPEG of at most 256 by 256 pixels and 200 KB, the format is read from the file itself. The server stores a re-encoded copy without the file's metadata, such as a photo's location, so the stored bytes and the version differ from the upload. Every business read then carries the logo's path and version
         * Tag: business
         * Security: jwt
         * Body: application/x-protobuf [com.bookk.business.microservice.route.api.model.BusinessLogoRequest]
         * Response: 200 application/x-protobuf [com.bookk.business.domain.api.business.entity.BusinessLogo] Where to load the new logo from, and its version
         * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] The business does not exist or the caller may not update it
         * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Set business logo errors<br>BUSINESS_LOGO_FILE_TOO_LARGE (200065) The logo file must be at most 200 KB<br>BUSINESS_LOGO_FORMAT_UNSUPPORTED (200066) The logo must be a PNG or JPEG image<br>BUSINESS_LOGO_NOT_SQUARE (200067) The logo must be square<br>BUSINESS_LOGO_DIMENSIONS_TOO_LARGE (200068) The logo must be at most 256 by 256 pixels
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         * See: docs/operations/business/set-business-logo.md
         */
        put<Api.Business.Id.Logo> { path ->
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val body = call.receive<BusinessLogoRequest>()
            val setBusinessLogo by application.injectScoped<SetBusinessLogo>(BusinessScope)

            call.respondWith(setBusinessLogo(principal.userId, path.parent.id, body.image))
        }
        /**
         * Remove business logo
         *
         * Summary: Remove business logo
         * Description: Remove the business's logo, with the business update permission. Business reads then carry no logo. Removing when there is no logo changes nothing
         * Tag: business
         * Security: jwt
         * Response: 204 application/x-protobuf No content
         * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] The business does not exist or the caller may not update it
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         * See: docs/operations/business/delete-business-logo.md
         */
        delete<Api.Business.Id.Logo> { path ->
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val deleteBusinessLogo by application.injectScoped<DeleteBusinessLogo>(BusinessScope)

            call.respondWith(deleteBusinessLogo(principal.userId, path.parent.id))
        }
    }
}

private suspend fun RoutingCall.respondLogo(logo: LogoImage, requestedVersion: String?) {
    val version = logo.version()
    val entityTag = "\"$version\""
    response.header(HttpHeaders.ETag, entityTag)
    response.header(HttpHeaders.CacheControl, cacheControl(isCurrent = requestedVersion == version))
    response.header(CONTENT_TYPE_OPTIONS, "nosniff")
    response.header(CROSS_ORIGIN_RESOURCE_POLICY, "cross-origin")
    if (request.headers[HttpHeaders.IfNoneMatch].matches(entityTag)) {
        respond(HttpStatusCode.NotModified)
    } else {
        respondBytes(logo.bytes, ContentType.parse(logo.format.contentType))
    }
}

private fun cacheControl(isCurrent: Boolean): String {
    return if (isCurrent) "public, max-age=31536000, immutable" else "public, no-cache"
}

private fun String?.matches(entityTag: String): Boolean {
    val tags = this
        ?.split(",")
        ?.map { it.trim().removePrefix("W/") }
        .orEmpty()
    return entityTag in tags || "*" in tags
}

private const val CONTENT_TYPE_OPTIONS = "X-Content-Type-Options"
private const val CROSS_ORIGIN_RESOURCE_POLICY = "Cross-Origin-Resource-Policy"
