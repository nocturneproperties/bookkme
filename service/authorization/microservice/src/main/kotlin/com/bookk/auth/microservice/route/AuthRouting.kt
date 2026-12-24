package com.bookk.auth.microservice.route

import io.ktor.resources.Resource
import kotlin.uuid.Uuid

object AuthRouting {
    @Resource("api")
    class Api {
        @Resource("/internal")
        class Internal(val parent: Api = Api()) {
            @Resource("/export")
            class Export(val parent: Internal = Internal()) {
                @Resource("/auth/{userId}")
                class Account(val parent: Export = Export(), val userId: Uuid)
            }

            @Resource("/account-deletion/{userId}")
            class AccountDeletion(val parent: Internal = Internal(), val userId: Uuid)
        }

        @Resource("/auth")
        class Auth(val parent: Api = Api()) {

            @Resource("/healthcheck")
            class HealthCheck(val parent: Auth = Auth())

            @Resource("/sign_in")
            class SignIn(val parent: Auth = Auth())

            @Resource("/sign_up")
            class SignUp(val parent: Auth = Auth())

            @Resource("/telegram")
            class Telegram(val parent: Auth = Auth()) {
                @Resource("/sign_in")
                class SignIn(val parent: Telegram = Telegram())

                @Resource("/confirm_action")
                class ConfirmAction(val parent: Telegram = Telegram()) {
                    @Resource("/start")
                    class Start(val parent: ConfirmAction = ConfirmAction())
                }
            }

            @Resource("/demo")
            class Demo(val parent: Auth = Auth()) {
                @Resource("/upgrade/challenge")
                class UpgradeChallenge(val parent: Demo = Demo())

                @Resource("/upgrade")
                class Upgrade(val parent: Demo = Demo())
            }

            @Resource("/email")
            class Email(val parent: Auth = Auth()) {
                @Resource("/confirm")
                class Confirm(val parent: Email = Email())
            }

            @Resource("/passkey")
            class PassKey(val parent: Auth = Auth()) {
                @Resource("/sign_in/test")
                class SignInTest(val parent: PassKey = PassKey())

                @Resource("/sign_in/challenge")
                class SignInChallenge(val parent: PassKey = PassKey())

                @Resource("/sign_up/challenge")
                class SignUpChallenge(val parent: PassKey = PassKey())

                @Resource("/add/challenge")
                class AddChallenge(val parent: PassKey = PassKey())

                @Resource("/add/finish")
                class AddFinish(val parent: PassKey = PassKey())

                @Resource("/confirm_action")
                class ConfirmAction(val parent: PassKey = PassKey())

                @Resource("{id}")
                class Id(val parent: PassKey = PassKey(), val id: Uuid)
            }

            @Resource("/recovery")
            class Recovery(val parent: Auth = Auth()) {
                @Resource("/start")
                class Start(val parent: Recovery = Recovery())

                @Resource("/challenge")
                class Challenge(val parent: Recovery = Recovery())

                @Resource("/finish")
                class Finish(val parent: Recovery = Recovery())
            }

            @Resource("/refresh")
            class Refresh(val parent: Auth = Auth())

            @Resource("/session")
            class SignOut(val parent: Auth = Auth())

            @Resource("/cache_key")
            class CacheKey(val parent: Auth = Auth())

            @Resource("/account")
            class Account(val parent: Auth = Auth()) {
                @Resource("/deletion")
                class Deletion(val parent: Account = Account())
            }
        }
    }
}
