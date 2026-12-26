package com.bookk.cli

import com.github.ajalt.clikt.core.CliktError

internal class CommandRefused(message: String) : CliktError(message)
