package com.bookk.billing.domain.impl.appstore

import com.apple.itunes.storekit.client.APIError
import com.apple.itunes.storekit.client.APIException
import com.apple.itunes.storekit.model.Environment
import com.apple.itunes.storekit.model.LastTransactionsItem
import com.apple.itunes.storekit.verification.SignedDataVerifier
import com.apple.itunes.storekit.verification.VerificationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.Logger
import org.slf4j.LoggerFactory

internal class AppStoreServer(
    private val environment: Environment,
    private val apiClient: AppStoreApiClient,
    private val verifier: SignedDataVerifier,
) {

    fun verifyPurchase(signedTransaction: String): AppStorePurchase? {
        return try {
            val transaction = verifier.verifyAndDecodeTransaction(signedTransaction)
            AppStorePurchase(
                id = AppStoreSubscriptionId(environment, transaction.originalTransactionId),
                productId = transaction.productId,
            )
        } catch (_: VerificationException) {
            null
        }
    }

    suspend fun findSubscription(originalTransactionId: String): AppStoreSubscription? = withContext(Dispatchers.IO) {
        getLastTransactions(originalTransactionId)
            .firstOrNull { it.originalTransactionId == originalTransactionId }
            ?.let { verify(it) }
    }

    private fun getLastTransactions(originalTransactionId: String): List<LastTransactionsItem> {
        return try {
            apiClient
                .getAllSubscriptionStatuses(originalTransactionId, null)
                .data
                .orEmpty()
                .flatMap { it.lastTransactions.orEmpty() }
        } catch (e: APIException) {
            if (e.apiError in NOT_FOUND) return emptyList()

            logRefusal(e)
            throw e
        }
    }

    private fun logRefusal(refusal: APIException) {
        logger.warn("App Store refused a request with HTTP ${refusal.httpStatusCode}, error ${refusal.rawApiError}")
    }

    private fun verify(item: LastTransactionsItem): AppStoreSubscription {
        return AppStoreSubscription(
            status = requireNotNull(item.status) { "Unknown App Store subscription status" },
            transaction = verifier.verifyAndDecodeTransaction(item.signedTransactionInfo),
            renewalInfo = verifier.verifyAndDecodeRenewalInfo(item.signedRenewalInfo),
        )
    }

    private companion object {
        val logger: Logger = LoggerFactory.getLogger(AppStoreServer::class.java)
        val NOT_FOUND = setOf(
            APIError.ACCOUNT_NOT_FOUND,
            APIError.ORIGINAL_TRANSACTION_ID_NOT_FOUND,
            APIError.TRANSACTION_ID_NOT_FOUND,
        )
    }
}
