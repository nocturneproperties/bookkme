package com.bookk.cli.dev

import com.bookk.cli.CommandRefused

internal object PhoneAddress {
    private val PATTERN = Regex("""(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})""")
    private val BYTE = 0..255

    fun require(text: String): String {
        val numbers = PATTERN.matchEntire(text.trim())?.destructured?.toList()?.map(String::toInt).orEmpty()
        if (!isPrivate(numbers)) {
            throw CommandRefused(
                "'${text.trim()}' isn't the address of a phone on your network, such as 192.168.1.16. " +
                    "No proxy was started. Name it with 'bookkme dev proxy --phone <address>'.",
            )
        }
        return numbers.joinToString(".")
    }

    private fun isPrivate(numbers: List<Int>): Boolean {
        if (numbers.isEmpty() || numbers.any { it !in BYTE }) return false
        val (first, second) = numbers
        return first == 10 || (first == 172 && second in 16..31) || (first == 192 && second == 168)
    }
}
