package com.bookk.cli

import com.bookk.cli.ansible.Ansible
import com.bookk.cli.ansible.AnsiblePlaybooks
import com.bookk.cli.backup.OperatorBackups
import com.bookk.cli.command.BookkmeCli
import com.bookk.cli.command.Operations
import com.bookk.cli.release.CliBuild
import com.bookk.cli.release.EmbeddedDeployment
import com.bookk.cli.server.ServerReleases
import com.bookk.cli.system.OperatorFolder
import com.bookk.cli.system.SystemConsole
import com.bookk.cli.system.SystemPrograms
import com.bookk.cli.vault.OperatorVault
import kotlin.io.path.Path
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    val build = CliBuild.installed()
    val console = SystemConsole()
    val environment = System.getenv()
    val operatorFolder = OperatorFolder(home = Path(environment.getValue("HOME")))
    val programs = SystemPrograms()
    val ansible = Ansible(EmbeddedDeployment(), programs, environment)
    val serverReleases = ServerReleases(build, programs)
    val operations = Operations(
        playbooks = AnsiblePlaybooks(build, operatorFolder, ansible, programs, console),
        vault = OperatorVault(build, operatorFolder, ansible, programs, console),
        backups = OperatorBackups(build, operatorFolder, ansible, serverReleases, programs),
        serverReleases = serverReleases,
    )

    exitProcess(
        BookkmeCli(build, console, operations)
            .run(args.toList()),
    )
}
