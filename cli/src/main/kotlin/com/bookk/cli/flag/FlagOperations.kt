package com.bookk.cli.flag

import com.bookk.cli.Environment
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorQuestions

internal class FlagOperations(environment: Environment, flags: FeatureFlags, console: Console) {
    val list = ListFlags(flags, console)
    val set = SetFlag(environment, flags, OperatorQuestions(console), console)
}
