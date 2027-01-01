package com.bookk.billing.domain.impl.appstore

import com.apple.itunes.storekit.client.AppStoreServerAPIClient
import com.apple.itunes.storekit.client.BearerTokenAuthenticator
import com.apple.itunes.storekit.model.Environment
import okhttp3.Call
import okhttp3.Request
import okhttp3.Response

internal class AppStoreApiClient(
    authenticator: BearerTokenAuthenticator,
    environment: Environment,
    private val httpClient: Call.Factory,
) : AppStoreServerAPIClient(authenticator, environment) {

    override fun getResponse(request: Request): Response {
        return httpClient.newCall(request).execute()
    }
}
