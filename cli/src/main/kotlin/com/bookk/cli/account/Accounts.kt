package com.bookk.cli.account

import com.bookk.cli.CommandRefused
import com.bookk.cli.access.OperationsServer
import java.time.Instant

internal class Accounts(private val server: OperationsServer) {

    fun requireReady(changes: Boolean) {
        if (changes) server.requireChangesAllowed()
        server.requireReady()
    }

    fun find(email: String): Account {
        return Account.of(server.send("account-find", mapOf("email" to email)))
    }

    fun hold(change: AccountChange) {
        val account = Account.of(server.send("account-hold", change.fields()))
        if (!account.isOnHold) {
            throw CommandRefused("The server says that the account isn't on hold. Look at the account again.")
        }
    }

    fun release(change: AccountChange) {
        val account = Account.of(server.send("account-release", change.fields()))
        if (account.isOnHold) {
            throw CommandRefused("The server says that the account is still on hold. Look at the account again.")
        }
    }

    fun scheduleErasure(change: AccountChange) {
        val account = Account.of(server.send("account-erase", change.fields()))
        if (!account.isDeletionPending) {
            throw CommandRefused("The server says that no deletion is requested. Look at the account again.")
        }
    }

    fun cancelDeletion(change: AccountChange) {
        val account = Account.of(server.send("account-keep", change.fields()))
        if (account.isDeletionPending) {
            throw CommandRefused("The server says that the deletion goes on. Look at the account again.")
        }
    }

    fun eraseNow(change: AccountChange, businesses: Int) {
        val answer = server.send("account-erase-now", change.fields() + ("businesses" to "$businesses"))
        if (answer["requested"] != "1") {
            throw CommandRefused("The server says that no erasure is requested. Look at the account again.")
        }
    }

    fun openRecovery(change: AccountChange, hours: Int): Instant {
        val answer = server.send("recovery-open", change.fields() + ("hours" to "$hours"))
        return Account.of(answer).recoveryUntil
            ?: throw CommandRefused("The server says that recovery is still closed. Look at the account again.")
    }

    fun closeRecovery(change: AccountChange) {
        val account = Account.of(server.send("recovery-close", change.fields()))
        if (account.recoveryUntil != null) {
            throw CommandRefused("The server says that recovery is still open. Look at the account again.")
        }
    }

    fun countWaiting(): Int {
        return server.send("recovery-count").number("waiting")
    }

    fun announceRecovery(request: Int, expected: Int): Int {
        val fields = mapOf("request" to "$request", "expected" to "$expected")
        return server.send("recovery-announce", fields).number("requested")
    }

    private fun Map<String, String>.number(name: String): Int {
        return get(name)?.toIntOrNull() ?: throw CommandRefused("The server's answer has no number of accounts.")
    }
}
