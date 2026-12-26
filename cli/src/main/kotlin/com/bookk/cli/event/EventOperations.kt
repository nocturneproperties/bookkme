package com.bookk.cli.event

import com.bookk.cli.Environment
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorQuestions

internal class EventOperations(environment: Environment, events: ParkedEvents, console: Console) {
    val list = ListParkedEvents(events, console)
    val replay = ReplayParkedEvents(environment, events, OperatorQuestions(console), console)
}
