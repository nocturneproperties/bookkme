package com.bookk.cli

import com.bookk.cli.access.CheckAccess
import com.bookk.cli.access.DatabaseServer
import com.bookk.cli.access.DevStack
import com.bookk.cli.access.OperationsLogin
import com.bookk.cli.access.OperationsProgram
import com.bookk.cli.account.AccountOperations
import com.bookk.cli.account.Accounts
import com.bookk.cli.ansible.Ansible
import com.bookk.cli.ansible.Playbooks
import com.bookk.cli.backup.BackupOperations
import com.bookk.cli.command.BookkmeCli
import com.bookk.cli.command.Operations
import com.bookk.cli.dev.DevOperations
import com.bookk.cli.event.EventOperations
import com.bookk.cli.event.ParkedEvents
import com.bookk.cli.flag.FeatureFlags
import com.bookk.cli.flag.FlagOperations
import com.bookk.cli.legal.LegalDocuments
import com.bookk.cli.legal.LegalOperations
import com.bookk.cli.legal.LegalPages
import com.bookk.cli.release.CliBuild
import com.bookk.cli.release.EmbeddedDeployment
import com.bookk.cli.release.ServerReleases
import com.bookk.cli.release.UpdateCli
import com.bookk.cli.system.LocalDocker
import com.bookk.cli.system.LocalNetwork
import com.bookk.cli.system.OperatorFolder
import com.bookk.cli.system.Place
import com.bookk.cli.system.SystemConsole
import com.bookk.cli.system.SystemPrograms
import com.bookk.cli.trace.DevTraceLogs
import com.bookk.cli.trace.ServerTraceLogs
import com.bookk.cli.trace.ShowTrace
import com.bookk.cli.vault.VaultOperations
import kotlin.io.path.Path
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    val exitCode = installedCli().run(args.toList())
    exitProcess(exitCode)
}

private fun installedCli(): BookkmeCli {
    val environment = System.getenv()
    val home = Path(environment.getValue("HOME"))
    val place = Place(home, environment)
    val console = SystemConsole()
    val programs = SystemPrograms()
    val operatorFolder = OperatorFolder(home)

    val build = CliBuild.installed()
    val deployment = EmbeddedDeployment()
    val serverReleases = ServerReleases(build, programs)

    val ansible = Ansible(deployment, operatorFolder, programs, environment)
    val operationsProgram = OperationsProgram(build, deployment)
    val databaseServer = DatabaseServer(operatorFolder, ansible, programs)
    val operationsLogin = OperationsLogin(build, operationsProgram, databaseServer, programs, place)
    val localDocker = LocalDocker(programs, place)
    val devStack = DevStack(deployment, localDocker, programs)
    val legalPages = LegalPages(programs)

    val operations = Operations(
        accounts = mapOf(
            Environment.PROD to AccountOperations(Environment.PROD, Accounts(operationsLogin), console),
            Environment.DEV to AccountOperations(Environment.DEV, Accounts(devStack), console),
        ),
        legal = mapOf(
            Environment.PROD to LegalOperations(Environment.PROD, LegalDocuments(operationsLogin), legalPages, console),
            Environment.DEV to LegalOperations(Environment.DEV, LegalDocuments(devStack), legalPages, console),
        ),
        flags = mapOf(
            Environment.PROD to FlagOperations(Environment.PROD, FeatureFlags(operationsLogin), console),
            Environment.DEV to FlagOperations(Environment.DEV, FeatureFlags(devStack), console),
        ),
        events = mapOf(
            Environment.PROD to EventOperations(Environment.PROD, ParkedEvents(operationsLogin), console),
            Environment.DEV to EventOperations(Environment.DEV, ParkedEvents(devStack), console),
        ),
        traces = mapOf(
            Environment.PROD to ShowTrace(ServerTraceLogs(operationsLogin), console),
            Environment.DEV to ShowTrace(DevTraceLogs(localDocker), console),
        ),
        playbooks = Playbooks(build, ansible, programs, console),
        serverReleases = serverReleases,
        backups = BackupOperations(build, ansible, serverReleases, programs),
        vault = VaultOperations(build, operatorFolder, ansible, programs, console),
        checkAccess = CheckAccess(operationsLogin, operationsProgram, databaseServer, console),
        dev = DevOperations(
            docker = localDocker,
            network = LocalNetwork(),
            operatorFolder = operatorFolder,
            programs = programs,
            console = console,
            operatorPlace = place,
            startFolder = Path("").toAbsolutePath(),
        ),
        updateCli = UpdateCli(programs, place),
    )
    return BookkmeCli(build, console, operations)
}
