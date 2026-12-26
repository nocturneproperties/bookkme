package com.bookk.cli.ansible

internal interface Playbooks {
    fun check(playbook: Playbook): Int

    fun apply(playbook: Playbook, question: String, hasPreview: Boolean = true): Int

    fun run(playbook: Playbook): Int
}
