package com.bookk.cli.account

import com.bookk.cli.CommandRefused
import com.bookk.cli.system.Console

internal class OperatorQuestions(private val console: Console) {

    fun email(): String {
        val email = console.askHidden("  Email (hidden)   ")?.trim().orEmpty()
        if ("@" !in email) throw CommandRefused("That isn't an email address. Nothing was changed.")
        return email
    }

    fun requestNumber(given: Int?): Int {
        val number = given ?: console.ask("  Request number   ")?.trim()?.toIntOrNull()
        if (number == null || number !in REQUEST_NUMBERS) {
            throw CommandRefused("Every change needs the number of its request, such as 142. Nothing was changed.")
        }
        return number
    }

    private companion object {
        val REQUEST_NUMBERS = 1..999_999_999
    }
}
