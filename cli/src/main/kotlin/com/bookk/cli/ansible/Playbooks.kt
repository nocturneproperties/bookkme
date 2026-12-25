package com.bookk.cli.ansible

internal interface Playbooks {
    fun run(run: PlaybookRun): Int
}
