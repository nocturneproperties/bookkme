package com.bookk.cli.legal

internal class NoticeReach(
    val accounts: Int,
    private val email: Int,
    private val emailUnsure: Int,
    private val push: Int,
    private val telegram: Int,
    private val unreached: Int,
) {

    fun describe(): String {
        val unsure = " · and up to $emailUnsure with Telegram sign-in, if they added a real address"
        return "  Concerns   ${accountsText(accounts)}\n" +
            "    email    $email${if (emailUnsure > 0) unsure else ""}\n" +
            "    push     $push\n" +
            "    Telegram $telegram\n" +
            "    none     $unreached without a way to reach them"
    }

    companion object {
        fun accountsText(count: Int): String {
            return if (count == 1) "1 account" else "$count accounts"
        }
    }
}
