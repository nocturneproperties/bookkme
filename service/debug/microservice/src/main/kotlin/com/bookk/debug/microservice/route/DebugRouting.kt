package com.bookk.debug.microservice.route

import io.ktor.resources.Resource

object DebugRouting {
    @Resource("/api/debug")
    class Api {
        @Resource("/sign_in")
        class SignIn(val parent: Api = Api())
    }
}
