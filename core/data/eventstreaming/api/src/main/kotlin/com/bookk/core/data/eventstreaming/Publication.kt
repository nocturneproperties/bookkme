package com.bookk.core.data.eventstreaming

interface Publication {
    val isFinished: Boolean

    suspend fun awaitSettled(): Boolean

    object Settled : Publication {
        override val isFinished: Boolean = true

        override suspend fun awaitSettled(): Boolean {
            return true
        }
    }

    object Undelivered : Publication {
        override val isFinished: Boolean = true

        override suspend fun awaitSettled(): Boolean {
            return false
        }
    }

    class Rejected(val error: Throwable) : Publication {
        override val isFinished: Boolean = true

        override suspend fun awaitSettled(): Boolean {
            return false
        }
    }
}
