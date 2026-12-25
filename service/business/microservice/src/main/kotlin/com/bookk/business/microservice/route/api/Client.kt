package com.bookk.business.microservice.route.api

import com.bookk.business.domain.api.client.entity.ClientRemote
import com.bookk.business.domain.api.client.entity.ClientUpdateModel
import com.bookk.business.domain.api.client.entity.toDetachedClient
import com.bookk.business.domain.api.client.operation.CreateClient
import com.bookk.business.domain.api.client.operation.DeleteClient
import com.bookk.business.domain.api.client.operation.GetClient
import com.bookk.business.domain.api.client.operation.GetClients
import com.bookk.business.domain.api.client.operation.GetClientsByIds
import com.bookk.business.domain.api.client.operation.ImportClients
import com.bookk.business.domain.api.client.operation.UpdateClient
import com.bookk.business.domain.impl.di.BusinessScope
import com.bookk.business.microservice.route.BusinessRouting.Api
import com.bookk.business.microservice.route.api.model.ClientImportEntry
import com.bookk.business.microservice.route.api.model.ClientImportRequest
import com.bookk.business.microservice.route.api.model.ClientsByIdsRequest
import com.bookk.business.microservice.route.api.model.DeleteClientRequest
import com.bookk.core.service.di.injectScoped
import com.bookk.core.service.enity.respondWith
import com.bookk.server.auth.client.AppPrincipal
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.principal
import io.ktor.server.request.receive
import io.ktor.server.resources.delete
import io.ktor.server.resources.get
import io.ktor.server.resources.patch
import io.ktor.server.resources.post
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.application
import library.idempotency.skipIdempotentResponse

fun Route.clientCrud() {
    authenticate {
        /**
         * Import clients
         *
         * Summary: Import clients
         * Description: Create up to 500 detached clients at once, e.g. from the phone book. Valid clients are created, invalid ones or ones whose email already belongs to a client of the business (or to an earlier client of the same import) are skipped and returned in rejected with their position in the request and error code. Once the business reaches its client limit the remaining valid clients are rejected too<br>BUSINESS_CLIENT_NAME_VALIDATION_ERROR (200005) Client name, last name, phone or email is invalid<br>BUSINESS_CLIENT_MISSING_CONTACT_INFO (200025) Client must have a phone, an email or a Telegram username<br>BUSINESS_CLIENT_TELEGRAM_USERNAME_INVALID (200056) Telegram username must be 4 to 32 Latin letters, digits or underscores, with or without a leading @<br>BUSINESS_CLIENT_EXISTS (200004) Client with this email already exists<br>BUSINESS_CLIENTS_LIMIT_REACHED (200046) Business already has the maximum number of clients
         * Tag: business
         * Security: jwt
         * Body: application/x-protobuf [com.bookk.business.microservice.route.api.model.ClientImportRequest]
         * Response: 200 application/x-protobuf [com.bookk.business.domain.api.client.entity.ClientImportResult] Created clients and rejected request positions
         * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] User is not allowed to create clients for this business
         * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Import clients errors<br>BUSINESS_CLIENT_IMPORT_TOO_LARGE (200039) A client import can contain at most 500 clients<br>BUSINESS_CLIENT_EXISTS (200004) A concurrent write took an email of the import, retry it
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         * See: docs/operations/business/import-clients.md
         */
        post<Api.Clients.Import> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val body = call.receive<ClientImportRequest>()
            val importClients by application.injectScoped<ImportClients>(BusinessScope)

            call.respondWith(
                importClients(
                    requestUserId = principal.userId,
                    businessId = it.parent.businessId,
                    clients = body.clients.map(ClientImportEntry::toDetachedClient),
                ),
            )
        }

        /**
         * Create client
         *
         * Summary: Create client
         * Description: Create a new detached client within the business. suspendedAt in the body is ignored, a new client is never suspended. userId in the body is ignored, a client is linked to an app user only by that user's own first booking with the business. telegramUsername is optional and stored without a leading @, a blank one is stored as none. When the client is later linked to an app user, the Telegram username of their profile replaces it, even when the profile has none
         * Tag: business
         * Security: jwt
         * Body: application/x-protobuf [com.bookk.business.domain.api.client.entity.ClientRemote]
         * Response: 200 application/x-protobuf [com.bookk.business.domain.api.client.entity.ClientRemote] Created client entity
         * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] User is not allowed to create clients for this business
         * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Create client errors<br>BUSINESS_CLIENT_EXISTS (200004) Client with this email already exists<br>BUSINESS_CLIENT_NAME_VALIDATION_ERROR (200005) Client name, last name, phone or email is invalid<br>BUSINESS_CLIENT_MISSING_CONTACT_INFO (200025) Client must have a phone, an email or a Telegram username<br>BUSINESS_CLIENT_TELEGRAM_USERNAME_INVALID (200056) Telegram username must be 4 to 32 Latin letters, digits or underscores, with or without a leading @<br>BUSINESS_CLIENTS_LIMIT_REACHED (200046) Business already has the maximum number of clients
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         * See: docs/operations/business/create-client.md
         */
        post<Api.Clients> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val body = call.receive<ClientRemote>()
            val createClient by application.injectScoped<CreateClient>(BusinessScope)

            call.respondWith(
                createClient(
                    requestUserId = principal.userId,
                    businessId = it.businessId,
                    client = body.toDetachedClient(),
                ),
            )
        }

        /**
         * Get clients
         *
         * Summary: Get clients
         * Description: Get one page of the business's clients, newest first. An optional query finds clients whose first or last name starts with every word of the query (each word at least 2 letters, ignoring case, accents and apostrophes, so "ol kov" finds Olena Kovalenko), by their whole email (ignoring case) or by their whole phone (digits only, so spaces, dashes and brackets don't matter); the middle of a name and parts of an email or phone match nothing. Pass limit (1 to 100, default 50) and, for the next page, the previous page's nextCursor as cursor with the same query; the last page has no nextCursor. A searched page can hold fewer clients than limit, even none, and still have a nextCursor, so keep paging until it is absent
         * Tag: business
         * Security: jwt
         * Response: 200 application/x-protobuf [com.bookk.business.domain.api.client.entity.ClientPage] Page of clients
         * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Page errors<br>PAGE_LIMIT_INVALID (900003) Page limit must be from 1 to 100<br>PAGE_CURSOR_INVALID (900004) Page cursor is invalid, start from the first page
         * Response: 403 application/protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business - BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034)
         * Response: 404 application/protobuf [com.bookk.core.domain.entity.SimpleServerError] User is not allowed to read clients of this business
         */
        get<Api.ClientList> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val getClients by application.injectScoped<GetClients>(BusinessScope)

            call.respondWith(
                getClients(
                    requestUserId = principal.userId,
                    businessId = it.businessId,
                    limit = it.limit,
                    cursor = it.cursor,
                    query = it.query,
                ),
            )
        }

        /**
         * Get client
         *
         * Summary: Get client
         * Description: Get one client of the business by id, with the same fields as the client list. Allowed to the owner and to employees who can read clients
         * Tag: business
         * Security: jwt
         * Response: 200 application/x-protobuf [com.bookk.business.domain.api.client.entity.ClientRemote] Client entity
         * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Client not found in this business or deleted, or user is not allowed to read clients of this business<br>BUSINESS_CLIENT_NOT_EXISTS (200006) Client not found
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         */
        get<Api.Clients.Id> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val getClient by application.injectScoped<GetClient>(BusinessScope)

            call.respondWith(
                getClient(
                    requestUserId = principal.userId,
                    businessId = it.parent.businessId,
                    id = it.id,
                ),
            )
        }

        /**
         * Get clients by ids
         *
         * Summary: Get clients by ids
         * Description: Get up to 100 clients of the business at once, with the same fields as the client list, for example the names of the clients an analytics screen shows. Ids with no client in the business (never one, deleted or erased) are left out, a repeated id is returned once, and clients keep the order of their ids in the request. The response is never kept by the idempotency cache, so a repeated Idempotency-Key reads the clients again. Allowed to the owner and to employees who can read clients
         * Tag: business
         * Security: jwt
         * Body: application/x-protobuf [com.bookk.business.microservice.route.api.model.ClientsByIdsRequest]
         * Response: 200 application/protobuf [com.bookk.business.domain.api.client.entity.ClientRemote]+ Clients found
         * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] User is not allowed to read clients of this business
         * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Get clients by ids errors<br>BUSINESS_BULK_READ_TOO_LARGE (200054) At most 100 clients can be read at once
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         */
        post<Api.Clients.Bulk> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val body = call.receive<ClientsByIdsRequest>()
            val getClientsByIds by application.injectScoped<GetClientsByIds>(BusinessScope)

            call.skipIdempotentResponse()
            call.respondWith(
                getClientsByIds(
                    requestUserId = principal.userId,
                    businessId = it.parent.businessId,
                    ids = body.ids,
                ),
            )
        }

        /**
         * Delete client
         *
         * Summary: Delete client
         * Description: Delete client by id and erase them from the business's appointments. Only the owner may delete a client with an account
         * Tag: business
         * Security: jwt
         * Body: application/x-protobuf [com.bookk.business.microservice.route.api.model.DeleteClientRequest]
         * Response: 204 application/x-protobuf Entity deleted
         * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Client not found, or user is not allowed to delete it (a client with an account can be deleted only by the owner)
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Deletion not confirmed, or the caller is suspended<br>BUSINESS_ACTION_CONFIRMATION_INVALID (200040) Confirm deleting the client with your passkey (action confirmation token from POST auth/passkey/confirm_action missing, expired, already used or issued for another client)<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         * See: docs/operations/business/delete-client.md
         */
        delete<Api.Clients.Id> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val confirmationToken = call.receive<DeleteClientRequest>().confirmationToken.orEmpty()
            val deleteClient by application.injectScoped<DeleteClient>(BusinessScope)

            call.respondWith(
                deleteClient(
                    requestUserId = principal.userId,
                    businessId = it.parent.businessId,
                    id = it.id,
                    confirmationToken = confirmationToken,
                ),
            )
        }

        /**
         * Update client
         *
         * Summary: Update client
         * Description: Partially update a client's personal info and notes. Personal info (name, last name, phone, email, Telegram username) can only be changed for non-integrated (detached) clients<br>an integrated client's personal info is synced from its linked user profile, only its description and suspended can be edited. An absent telegramUsername keeps the stored one, a blank one removes it, and the stored value has no leading @. suspended refuses the client's own booking requests at this business (BUSINESS_CLIENT_SUSPENDED 200079) until it is set to false, for clients with and without an account, an absent one keeps the stored value, and staff can still book a suspended client. The client's suspendedAt says since when, null for a client who isn't suspended, and suspending a suspended client again keeps it
         * Tag: business
         * Security: jwt
         * Body: application/x-protobuf [com.bookk.business.domain.api.client.entity.ClientUpdateModel] Non-null fields will be updated
         * Response: 200 application/x-protobuf [com.bookk.business.domain.api.client.entity.ClientRemote] Updated client entity
         * Response: 400 application/x-protobuf Path id does not match body id
         * Response: 404 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Client not found or user is not allowed to update it
         * Response: 422 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Update client errors<br>BUSINESS_CLIENT_EXISTS (200004) Client with this email already exists<br>BUSINESS_CLIENT_NAME_VALIDATION_ERROR (200005) Client name, last name, phone or email is invalid<br>BUSINESS_CLIENT_TELEGRAM_USERNAME_INVALID (200056) Telegram username must be 4 to 32 Latin letters, digits or underscores, with or without a leading @<br>BUSINESS_CLIENT_PERSONAL_INFO_NOT_EDITABLE (200026) Personal info of an integrated client cannot be edited, only its description can
         * Response: 403 application/x-protobuf [com.bookk.core.domain.entity.SimpleServerError] Caller is a suspended employee of this business<br>BUSINESS_EMPLOYEE_ACCESS_SUSPENDED (200034) Your access to this business is suspended
         * See: docs/operations/business/update-client.md
         */
        patch<Api.Clients.Id> {
            val principal = requireNotNull(call.principal<AppPrincipal>())
            val body = call.receive<ClientUpdateModel>()
            val updateClient by application.injectScoped<UpdateClient>(BusinessScope)

            if (it.id != body.id) {
                call.respond(HttpStatusCode.BadRequest, "Invalid request")
            } else {
                call.respondWith(
                    updateClient(
                        requestUserId = principal.userId,
                        businessId = it.parent.businessId,
                        model = body,
                    ),
                )
            }
        }
    }
}
