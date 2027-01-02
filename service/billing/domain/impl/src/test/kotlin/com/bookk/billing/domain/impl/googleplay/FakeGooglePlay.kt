package com.bookk.billing.domain.impl.googleplay

import com.google.api.client.http.LowLevelHttpRequest
import com.google.api.client.testing.http.MockHttpTransport
import com.google.api.client.testing.http.MockLowLevelHttpRequest
import com.google.api.client.testing.http.MockLowLevelHttpResponse

internal class FakeGooglePlay {

    val requests = mutableListOf<Request>()

    val httpTransport = object : MockHttpTransport() {
        override fun buildRequest(method: String, url: String): LowLevelHttpRequest {
            return FakeRequest(method, url)
        }
    }

    private var status = 200
    private var body = "{}"
    private var acknowledgementStatus = 204

    fun answersWith(subscription: String) {
        status = 200
        body = subscription
    }

    fun refusesWith(httpStatus: Int, reason: String) {
        status = httpStatus
        body = """{"error":{"code":$httpStatus,"message":"Refused","errors":[{"reason":"$reason"}]}}"""
    }

    fun refusesAcknowledgementWith(httpStatus: Int) {
        acknowledgementStatus = httpStatus
    }

    class Request(
        val method: String,
        val url: String,
        val authorization: String?,
        val connectTimeout: Int,
        val readTimeout: Int,
    )

    private inner class FakeRequest(private val method: String, private val target: String) :
        MockLowLevelHttpRequest(target) {

        private var connectTimeout = 0
        private var readTimeout = 0

        override fun setTimeout(connectTimeout: Int, readTimeout: Int) {
            this.connectTimeout = connectTimeout
            this.readTimeout = readTimeout
        }

        override fun execute(): MockLowLevelHttpResponse {
            if (target == TOKEN_URL) return jsonResponse(200, ACCESS_TOKEN)
            val authorization = getFirstHeaderValue("Authorization")
            requests += Request(method, target, authorization, connectTimeout, readTimeout)
            return if (method == "POST") {
                jsonResponse(acknowledgementStatus, "")
            } else {
                jsonResponse(status, body)
            }
        }

        private fun jsonResponse(status: Int, content: String): MockLowLevelHttpResponse {
            return MockLowLevelHttpResponse()
                .setStatusCode(status)
                .setContentType("application/json; charset=UTF-8")
                .setContent(content)
        }
    }

    private companion object {
        const val TOKEN_URL = "https://oauth2.googleapis.com/token"
        const val ACCESS_TOKEN = """{"access_token":"test-access","expires_in":3600,"token_type":"Bearer"}"""
    }
}
