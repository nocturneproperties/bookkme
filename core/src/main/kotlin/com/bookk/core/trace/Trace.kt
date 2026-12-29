package com.bookk.core.trace

import kotlinx.coroutines.ThreadContextElement
import kotlinx.coroutines.currentCoroutineContext
import org.slf4j.MDC
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.uuid.Uuid

data class Trace(
    val id: String,
    val step: String,
    val cause: String?,
) : AbstractCoroutineContextElement(Trace), ThreadContextElement<String?> {

    fun next(step: String): Trace {
        return Trace(id = id, step = step, cause = this.step)
    }

    override fun updateThreadContext(context: CoroutineContext): String? {
        val previous = MDC.get(LOG_KEY)
        MDC.put(LOG_KEY, toString())
        return previous
    }

    override fun restoreThreadContext(context: CoroutineContext, oldState: String?) {
        if (oldState == null) {
            MDC.remove(LOG_KEY)
        } else {
            MDC.put(LOG_KEY, oldState)
        }
    }

    override fun toString(): String {
        return "$id $step ${cause ?: NO_CAUSE}"
    }

    companion object Key : CoroutineContext.Key<Trace> {
        const val LOG_KEY = "trace"
        private const val NO_CAUSE = "-"
        private val TEXT = Regex("([0-9a-f]{32}) ([A-Za-z0-9:._-]{1,100}) ([A-Za-z0-9:._-]{1,100})")

        fun start(step: String): Trace {
            return Trace(id = Uuid.random().toHexString(), step = step, cause = null)
        }

        fun parse(text: String?): Trace? {
            val (id, step, cause) = text?.let(TEXT::matchEntire)?.destructured ?: return null
            return Trace(id = id, step = step, cause = cause.takeUnless { it == NO_CAUSE })
        }

        suspend fun current(): Trace? {
            return currentCoroutineContext()[Trace]
        }
    }
}
