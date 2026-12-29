# Transactional outbox

An operation's database write and the event it announces must succeed or
fail together. Kafka can't join a database transaction, so an operation never
talks to Kafka directly: `eventProducer.send` stores the encoded event in the
service's own `outbox_event` table **inside the operation's transaction**,
and a background `OutboxRelay` publishes committed rows afterwards.

- A rolled-back transaction (domain error, crash, or one of the
  `ExposedTransactionManager` conflict retries) rolls back its outbox row too,
  so no event exists for a write that never happened.
- A committed row stays in the outbox until the relay has handed it to the
  transport, so an unreachable broker delays the event instead of losing it.
- Delivery is **at-least-once**: an event whose relay stops before deleting its
  row is published again once the relay's mark on the row expires.

Code: `library/outbox` (`OutboxEventProducer`, `OutboxRelay`,
`OutboxEventDataSourceImpl`, `OutboxEventTable`, `outboxModule`) and
`core/data/eventstreaming/impl` (transports). Schema: `OUTBOX_EVENT` in
[business](database/business.md),
[authorization](database/authorization.md), [user](database/user.md) and
[appointments](database/appointments.md) and
[notifications](database/notifications.md).

**Rollout status:** every service sends through the outbox. Notifications
got its `outbox_event` table in its migration `V9`, for
`notifications.device_replaced`.

## Personal data

A `PersonalEvent`'s whole encoded payload is sealed with the producing
service's key for its `dataSubject` before the row is written
(`personal_data_encrypted = true`), so `outbox_event` (binlogged and backed up)
never holds it readable. The relay opens sealed rows before publishing without
knowing their type, and drops a row whose data subject was erased meanwhile (or
whose key is missing, logged as an error) or whose payload can't be opened.
Every other row, including those written before 0.18.0, is published as stored.
The sealed envelope also names the data subject by id, and the relay hands it to
the transport next to the opened payload (`RawRecord.dataSubject`). Kafka carries
it in the `data-subject` record header, so a consumer that can't decode the event
can still seal it under the right key before parking it. Rows sealed before 0.27.0
name no subject. See `docs/agents/personal-data.md`.

## Trace

Every row keeps the trace of what sent it in `trace`, as `<id> <step> <cause>`:
the id of the request or job, the event's own step (`event:<idempotencyKey>`)
and the step that sent it. The relay passes it on with the payload
(`RawRecord.trace`, the Kafka record header `trace`), and the consumer runs the
handler in it, so everything the handler logs or sends belongs to the same
trace. Retries, parking (`exhausted_event.trace`) and replay keep it. A row or
record without one, from before 0.27.0, starts a new trace.

A row's `trace` is found in the logs with `bookkme prod trace <id>`
([operator guide](operator-guide.md#follow-a-request-through-the-logs)).

## Overview

The write side is identical in both deployments. Only the transport the
relay hands rows to differs.

```mermaid
flowchart TB
    subgraph TX["transactionManager.transaction { } of the operation"]
        direction TB
        Write["business write<br/>e.g. businessPermissionDataSource.setPermissions"]
        Send["eventProducer.send(BusinessEvent.X)<br/>= OutboxEventProducer"]
        Check{"transactionManager<br/>.isInTransaction()"}
        Encode["ProtoBuf encode<br/>topic, partitionKey, idempotencyKey kept in payload"]
        Enqueue["OutboxEventDataSource.enqueue<br/>INSERT INTO outbox_event"]
        Write --> Send --> Check
        Check -- yes --> Encode --> Enqueue
    end
    Check -- no --> Fail["IllegalStateException<br/>send outside a transaction"]
    Enqueue --> Outcome{"commit?"}
    Outcome -- "rollback / conflict retry" --> Gone["row discarded with the write<br/>no event"]
    Outcome -- commit --> Table[("outbox_event<br/>id BIGINT AUTO_INCREMENT")]

    subgraph RELAY["OutboxRelay.relayBatch()"]
        direction TB
        subgraph PASS["one short READ COMMITTED transaction"]
            direction TB
            Settle["delete(settled ids), release(undelivered ids)<br/>of earlier passes, renew(marks of running events)"]
            Take["take(100)<br/>SELECT ... WHERE taken_until IS NULL OR taken_until < now<br/>ORDER BY id LIMIT 100 FOR UPDATE<br/>UPDATE taken_until = now + 2 minutes"]
            Settle --> Take
        end
        Publish["RawProducer.publishAll(records), no transaction open<br/>Kafka: sends every row in id order, then awaits all acks<br/>monolith: queues every row and returns at once"]
        Outcome2{"Publication<br/>of each event"}
        Settled["settled: row deleted by the next pass"]
        Undelivered["undelivered, or publishAll threw:<br/>mark cleared by the next pass, which takes it again"]
        Take -- COMMIT --> Publish --> Outcome2
        Rejected["rejected by Kafka: logged, mark kept,<br/>taken again once it expires"]
        Outcome2 -- settled --> Settled
        Outcome2 -- "running" --> Running["mark renewed by every later pass"]
        Outcome2 -- undelivered --> Undelivered
        Outcome2 -- rejected --> Rejected
    end
    Table --> Settle

    subgraph TRANSPORT["RawProducer - chosen by the DI wiring"]
        direction LR
        Kafka["standalone microservice<br/>KafkaEventProducer to Kafka topic"]
        Embedded["monolith<br/>EmbeddedEventProducer: EmbeddedEncodedEvent<br/>into the shared TopicQueueHolder"]
    end
    Publish -.-> Kafka
    Publish -.-> Embedded
```

### Relay loop

`OutboxRelay` is registered as the scope's `EventRelay`, so `startEventHandling`
starts one relay per service scope, both in a standalone microservice and in
the monolith. It starts the relays only after every scope's `EventHandler`s: the
in-memory queue drops an event nobody has subscribed to yet, so a relay started
earlier could lose events left in the outbox by the previous run.

```mermaid
flowchart LR
    Start(["startEventHandling(scope)"]) --> Batch["relayBatch()"]
    Batch --> Full{"taken == batchSize?"}
    Full -- "yes - backlog" --> Batch
    Full -- "no - partial or empty" --> Idle["delay(idleDelay = 500 ms)"]
    Batch -- failure --> Log["log error"] --> Idle
    Idle --> Batch
```

### Marks

No transaction stays open while events are published or handled. A row in
progress is held by a mark instead, `taken_until`:

- The relay sets it 2 minutes ahead when it takes the row, and moves it forward
  once it has less than 90 seconds left, for as long as the event is running.
- Another relay on the same schema, such as the second instance during a
  deploy, skips a marked row.
- After a crash nobody renews the marks, so the next instance takes those rows
  when they expire, up to 2 minutes later.
- An event Kafka rejects keeps its mark without renewal, so the relay skips it
  for 2 minutes, goes on with newer events, and then tries it again.
- A relay remembers in memory what it is running, so it never publishes its own
  running event twice, even when it couldn't renew the mark in time.
- At most 1,000 events of a service run at once
  (`OutboxRelay.DEFAULT_MAX_RUNNING`), so a backlog isn't loaded into memory as
  a whole. The rest wait in the table.

`exhausted_event.taken_until` works the same way for the replayer
([Exhausted events](exhausted-events.md#replay)).

## Standalone microservice (Kafka)

Wiring: `eventStreamingTransportModule(Scope, SERVICE_NAME)` +
`outboxModule(Scope)`.

```mermaid
sequenceDiagram
    autonumber
    participant Client
    participant Op as Operation (business)
    participant DB as business schema
    participant Relay as OutboxRelay (business)
    participant Kafka
    participant Consumer as KafkaEventConsumer (appointments)
    participant Store as EventIdempotencyStorage
    participant Handler as EventHandler receiver

    Client->>Op: PUT .../permissions
    Op->>DB: BEGIN, write rows, INSERT outbox_event
    Op->>DB: COMMIT
    Op-->>Client: 200
    loop every pass
        Relay->>DB: BEGIN (READ COMMITTED), DELETE rows acked in the last pass, mark the next rows as taken, COMMIT
        Relay->>Kafka: publishAll: send every row, then await all acks
    end
    Kafka->>Consumer: record (same partition for same partitionKey)
    Consumer->>Consumer: decode payload with the receiver's registered KType
    Consumer->>Store: claim(consumerGroup, topic, idempotencyKey, deliveryId), atomic SET NX
    opt IN_PROGRESS (claim held by an unfinished or crashed delivery)
        Consumer->>Store: claim again every second, for up to the claim TTL (1 min)
    end
    alt ALREADY_PROCESSED (relay re-sent a batch)
        Consumer->>Consumer: skip
        Consumer->>Store: markProcessed again (another 1h)
    else still IN_PROGRESS after the claim TTL
        Consumer->>Kafka: DltEvent to topic_consumerGroup_dlt, retried like a handler failure
    else CLAIMED
        Consumer->>Handler: onEvent(event), runs its own transaction
        alt handler succeeds
            Consumer->>Store: markProcessed (kept 1h)
        else handler fails (a cancellation it threw itself counts as a failure)
            Consumer->>Store: release(deliveryId): deleted only while the claim is still this delivery's, so the retry can claim it again
            Consumer->>Kafka: DltEvent to topic_consumerGroup_dlt via KafkaEventProducer directly (not the outbox)
            Note over Consumer,Kafka: retried with backoff, after DEFAULT_MAX_ATTEMPTS saved to exhausted_event, retried after 1, 4 and 16 minutes
        end
    end
```

## Monolith (embedded)

Wiring: `embeddedEventStreamingTransportModule(Scope, SERVICE_NAME)` + `outboxModule(Scope)`
per service, plus one root `topicQueueHolderModule()`. Every service keeps its
own schema, its own `outbox_event` table and its own relay. Only the in-memory
`TopicQueueHolder` is shared.

```mermaid
sequenceDiagram
    autonumber
    participant Op as Operation (business)
    participant DB as business schema
    participant Relay as OutboxRelay (business scope)
    participant Queue as TopicQueueHolder (shared, in memory)
    participant A as EmbeddedEventConsumer (appointments)
    participant N as EmbeddedEventConsumer (notifications)

    Op->>DB: BEGIN, write rows, INSERT outbox_event, COMMIT
    loop every pass
        Relay->>DB: BEGIN (READ COMMITTED), DELETE rows settled since the last pass, mark the next rows as taken, COMMIT
        Relay->>Queue: publishAll = one Delivery of an EmbeddedEncodedEvent per row and subscriber
        Note over Relay,Queue: returns at once, later passes see which rows are settled
    end
    par fan-out to every subscriber of the topic
        Queue->>A: EmbeddedEncodedEvent
        A->>A: decode with own KType, run receiver
    and
        Queue->>N: EmbeddedEncodedEvent
        N->>N: decode with own KType, run receiver
    end
    Note over A,N: undecodable payload - parked in exhausted_event without running the receiver
    Note over A,N: failing receiver - in-memory EmbeddedDltEvent retries, then exhausted_event, retried after 1, 4 and 16 minutes
    Note over A,N: Delivery settled once handled, skipped as a duplicate, parked or dropped
```

An event lives only in memory between the relay and its handlers, so its outbox
row is what survives a crash: the relay deletes it only when every subscriber
has settled its `Delivery`. A retry passes the same `Delivery` on. The relay
doesn't wait for the handlers, so a slow or hanging one delays only the later
events of its own topic and consumer, until 1,000 events of the service are
running. Failing events are retried from memory twice and then saved in
`exhausted_event`. A handler must still never wait without a limit, since its
event would never be settled: give every outgoing call a timeout.

## Alert

`OutboxStuck` (critical) fires when the oldest row of a service's `outbox_event`
is more than 10 minutes old (`outbox_oldest_event_age_seconds{service}`, read
every 30 seconds by `OutboxMonitor`). A row normally leaves within seconds, so
either the relay can't publish or a handler never returns. An event waiting for
a delayed retry has already moved to `exhausted_event` and doesn't count.

## What happens when something fails

| Failure | Outcome |
|---|---|
| Operation throws or its transaction rolls back | The outbox row rolls back with the write. No event. |
| `ExposedTransactionManager` retries a conflicting block | Only the attempt that commits leaves a row, so retries don't multiply events. |
| `send` called outside a transaction | `IllegalStateException`. The event is never stored. |
| Kafka rejects an event (missing topic, no permission, too large) | Logged in the event's trace as `Could not send outbox event`. Its row alone stays, with no limit on tries, and is sent again about every 2 minutes until the cause is fixed. The other events of the batch are deleted as usual, so later events of the same entity can overtake it, which `occurredAt` guards against (`KafkaEventProducerTest`, `OutboxRelayTest`). |
| Broker unreachable | Every event sent meanwhile is rejected as above, so after the broker is back some wait up to 2 more minutes. `send` waits at most 5 seconds for a topic's metadata (`max.block.ms`), once per topic and batch, and a record nobody answers is given up after 40 seconds (`delivery.timeout.ms`), well before its mark expires. |
| `publishAll` throws | The rows stay and the next pass, after `idleDelay`, clears their marks and publishes the batch again. Business writes keep inserting outbox rows meanwhile, since no transaction is open while the relay publishes (`OutboxRelayMariaDbTest`). |
| Crash after publish, before the delete commits | The rows are published again once their marks expire, up to 2 minutes later. Kafka and embedded consumers skip it through `EventIdempotencyStorage` (same `idempotencyKey`, keyed per consumer group, so every consuming service still handles it once). |
| Consumer crashes mid-handler | Its claim stays for up to 1 minute. A redelivery in that window waits for it (re-claiming every second), then handles the event once the claim expires. Only a claim still held after the TTL sends the event through the DLT retries. A handler is expected to finish within the claim TTL. |
| Handler outlives its claim, then fails | Another delivery may already have claimed the event (or finished it). The late `release` is a compare-and-delete on its own `deliveryId` (`CacheClient.deleteIfEquals`, a Lua script on Redis), so it frees neither the other delivery's claim nor the processed marker, and a later duplicate is still skipped. The event itself can be handled twice in this case: the slow handler and the one that took over both ran. |
| Idempotency store (Redis) unreachable | A failed claim is retried through the DLT like a handler failure. A failed `markProcessed` is logged only: the handler already succeeded and is not run again. |
| Two relays for the same schema | Each takes different rows: one marked by the other is skipped until its mark expires (`OutboxRelayMariaDbTest`). Events of one aggregate taken by different relays can then be handled out of order, which `occurredAt` guards against. |
| Kafka consumer can neither handle an event nor hand it over (its DLT send or its park fails) | The event keeps its offset. Its partition is rewound to it and delivered again after 1 second, in order, while the other partitions go on. Offsets are committed per partition, never past an unsettled event (`KafkaUnsettledEventTest`). |
| A Kafka batch takes longer than 1 minute (slow or failing handlers) | The consumer commits what is settled, polls again and goes on from there, so it stays within the 5 minutes Kafka allows between polls (`KafkaEventConsumerLoopTest`). |
| Kafka consumer stops | It closes its `KafkaConsumer`, so its partitions move to the next instance at once instead of after the 45-second session timeout. Uncommitted events are delivered again there. |
| Consumer can't decode a payload (Kafka or embedded) | Parked as it arrived in `exhausted_event` without running the handler, and later events keep flowing ([Exhausted events](exhausted-events.md#events-that-cant-be-decoded)). Only a personal event that names no data subject is dropped, logged as `Dropped an undecodable event` at ERROR. |
| Kafka retry message (`DltEvent`) is unreadable itself | Dropped, and later events keep flowing. Logged as `Dropped an unreadable dlt record` at ERROR with its topic, partition and offset, so it can be found in Kafka until Kafka deletes it. |
| Receiver keeps failing | Two quick DLT retries, then three delayed ones from `exhausted_event` after 1, 4 and 16 minutes. Then the event is given up, which raises the `EventsExhausted` alert and is replayed on the next start or by hand ([Exhausted events](exhausted-events.md)). Consumer-side DLT sends go to the transport directly, never through the outbox. Each consumer group has its own DLT topic (`<topic>_<consumerGroup>_dlt`), so a service retries only its own failures. |
| Monolith process dies or is stopped | Every event not yet handled or parked by all its subscribers is still in `outbox_event` and is relayed after the restart, once its mark has expired (up to 2 minutes). Subscribers that had handled it skip it. |
| Embedded consumer can neither handle an event nor park it (4 parking attempts or more fail) | Logged as `Could neither handle nor park an event`. Its row alone stays in the outbox and is delivered again after `idleDelay`, handler included, while the other rows go on. Subscribers that had handled it skip it every time, and each skip keeps their processed marker for another hour. |

## Ordering

Rows leave the relay in `id` order. Two writes to the same aggregate are
serialized by its row lock, so the later one inserts (and commits) its outbox
row after the earlier one. A higher id from another aggregate can commit
before a lower one. The relay never tracks a "last sent id"; each pass takes
the oldest rows nobody holds, so a late-committing lower id is still picked up. Kafka
then keeps per-`partitionKey` order within a partition.
