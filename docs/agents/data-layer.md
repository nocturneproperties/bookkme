# Datasources and DAO entities

Read before adding or changing a datasource, a DAO entity or an ORM table. Moved out of `AGENTS.md`; every rule here is as binding as one there.

### All database access lives in a datasource

Non-negotiable: every query against a table (`selectAll`, `update`, `upsert`, `deleteWhere`, DAO entity reads and writes) runs inside a `DataSource` subclass's `dbQuery { }`, never in a standalone `object`, helper file or operation. A table's SQL belongs to the one datasource that owns the table, and **a datasource never depends on another datasource**. When a change to one table must be followed by a change to another in the same transaction, the datasource returns what it changed (`AppointmentDataSource.cancelAll` returns each `AppointmentStatusChange`, a single-row write returns the updated entity) and the operation passes that to the second datasource (`ClientAppointmentStatsDataSource.record`). Pure value types used to compute a write (`AppointmentCounts`) may live outside the datasource as long as they touch no table.

### Writes live on the entity, not in the datasource

Mapping a domain model onto rows belongs in the DAO entity's companion, so a datasource method stays a one-liner and the field list has exactly one home. Reference: `AppointmentBusinessEntity`, `BusinessEntity`, `AppointmentEntity`.

```kotlin
internal class ThingEntity(id: EntityID<Uuid>) : UuidEntity(id) {
    var name by ThingTable.name

    fun domain(): Thing = Thing(id = id.value, name = name)

    private fun replaceChildren(children: List<Child>) {
        val entityId = id.value // `id` inside a table lambda resolves to the table's column, not the entity
        ChildTable.deleteWhere { ChildTable.thingId eq entityId }
        ChildTable.batchInsert(children) { this[ChildTable.thingId] = entityId /* … */ }
    }

    companion object : DecoratorUUIDEntityClass<ThingEntity>(ThingTable) {
        fun new(model: Thing): ThingEntity = new { name = model.name }.apply { replaceChildren(model.children) }

        fun findByIdAndUpdate(model: ThingUpdate) = findByIdAndUpdate(model.id) {
            model.name?.let { name -> it.name = name }
            it.updatedAt = Clock.System.now()
        }
    }
}
```
```kotlin
override suspend fun create(model: Thing): Thing = dbQuery { ThingEntity.new(model).domain() }
override suspend fun update(model: ThingUpdate): Thing = dbQuery {
    (ThingEntity.findByIdAndUpdate(model) ?: throw Error.NotFound()).domain()
}
```

Rules that fall out of this:
- **Only the companion writes.** `new(...)`, `find…` and `findByIdAndUpdate…` functions on the companion are the only entity writes; an entity never gets an instance method that assigns its own fields (`fun store(...)`, `fun storeClient(...)`), and a datasource never assigns entity properties directly. Fields that several companion functions write go in a `private fun XEntity.writeY(...)` inside the companion. A partial update gets its own companion function. Reference: `AppointmentEntity` (`findByIdAndUpdateClient`, `writeSnapshot`, `writeClient`).
- **Never call `flush()` or `refresh()`.** Exposed flushes its entity cache before executing any statement, so a staged insert/update is always written before the next query or DSL statement observes it. Every such call added during this codebase's history turned out to be dead — `refresh()` is worse than dead, it re-reads the row and discards pending writes, which then needs a `flush()` before it to compensate.
- Business-rule guards (status transitions, "has the appointment started", …) belong in the **operation**, not the datasource: the operation's **first** read of the row is a locking one (`getForUpdate`, `SELECT … FOR UPDATE`), it checks and throws its own domain errors, then calls an unconditional datasource write (`markCompletedByUser`, `markNoShow`). The lock is held for the rest of `transactionManager.transaction { }`, so no concurrent write slips in between. The locking read must come first: Exposed's `EntityClass.wrap` returns the entity already in the transaction's cache and ignores the freshly selected row, so a plain `get(id)` followed by `getForUpdate(id)`/`findByIdAndUpdate(id)` in the same transaction takes the lock but still sees the values read **before** it (verified against exposed-dao 1.3.1 sources).
- Lock first: see `docs/agents/transactions-and-locking.md`.
- Return `Unit` from datasource writes unless a caller branches on the result. A `Boolean` that only tests assert on is dead API; assert the guard through the stored state instead.
- A column the server sets (`createdAt`, `requested_at`, `resolved_at`) is never taken from the domain object a write receives, and a `create` that answers with a copy of its input (`AppointmentDataSource.create(appointment)`) copies those fields from the new entity, which already holds `createdAt`'s client default before the insert is flushed; otherwise the response echoes whatever the caller built.
- Read a row back with `findById(...)?.toDomain()`, not a hand-rolled `selectAll().where { }` + `wrapRow`. Do not re-read after a write either — `new(...)` and `findByIdAndUpdate(...)` return the entity, so `.toDomain()` on it is enough.
- Entity referrers lazy-load one query per parent, so a read returning **many** rows needs `.with(Entity::children)` to batch them. A user can own several businesses (`BusinessTable.userId` is a plain index since 0.20.0), so a read of a user's businesses that touches referrers returns many rows and needs `.with(...)` too. Every read returning several businesses calls `withSchedule()` (`BusinessEntity.kt`), which batches both schedule referrers (`workingHours`, `dayOffs`) that `toDomain()` reads; eager-loading only one of them still costs a query per business. Pin a batched read with a test that compares the statement count for one row and for several (`suspendTransaction { countStatements { … } }`, core data test fixtures), as `BusinessDataSourceImplTest` does: a test of the returned values passes with or without the eager load.
- Rows that belong to an entity should reach it through a real FK so they are a DAO referrer (`val grants by XEntity referrersOn Table.ownerId`, eager-loaded with `.with(...)`), not through a manual join. Exposed's `referrersOn` follows exactly one FK column's `referee` — a logical link over several columns (e.g. grants keyed by `(user_id, business_id)`) cannot be a referrer, so add the owner's id column (`business_permission_grants.employee_id`, backfilled by a join in the migration) instead. Reference: `EmployeeEntity.grants`.
- A request DTO that replaces a whole entity as a PUT body (`EmployeeUpdateModel` for `Employee`) should reuse the entity's `@ProtoNumber`s for the fields it keeps, so older clients still sending the full entity decode cleanly — the extra fields are simply ignored.
- **Link rows written inside a transaction that maps `onConstraintFailure` to a domain error are inserted with `batchInsert(…, ignore = true)`.** `CreateService`/`UpdateService` turn any unique violation into `BUSINESS_SERVICE_EXISTS`, so a duplicate `employee_can_provide_service` row (a concurrent employee update linking the same pair) would answer "name exists"; `EmployeeDataSource.assignService` uses `INSERT IGNORE` instead, which H2's MySQL mode supports too.
- **Race-safe get-or-create** (e.g. resolving a foreign identity's local row by an id it doesn't yet know, provisioning it on first use): back it with a DB-level unique index on the lookup key (composite `uniqueIndex(colA, colB)` in the table's `init { }` block is fine even when one column is nullable — MariaDB treats NULLs as distinct, so unrelated nullable rows don't collide), then in the datasource do find → insert, and on failure re-find before giving up. `onConstraintFailure { }` cannot be reused here since its recovery lambda returns `Nothing` (it is only for turning a race into a thrown domain error) — inside the same `dbQuery { }` block a driver exception hasn't been mapped yet either, so catch it with `runCatching` and classify it yourself via `throwable.toDomain() is Error.UniqueConstraintFailed` (`com.bookk.core.data.map.toDomain`) before re-querying. Reference: `ClientDataSourceImpl.getOrCreateIntegratedClient`.

- **A stored count of appointment rows is kept by the operation that writes those rows, as a delta in the same transaction.** `appointments.client_appointment_stats` (each client's appointments except `CANCELLED`, and `NO_SHOW`s) has its own `ClientAppointmentStatsDataSource`; `AppointmentDataSourceImpl` never touches it. Every operation that inserts, re-statuses or moves an appointment calls it after the appointment write: `record(AppointmentStatusChange.created(appointment))` after `create` (`CreateAppointmentImpl`, `CreateInstantAppointmentImpl`, `SeedDemoAppointmentsImpl`), `record(AppointmentStatusChange.between(locked, updated))` after `cancel`, `markCompletedByUser`, `markNoShow` and a rescheduling `reopen` (the `locked` row is the one read with `getForUpdate`), `recordAll` with the changes `cancelAll` returns, `mergeClients` after `reassignClients` (`LinkClientUser`), `deleteForClient` after `anonymizeClient` (`DeleteClientAppointmentDataImpl`) and `deleteForClients` on account deletion, by the indexed `client_id`. A new operation that changes `status`, `client_id` or an appointment's existence must call it too, or the counts drift for good (`AppointmentDataSource.delete` has no caller and records nothing); bulk updates limited to `SCHEDULED` → `COMPLETED`/`UNRESOLVED` (`markCompleted`, `markUnresolved`) change no count. A change's delta is `AppointmentCounts.ofAppointmentIn(to) - ofAppointmentIn(from)`, so a write that keeps the status records nothing. Only a new appointment (`from = null`) or a merge may create a client's row; a change to an existing appointment only updates a row that is there, so a past appointment of an erased client changing status never brings their counts back. The delta is one `INSERT … ON DUPLICATE KEY UPDATE x = x + ?` (Exposed `upsert(onUpdate = …)`, supported by H2 too), never a read followed by a write, so two transactions changing one client's appointments can't lose an update: the second fails with 1020 under snapshot isolation and `ExposedTransactionManager` re-runs it (`ClientAppointmentStatsMariaDbTest`). The backfill skips a client with any erased appointment (`client_name_encrypted IS NULL`, set by both erasures and lasting, unlike the 60-day `deleted_client` tombstone). A counter backfilled by its migration (`V15`) is exact only if no older instance writes after it, so such a release deploys with `stop_first=1`.

- **A library-owned, write-once table uses the Exposed DSL, not a DAO entity.** A table a library creates per service schema at runtime (`SubjectKeyTable(schema)` in `library/encryption`) can't back the `companion object : DecoratorUuidEntityClass<X>(XTable)` pattern, which needs one `object` table. Its rows are only inserted, read and deleted, never updated, so the entity rules above buy nothing. Map rows in one private `ResultRow.toX()` in the datasource. Write get-or-create as `insertIgnore` followed by a `forUpdate()` re-read in the same `dbQuery { }`: the re-read returns whichever writer won, and DAO's deferred `new { }` would surface the duplicate key at a later statement instead. Domain aggregates in a service's own schema still use DAO entities.

- **An Exposed FK column accessed through `val x by Table.column` on a DAO entity is typed `EntityID<Uuid>`, not `Uuid`.** Comparing it with `==` against a plain `Uuid` (e.g. `it.businessId == someUuid` after a `findById(id)`) always evaluates to `false` — the types never match structurally — silently making a scoping check useless instead of failing loudly. Unwrap with `.value` first (`it.businessId.value == someUuid`), or push the comparison into the Exposed DSL instead (`Table.businessId eq someUuid` inside `find { }`), which handles the conversion correctly.
