package com.bookk.core.data.eventstreaming.impl

import com.bookk.core.data.eventstreaming.PersonalEvent
import kotlin.reflect.KClass
import kotlin.reflect.KType

internal fun KType.isPersonalEvent(): Boolean {
    return PersonalEvent::class.java.isAssignableFrom((classifier as KClass<*>).java)
}
