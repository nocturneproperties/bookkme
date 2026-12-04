# React to a demo upgrade

`AuthEvent.DemoUpgraded` → `AppointmentEventHandler` → `EndAppointmentsDemo`

Produced by [Upgrade a demo account](../authorization/demo-upgrade.md). The
appointments copy of every business the upgraded user owns stops being a demo:
`business_has_appointments.demo` is cleared, so the onboarding report
(`appointments-reportOnboardingStages`, [Scheduled jobs](../scheduled-jobs.md))
counts those businesses from its next run. The flag is set from
`BusinessDTO.demo` when appointments are enabled or the demo business is seeded,
and a later [business update](on-business-updated.md) can only clear it, so a
delayed update sent before the upgrade never makes the business a demo again.

```mermaid
flowchart TD
    Start([Consume AuthEvent.DemoUpgraded userId]) --> Dedup{idempotencyKey already processed?}
    Dedup -- Yes --> Skip([Skip - already handled])
    Dedup -- No --> Tx[[Begin transaction]]
    Tx --> Clear[AppointmentSubscriptionDataSource.endDemoOfBusinessesOwnedBy userId - UPDATE business_has_appointments SET demo = false WHERE owner_user_id = userId AND demo]
    Clear -- throws --> Dlt([Sent to the DLT topic, retried from there])
    Clear -- ok --> Ack([Commit and mark processed - a redelivery changes nothing])
```
