package com.bookk.core.domain.entity

open class BusinessError(
    val statusCode: Int,
    val code: Int,
    override val message: String,
) : Throwable() {

    open fun toServerError(): Any {
        return SimpleServerError(code, message)
    }

    protected fun readResolve(): Any = this
}
