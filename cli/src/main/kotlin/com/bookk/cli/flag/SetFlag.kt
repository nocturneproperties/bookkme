package com.bookk.cli.flag

import com.bookk.cli.CommandRefused
import com.bookk.cli.Environment
import com.bookk.cli.system.Console
import com.bookk.cli.system.OperatorQuestions

internal class SetFlag(
    private val environment: Environment,
    private val flags: FeatureFlags,
    private val questions: OperatorQuestions,
    private val console: Console,
) {

    operator fun invoke(name: String, isOn: Boolean, request: Int?, onlyCheck: Boolean) {
        flags.requireReady(changes = !onlyCheck)
        val flag = requireChangeable(name, isOn)

        console.show("\n  Found      ${flag.name} · ${flag.description}")
        console.show(describePlan(flag, isOn))
        if (!onlyCheck) change(flag, isOn, questions.requestNumber(request))
    }

    private fun requireChangeable(name: String, isOn: Boolean): FeatureFlag {
        val known = flags.list()
        val flag = known.find { it.name == name } ?: refuseUnknown(name, known)
        if (flag.isOn == isOn) throw CommandRefused("$name is already ${flag.state}. Nothing was changed.")
        return flag
    }

    private fun refuseUnknown(name: String, known: List<FeatureFlag>): Nothing {
        val names = known.joinToString(", ") { it.name }.ifEmpty { "no flags" }
        throw CommandRefused("The server doesn't know the flag '$name'. Nothing was changed. It knows $names.")
    }

    private fun describePlan(flag: FeatureFlag, isOn: Boolean): String {
        val state = FeatureFlag.wordFor(isOn)
        val plan = "  Will do    turn it $state for everyone on ${environment.title}, at once\n"
        return if (flag.isVisibleToApps) plan + "  Apps       see it on their next start\n" else plan
    }

    private fun change(flag: FeatureFlag, isOn: Boolean, number: Int) {
        val state = FeatureFlag.wordFor(isOn)
        console.requireConfirmation("Turn $state ${flag.name} on ${environment.title}?")
        flags.set(flag.name, isOn, number)
        console.show("✓ ${flag.name} is $state · recorded under request $number")
    }
}
