package com.bookk.cli.ansible

internal data class PlaybookRun(val playbook: String, val isCheck: Boolean, val tags: String?)
