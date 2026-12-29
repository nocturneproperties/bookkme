package com.bookk.core.data.eventstreaming.impl.embedded

internal sealed interface ReceiveResult {
    data object Settled : ReceiveResult

    class RetryLater(val dltEvent: EmbeddedDltEvent) : ReceiveResult
}
