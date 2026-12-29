package com.bookk.core.data.eventstreaming

import kotlinx.coroutines.CoroutineScope

interface EventMonitor {
    fun start(scope: CoroutineScope)
}
