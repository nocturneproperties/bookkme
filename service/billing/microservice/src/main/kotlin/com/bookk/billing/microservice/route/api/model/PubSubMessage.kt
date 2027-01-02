package com.bookk.billing.microservice.route.api.model

import kotlinx.serialization.Serializable

@Serializable
internal class PubSubMessage(val data: String)
