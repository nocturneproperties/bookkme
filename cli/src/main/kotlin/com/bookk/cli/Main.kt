package com.bookk.cli

import com.bookk.cli.access.DevStack
import com.bookk.cli.access.OperationsLogin
import com.bookk.cli.account.Accounts
import com.bookk.cli.ansible.Ansible
import com.bookk.cli.ansible.AnsiblePlaybooks
import com.bookk.cli.backup.OperatorBackups
import com.bookk.cli.command.BookkmeCli
import com.bookk.cli.command.Environment
import com.bookk.cli.command.Operations
import com.bookk.cli.release.CliBuild
import com.bookk.cli.release.EmbeddedDeployment
import com.bookk.cli.server.ServerReleases
import com.bookk.cli.system.OperatorFolder
import com.bookk.cli.system.Place
import com.bookk.cli.system.SystemConsole
import com.bookk.cli.system.SystemPrograms
import com.bookk.cli.vault.OperatorVault
import kotlin.io.path.Path
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    val build = CliBuild.installed()
    val console = SystemConsole()
    val environment = System.getenv()
    val home = Path(environment.getValue("HOME"))
    val operatorFolder = OperatorFolder(home)
    val programs = SystemPrograms()
    val deployment = EmbeddedDeployment()
    val ansible = Ansible(deployment, programs, environment)
    val serverReleases = ServerReleases(build, programs)
    val place = Place(home, environment)
    val operationsLogin = OperationsLogin(build, deployment, operatorFolder, programs, place, console)
    val operations = Operations(
        playbooks = AnsiblePlaybooks(build, operatorFolder, ansible, programs, console),
        vault = OperatorVault(build, operatorFolder, ansible, programs, console),
        backups = OperatorBackups(build, operatorFolder, ansible, serverReleases, programs),
        serverReleases = serverReleases,
        access = operationsLogin,
        accounts = mapOf(
            Environment.PROD to Accounts(operationsLogin),
            Environment.DEV to Accounts(DevStack(deployment, programs, place)),
        ),
        console = console,
    )

    exitProcess(
        BookkmeCli(build, console, operations)
            .run(args.toList()),
    )
}
