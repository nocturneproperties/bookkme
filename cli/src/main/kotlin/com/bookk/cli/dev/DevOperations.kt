package com.bookk.cli.dev

import com.bookk.cli.system.Console
import com.bookk.cli.system.LocalDocker
import com.bookk.cli.system.LocalNetwork
import com.bookk.cli.system.OperatorFolder
import com.bookk.cli.system.Place
import com.bookk.cli.system.Programs
import java.nio.file.Path

internal class DevOperations(
    docker: LocalDocker,
    network: LocalNetwork,
    operatorFolder: OperatorFolder,
    programs: Programs,
    console: Console,
    operatorPlace: Place,
    startFolder: Path,
) {
    private val containers = DevContainers(docker)
    private val machine = DevMachine(network)

    val rollOut = RollOutStack(docker, programs, startFolder)
    val stop = StopStack(containers, console)
    val showStatus = ShowStatus(containers, machine, PhoneRoute(machine, programs), console)
    val runProxies = RunProxies(machine, Gost(programs, operatorPlace), operatorFolder, console)
}
