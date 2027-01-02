package com.bookk.billing.domain.impl.appstore

import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

internal class FakeAppStore {

    val requests = mutableListOf<Request>()

    val httpClient: Call.Factory = OkHttpClient.Builder()
        .addInterceptor { chain -> answer(chain.request()) }
        .build()

    private var status = 200
    private var body = """{"data":[]}"""

    fun answersWith(vararg groups: List<LastTransaction>) {
        status = 200
        body = groups.joinToString(prefix = """{"data":[""", postfix = "]}") { group ->
            group.joinToString(prefix = """{"lastTransactions":[""", postfix = "]}") { it.toJson() }
        }
    }

    fun refusesWith(httpStatus: Int, errorCode: Long) {
        status = httpStatus
        body = """{"errorCode":$errorCode,"errorMessage":"Refused"}"""
    }

    private fun answer(request: Request): Response {
        requests += request
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(status)
            .message("")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()
    }

    class LastTransaction(
        private val originalTransactionId: String,
        private val status: Int,
        private val signedTransaction: String,
        private val signedRenewalInfo: String,
    ) {
        fun toJson(): String {
            return """{"originalTransactionId":"$originalTransactionId","status":$status,""" +
                """"signedTransactionInfo":"$signedTransaction","signedRenewalInfo":"$signedRenewalInfo"}"""
        }
    }
}
