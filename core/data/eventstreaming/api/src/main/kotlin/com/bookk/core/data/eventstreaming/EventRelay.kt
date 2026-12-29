package com.bookk.core.data.eventstreaming

import kotlinx.coroutines.CoroutineScope

interface EventRelay {
    fun start(scope: CoroutineScope)
}
