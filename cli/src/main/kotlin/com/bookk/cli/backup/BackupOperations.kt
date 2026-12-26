package com.bookk.cli.backup

import com.bookk.cli.ansible.Ansible
import com.bookk.cli.release.CliBuild
import com.bookk.cli.release.ServerReleases
import com.bookk.cli.system.Programs

internal class BackupOperations(
    build: CliBuild,
    ansible: Ansible,
    serverReleases: ServerReleases,
    programs: Programs,
) {
    private val restoreScript = RestoreScript(build, ansible, programs)

    val drill = DrillBackups(restoreScript, programs)
    val rehearseVersion = RehearseVersion(restoreScript, serverReleases)
    val rehearseCheckout = RehearseCheckout(restoreScript)
}
