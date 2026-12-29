package com.bookk.core.collections

inline fun <T> List<T>.onEmpty(action: () -> Unit): List<T> {
    if (isEmpty()) action()
    return this
}

inline fun <T> List<T>.onNotEmpty(action: (List<T>) -> Unit): List<T> {
    if (isNotEmpty()) action(this)
    return this
}

inline fun <T> List<T>.forEachReturning(action: (T) -> Unit): List<T> {
    forEach(action)
    return this
}
