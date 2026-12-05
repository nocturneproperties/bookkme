package com.bookk.user.microservice.route

import com.bookk.user.microservice.route.api.getCurrentUser
import com.bookk.user.microservice.route.api.getHealthCheck
import com.bookk.user.microservice.route.api.internal.getFounderProfile
import com.bookk.user.microservice.route.api.internal.getUserByEmail
import com.bookk.user.microservice.route.api.internal.getUserById
import com.bookk.user.microservice.route.api.internal.postChangeTelegramUsername
import com.bookk.user.microservice.route.api.internal.postChangeUserEmail
import com.bookk.user.microservice.route.api.internal.postCreateUser
import com.bookk.user.microservice.route.api.internal.postUpgradeDemoProfile
import com.bookk.user.microservice.route.api.legalDocuments
import com.bookk.user.microservice.route.api.patchUser
import com.bookk.user.microservice.route.api.personalDataExport
import io.ktor.server.routing.Routing

fun Routing.userRoute() {
    getHealthCheck()
    getUserById()
    getUserByEmail()
    postCreateUser()
    postChangeUserEmail()
    postChangeTelegramUsername()
    postUpgradeDemoProfile()
    getFounderProfile()
    getCurrentUser()
    patchUser()
    legalDocuments()
    personalDataExport()
}
