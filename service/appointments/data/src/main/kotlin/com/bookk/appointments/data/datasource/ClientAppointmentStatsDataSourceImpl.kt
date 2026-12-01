package com.bookk.appointments.data.datasource

import com.bookk.appointments.data.orm.table.ClientAppointmentStatsTable
import com.bookk.appointments.domain.api.entity.AppointmentStatusChange
import com.bookk.appointments.domain.api.entity.ClientAppointmentStats
import com.bookk.appointments.domain.datasource.ClientAppointmentStatsDataSource
import com.bookk.core.data.DataSource
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.plus
import org.jetbrains.exposed.v1.core.statements.UpdateStatement
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.upsert
import kotlin.uuid.Uuid

internal class ClientAppointmentStatsDataSourceImpl : DataSource(), ClientAppointmentStatsDataSource {

    override suspend fun get(businessId: Uuid, clientId: Uuid): ClientAppointmentStats = dbQuery {
        val counts = ClientAppointmentStatsTable.selectAll()
            .where { ofClient(businessId, clientId) }
            .singleOrNull()
            ?.counts()
        if (counts == null) {
            ClientAppointmentStats.none(clientId)
        } else {
            ClientAppointmentStats(clientId, appointmentCount = counts.appointments, noShowCount = counts.noShows)
        }
    }

    override suspend fun deleteForClients(clientIds: Collection<Uuid>) {
        if (clientIds.isEmpty()) return
        dbQuery { ClientAppointmentStatsTable.deleteWhere { ClientAppointmentStatsTable.clientId inList clientIds } }
    }

    override suspend fun record(change: AppointmentStatusChange) {
        recordAll(listOf(change))
    }

    override suspend fun recordAll(changes: Collection<AppointmentStatusChange>) {
        if (changes.isEmpty()) return
        dbQuery {
            changes.groupBy { it.businessId to it.clientId }.forEach { (client, clientChanges) ->
                val (businessId, clientId) = client
                val delta = clientChanges.map { it.countsDelta() }.total()
                if (clientChanges.any { it.isNewAppointment }) {
                    addCreatingRow(businessId, clientId, delta)
                } else {
                    addToExistingRow(businessId, clientId, delta)
                }
            }
        }
    }

    override suspend fun mergeClients(businessId: Uuid, fromClientIds: Collection<Uuid>, toClientId: Uuid) {
        if (fromClientIds.isEmpty()) return
        dbQuery {
            val mergedCounts = ClientAppointmentStatsTable.selectAll()
                .where { ofClients(businessId, fromClientIds) }
                .forUpdate()
                .map { it.counts() }
            ClientAppointmentStatsTable.deleteWhere { ofClients(businessId, fromClientIds) }
            addCreatingRow(businessId, toClientId, mergedCounts.total())
        }
    }

    override suspend fun deleteForClient(businessId: Uuid, clientId: Uuid) = dbQuery<Unit> {
        ClientAppointmentStatsTable.deleteWhere { ofClient(businessId, clientId) }
    }

    private fun addCreatingRow(businessId: Uuid, clientId: Uuid, delta: AppointmentCounts) {
        if (delta == AppointmentCounts.ZERO) return
        ClientAppointmentStatsTable.upsert(onUpdate = { it.addCounts(delta) }) {
            it[ClientAppointmentStatsTable.businessId] = businessId
            it[ClientAppointmentStatsTable.clientId] = clientId
            it[ClientAppointmentStatsTable.appointmentCount] = delta.appointments
            it[ClientAppointmentStatsTable.noShowCount] = delta.noShows
        }
    }

    private fun addToExistingRow(businessId: Uuid, clientId: Uuid, delta: AppointmentCounts) {
        if (delta == AppointmentCounts.ZERO) return
        ClientAppointmentStatsTable.update(where = { ofClient(businessId, clientId) }) {
            it.addCounts(delta)
        }
    }

    private fun UpdateStatement.addCounts(delta: AppointmentCounts) {
        this[ClientAppointmentStatsTable.appointmentCount] =
            ClientAppointmentStatsTable.appointmentCount + delta.appointments
        this[ClientAppointmentStatsTable.noShowCount] = ClientAppointmentStatsTable.noShowCount + delta.noShows
    }

    private fun ofClient(businessId: Uuid, clientId: Uuid): Op<Boolean> {
        return (ClientAppointmentStatsTable.businessId eq businessId) and
            (ClientAppointmentStatsTable.clientId eq clientId)
    }

    private fun ofClients(businessId: Uuid, clientIds: Collection<Uuid>): Op<Boolean> {
        val ofBusiness = ClientAppointmentStatsTable.businessId eq businessId
        return ofBusiness and (ClientAppointmentStatsTable.clientId inList clientIds)
    }

    private fun ResultRow.counts(): AppointmentCounts {
        return AppointmentCounts(
            appointments = this[ClientAppointmentStatsTable.appointmentCount],
            noShows = this[ClientAppointmentStatsTable.noShowCount],
        )
    }
}
