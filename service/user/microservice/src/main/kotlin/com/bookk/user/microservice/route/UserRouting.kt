package com.bookk.user.microservice.route

import io.ktor.resources.Resource
import kotlin.uuid.Uuid

object UserRouting {
    @Resource("api")
    class Api {
        @Resource("/internal")
        class Internal(val parent: Api = Api()) {
            @Resource("/user")
            class User(val parent: Internal = Internal()) {
                @Resource("/{id}")
                class Id(val parent: User = User(), val id: Uuid)

                @Resource("/email")
                class Email(val parent: User = User())

                @Resource("/{id}/email")
                class ChangeEmail(val parent: User = User(), val id: Uuid)

                @Resource("/{id}/telegram_username")
                class ChangeTelegramUsername(val parent: User = User(), val id: Uuid)

                @Resource("/{id}/demo_upgrade")
                class UpgradeDemoProfile(val parent: User = User(), val id: Uuid)

                @Resource("/{id}/founder")
                class Founder(val parent: User = User(), val id: Uuid)
            }
        }

        @Resource("/user")
        class User(val parent: Api = Api()) {

            @Resource("/healthcheck")
            class HealthCheck(val parent: User = User())

            @Resource("/me")
            class Me(val parent: User = User()) {
                @Resource("/legal")
                class Legal(val parent: Me = Me())
            }

            @Resource("/legal")
            class Legal(val parent: User = User())

            @Resource("/me")
            class Edit(val parent: User = User())

            @Resource("/export")
            class Export(val parent: User = User()) {
                @Resource("/download")
                class Download(val parent: Export = Export())
            }
        }
    }
}
