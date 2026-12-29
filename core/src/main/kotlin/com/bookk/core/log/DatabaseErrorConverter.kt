package com.bookk.core.log

import ch.qos.logback.classic.pattern.ThrowableProxyConverter
import ch.qos.logback.classic.spi.IThrowableProxy
import ch.qos.logback.classic.spi.ThrowableProxy
import java.sql.SQLException

class DatabaseErrorConverter : ThrowableProxyConverter() {

    override fun throwableProxyToString(tp: IThrowableProxy): String {
        return super.throwableProxyToString(SafeThrowableProxy(tp))
    }

    private class SafeThrowableProxy(
        private val original: IThrowableProxy,
        private val isUnderDatabaseError: Boolean = false,
    ) : IThrowableProxy by original {

        override fun getMessage(): String? {
            return if (isUnderDatabaseError || comesFromDatabase()) LEFT_OUT else original.message
        }

        override fun getCause(): IThrowableProxy? {
            return original.cause?.let(::nested)
        }

        override fun getSuppressed(): Array<IThrowableProxy> {
            return original.suppressed.orEmpty().map(::nested).toTypedArray()
        }

        private fun nested(error: IThrowableProxy): IThrowableProxy {
            return SafeThrowableProxy(error, isUnderDatabaseError || original.isDatabaseError())
        }

        private fun comesFromDatabase(): Boolean {
            return generateSequence(original) { it.cause }
                .take(MAX_CAUSES)
                .any { it.isDatabaseError() }
        }

        private fun IThrowableProxy.isDatabaseError(): Boolean {
            return (this as? ThrowableProxy)?.throwable is SQLException
        }
    }

    private companion object {
        const val LEFT_OUT = "<left out, a database error>"
        const val MAX_CAUSES = 20
    }
}
