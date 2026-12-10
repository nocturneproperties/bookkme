package com.bookk.appointments.domain.impl.operation

import com.auth0.jwt.exceptions.TokenExpiredException
import com.auth0.jwt.interfaces.DecodedJWT
import com.bookk.appointments.domain.api.entity.BookingQuoteError
import com.bookk.appointments.domain.api.entity.RequestedService
import com.bookk.server.business.client.api.QuoteClaims
import library.signing.TokenValidatorFactory
import library.signing.ValidationType
import org.joda.money.Money
import kotlin.time.Duration
import kotlin.uuid.Uuid

internal data class QuoteOffer(
    val businessId: String,
    val serviceCounts: Map<Uuid, Int>,
    val total: String,
    val duration: String,
)

internal class BookingQuoteVerifier(private val tokenValidatorFactory: TokenValidatorFactory) {

    fun verify(businessId: Uuid, services: List<RequestedService>, offerToken: String): QuoteOffer {
        val offer = decode(verifiedToken(offerToken)) ?: throw BookingQuoteError.ServicesSignatureMiss()
        if (!offer.matches(businessId, services)) throw BookingQuoteError.ServicesSignatureMiss()
        return offer
    }

    fun verifyOfferUnchanged(offer: QuoteOffer, totalAmount: Money, duration: Duration) {
        if (totalAmount != Money.parse(offer.total)) throw BookingQuoteError.PriceChanged()
        if (duration != Duration.parse(offer.duration)) throw BookingQuoteError.DurationChanged()
    }

    private fun verifiedToken(offerToken: String): DecodedJWT {
        try {
            return tokenValidatorFactory.forType(ValidationType.SERVICE_QUOTE).verifier.verify(offerToken)
        } catch (_: TokenExpiredException) {
            throw BookingQuoteError.OfferExpired()
        } catch (_: Exception) {
            throw BookingQuoteError.ServicesSignatureMiss()
        }
    }

    private fun decode(token: DecodedJWT): QuoteOffer? = runCatching {
        QuoteOffer(
            businessId = token.getClaim(QuoteClaims.CLAIM_BUSINESS_ID).asString(),
            serviceCounts = QuoteClaims.decodeServiceCounts(
                token.getClaim(QuoteClaims.CLAIM_SERVICES).asList(String::class.java),
            ),
            total = token.getClaim(QuoteClaims.CLAIM_TOTAL).asString(),
            duration = token.getClaim(QuoteClaims.CLAIM_DURATION).asString(),
        )
    }.getOrNull()

    private fun QuoteOffer.matches(businessId: Uuid, services: List<RequestedService>): Boolean =
        services.associate { it.serviceId to it.count } == serviceCounts && businessId.toString() == this.businessId
}
