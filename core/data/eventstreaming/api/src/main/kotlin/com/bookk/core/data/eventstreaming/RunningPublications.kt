package com.bookk.core.data.eventstreaming

import java.util.concurrent.ConcurrentHashMap

class RunningPublications<Id : Any> {

    private val publicationsById = ConcurrentHashMap<Id, Publication>()

    fun start(id: Id, publication: Publication) {
        publicationsById[id] = publication
    }

    fun isRunning(id: Id): Boolean {
        return publicationsById[id]?.isFinished == false
    }

    fun running(): List<Id> {
        return publicationsById.filterValues { !it.isFinished }.keys.toList()
    }

    suspend fun finished(): Finished<Id> {
        val (settled, undelivered) = publicationsById
            .filterValues { it.isFinished }
            .entries
            .partition { (_, publication) -> publication.awaitSettled() }
        return Finished(settled = settled.map { it.key }, undelivered = undelivered.map { it.key })
    }

    fun forget(finished: Finished<Id>) {
        (finished.settled + finished.undelivered).forEach(publicationsById::remove)
    }

    suspend fun awaitFinished() {
        publicationsById.values.forEach { it.awaitSettled() }
    }

    class Finished<Id : Any>(val settled: List<Id>, val undelivered: List<Id>)
}
