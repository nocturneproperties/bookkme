package com.bookk.cli.dev

import com.bookk.cli.CommandRefused
import com.bookk.cli.system.LocalDocker

internal class DevContainers(private val docker: LocalDocker) {

    fun list(): List<DevContainer> {
        val answer = docker.read(listOf("ps", "--all", "--filter", "label=$PROJECT=dev", "--format", FORMAT))
            ?: throw CommandRefused("Docker doesn't answer on this machine. Start it and try again.")
        return answer.lines()
            .map { it.split("\t") }
            .filter { it.size == COLUMNS && it.last().endsWith(FOLDER) }
            .map { (id, service, status) -> DevContainer(id, service, status) }
            .sortedBy(DevContainer::service)
    }

    fun remove(containers: List<DevContainer>) {
        val ids = containers.map(DevContainer::id)
        docker.read(listOf("stop") + ids) ?: refuse()
        docker.read(listOf("rm") + ids) ?: refuse()
    }

    private fun refuse(): Nothing {
        throw CommandRefused("Docker couldn't stop the whole dev stack. 'bookkme dev status' shows what is left.")
    }

    private companion object {
        const val PROJECT = "com.docker.compose.project"
        const val FOLDER = "/deployment/dev"
        const val COLUMNS = 4
        val FORMAT = listOf(
            "{{.ID}}",
            "{{.Label \"com.docker.compose.service\"}}",
            "{{.Status}}",
            "{{.Label \"$PROJECT.working_dir\"}}",
        ).joinToString("\t")
    }
}
