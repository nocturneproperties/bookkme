# Exhausted events

An event whose handler keeps failing is saved in its consumer's `exhausted_event` table. It is retried from there three more times on its own, and then given up: after that it runs only when someone replays it or the server starts. A given up `AuthEvent.UserDeleted` is an erasure that hasn't run, so given up events raise an alert and can be replayed without touching the code.

## How an event gets parked

Each consumer group (`<service>_group`) retries a failing event through its own DLT topic (`<topic>_<consumerGroup>_dlt`, `DltRetry`), with backoff, up to `DltRetry.DEFAULT_MAX_ATTEMPTS` (3) attempts. The last failure is saved to the consumer's own schema (`KafkaEventReceiver` / `EmbeddedEventReceiver` → `ExhaustedEventDataSource.save`): the original topic, the encoded event, the attempt count and the DLT chain's own random key (`idempotency_key`, unique). The row also keeps the event's trace (`trace`), and a replay runs in it. Only the consumer group that failed parks the event. Other services that handled the same event successfully are unaffected.

## Quick and delayed retries

| | Attempts | Waits before them | Where the event waits |
|---|---|---|---|
| Quick (`DltRetry.backoffMillis`) | first delivery and 2 retries | 0.4 s, 0.8 s | the outbox row and memory (monolith), the DLT topic (Kafka) |
| Delayed (`DltRetry.nextDelayedAttemptAt`) | 3 rounds of up to 3 quick attempts | 1, 4 and 16 minutes, plus up to a minute until the replayer's next tick | a row of `exhausted_event` with `next_attempt_at` |

Quick retries get over a brief glitch. Delayed ones outlast a short outage without holding up the relay or the consumer. Many events wait for their quick retry at the same time: the monolith gives each its own timer, and the Kafka consumer waits only for what is left of the delay since the retry was sent.

- `delayed_attempts` counts the rounds already made. It travels with the event (`DltEvent.delayedAttempts`, `EmbeddedDltEvent.delayedAttempts`), because an event that fails again is saved as a new row.
- `next_attempt_at` is `NULL` once the event is **given up**: after the third delayed round, about 21 to 25 minutes after the first failure. Only given up events count for the alert and are replayed on every start. A replay of one is a single round, not another three.
- An event that can't be decoded is given up at once.
- A retry can arrive minutes after newer events of the same topic, so a table written from events keeps the `occurredAt` of the last one applied in `source_updated_at` and ignores an older one ([rule](agents/events.md)).

## Events that can't be decoded

A consumer, Kafka or embedded, parks an event it can't decode at once, since trying again with the same code can't help. The usual cause is a changed event format, so a later version often reads it: every start replays parked rows, and one that still doesn't decode is refused and kept.

- `payload` holds the bytes as they arrived and on Kafka `idempotency_key` is `<topic>-<partition>-<offset>-<timestamp>`, so one record is parked once. `attempt` is 0 when the handler never ran.
- A personal event is sealed under the key of the data subject named in the record's `data-subject` header (or in the `DltEvent`, for one that stopped decoding between retries). If that person was erased it is dropped, and if no subject is named it is dropped and logged as `Dropped an undecodable event`, since it could only be stored readable.
- The log line is `Cannot decode an event, parking it`, with the topic and the error type.
- In the monolith the subject comes from the sealed outbox row, and the `idempotency_key` is `<topic>-<UUID made from the payload>`: every event carries its own random id, so an event relayed twice is parked once.

## Replay

`ExhaustedEventReplayer` (`core/data/eventstreaming/impl`, one per service scope, bound in both transport modules) runs a loop on the application scope:

```mermaid
flowchart TD
    start([startEventHandling: every EventHandler started, then every relay, then every replayer]) --> once{replay of given up rows<br/>already requested?}
    once -- no --> request["requestReplayOfGivenUp()<br/>UPDATE exhausted_event SET replay_requested = TRUE<br/>WHERE next_attempt_at IS NULL"]
    request -- fails --> drain
    request -- ok --> drain
    once -- yes --> drain
    drain["READ COMMITTED transaction<br/>takeDue(100): replay_requested OR next_attempt_at <= now,<br/>not held by another replayer<br/>taken_until = now + 2 minutes"] -- COMMIT --> each{"consumer.replay(event)<br/>no transaction open,<br/>waits up to 10 seconds"}
    each -- settled --> delete["delete(ids)"]
    each -- refused --> clear["giveUp(ids)<br/>log: Cannot replay a parked event"]
    each -- "undelivered or throws" --> release["release(ids)<br/>row stays due"]
    each -- still running --> later["mark renewed,<br/>finished on a later tick"]
    delete --> more{"batch full and<br/>none undelivered?"}
    clear --> more
    release --> more
    later --> more
    more -- yes --> drain
    more -- no --> gauge
    gauge["countGivenUpByOriginalTopic()<br/>gauge events_exhausted{consumer_group, topic}"] --> wait[wait 1 minute] --> once
```

- **After 30 days** a parked row is deleted (`ExhaustedEventReplayerImpl.DEFAULT_RETENTION`, checked on every tick through `deleteParkedBefore`, logged as a warning), because its payload can hold personal data. Replay or fix it within that time; its `EventsExhausted` alert resolves when it goes.
- **When its next attempt is due** a waiting row is replayed on the next tick, on any instance.
- **On every start** the replayer marks every given up row for replay (retried on the next tick if the database is down), so deploying a fix replays what the bug parked.
- **On request**: `replay_requested = TRUE` on the rows in the consumer's schema, set by `bookkme prod events replay` or by hand with SQL ([Operator steps](#operator-steps)). The next tick, within a minute, replays it. Every instance runs the loop, and the mark in `taken_until` makes each row replay once ([Marks](transactional-outbox.md#marks)).
- **Personal data**: a parked `PersonalEvent`'s whole payload is sealed with the consumer's own subject key (`personal_data_encrypted = true`) and opened when the row is taken for replay. Both happen in `library/outbox` (`SealingExhaustedEventDataSource` around the plain rows, with the scope's `PersonalDataCipher`), so the consumers in core only see the outcome (`Parked`, `ParkedPayload`); a parked event whose data subject was erased since is dropped on replay (it counts as settled, so the row is deleted), one whose payload can't be opened is refused like an undecodable one, and one whose subject was already erased when it failed is not parked at all. Every other row, including those parked before 0.18.0, replays as stored.
- **`consumer.replay(event)`** publishes the event to *this* consumer group's DLT topic with attempt 0 and a new random key, so it gets every quick attempt again and no other service sees it, and counts one more delayed attempt. Kafka re-sends the stored payload (`DltEvent`). The embedded transport decodes it with the receiver's type and publishes an `EmbeddedDltEvent`, which is settled once it is handled or parked again. An event that could be neither handled nor parked stays due and is replayed on the next tick, keeping the delayed attempts it had left. `replay` returns `null`, and the row is kept as given up, when this consumer has no receiver for the topic any more, when the payload no longer decodes, or (embedded) when the consumer hasn't started yet. `startEventHandling` starts the replayers after every `EventHandler`, so the embedded subscriptions exist before the first replay.
- **An event that fails again** is parked again as a new row under its new key. The replayed row is deleted once the replay is settled, and the new row is either due later or given up, so a poison event costs three attempts per start, not a loop.
- Delivery stays at-least-once. If deleting the row fails after a publish, it is replayed again later, and consumers deduplicate on the event's own idempotency key (`IdempotentDelivery`). An embedded replay keeps its row until the event is settled, so after a crash in between it is replayed once its mark expires (`EmbeddedDeliveryMariaDbTest`).
- **An event stored without a time**, from before 0.27.0, counts as happening when it was parked (`createdAt`), so a newer change already applied wins over it.

## Alert

`EventsExhausted` (`cli/deployment/prod/monitoring/prometheus/node_alerts.yml`, critical) fires while `max by (consumer_group, topic) (events_exhausted) > 0`. The gauge counts given up events only, so an event still being retried raises no alert. `max` and not `sum`, because every instance reports the same table (two during a deploy). A topic disappears from the gauge once its rows are gone, which resolves the alert.

## Operator steps

1. Find the failure in the logs: `Error while processing event for topic: <topic>` in the consumer's service. The line's `trace=<id>`, also in the row's `trace` column, finds the request or job that sent the event and everything else it caused: `bookkme prod trace <id>`.
2. Fix the cause. A bug fix replays by itself on deploy. For a cause outside the code (a provider outage, bad data fixed by hand), request the replay:
   - **BookkMe's prod:** `bookkme prod events replay <service> <topic>`, described in the [operator guide](operator-guide.md#replay-parked-events). `bookkme prod events list` shows what is parked, events still waiting for a delayed retry included; replaying those only runs them sooner.
   - **Self-hosting:**
     ```sql
     SELECT original_topic, COUNT(*), MIN(createdAt) FROM <service>.exhausted_event
     WHERE next_attempt_at IS NULL GROUP BY original_topic;
     UPDATE <service>.exhausted_event SET replay_requested = TRUE WHERE original_topic = '<topic>';
     ```

   The service is the consumer's, which is also its schema: `auth_group` → `authorization`, every other `<service>_group` → `<service>`.
3. The alert clears within a minute or two once the replay succeeds. If the event fails again, it is parked again and the alert stays.
4. A row logged as `Cannot replay a parked event` can't be replayed by this version. Handle it by hand, then `DELETE` it, or the alert stays.

## Device events after account scoping

`AuthEvent.DeviceCreated` keeps its wire format. With notifications V4, a repeated `(authId, deviceUuid, userId)` succeeds while preserving the existing token and language; different accounts can share an installation UUID. A conflicting user for an existing account/device pair still fails. Creation, language and deletion events on different topics have no relative ordering, so notifications compares their `occurredAt` and remembers deletions for 60 days in `deleted_device`: a late creation no longer brings a deleted device back. An event parked before 0.27.0 has no time and counts as happening when it was parked, but a device deleted before 0.27.0 was not remembered. Before replaying such a parked creation, check authorization still has that account/device association, since an obsolete creation can recreate a deleted association.

`AuthEvent.DeviceDeleted` and `AuthEvent.DeviceLanguageUpdated` now carry `authId` as an added ProtoBuf field. Legacy payloads decode with `Uuid.NIL` and the notification handler rejects them, keeping them parked instead of changing another account's device. Determine the original account from source records or logs, apply the intended change to that account/device pair, and delete only that reconciled exhausted-event row. A missing account cannot safely be inferred from the UUID alone. New events include the account on every producer path, including inactive-device cleanup. Failed sign-up only compensates the remote user: its device insert and creation outbox entry roll back together, so no device deletion is emitted.
