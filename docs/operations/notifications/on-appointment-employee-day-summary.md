# React to an employee's day summary

Kafka topic `AppointmentEvent.EmployeeDaySummary` → `NotificationEventHandler` → `SendNotification`

Produced by the [`appointments-sendReminders` job](../scheduled-jobs.md#appointment-reminders)
one hour after the business closes that day, or at 19:00 when it doesn't
work, in its time zone. Sent only when the employee turned `business.schedule`
on (off by default, see [Update notification settings](update-notification-settings.md)). Tells
the employee how many appointments they have in that business tomorrow and
when the first starts, with no client names.

The notification prefers push and Telegram: it goes by email only when neither
of them is enabled or can reach the employee (push needs a device with a push
token, Telegram a stored Telegram target). The push is identified by the business and day (`appointment_day:<businessId>:<date>`,
`type` `appointment.employee_day_summary`, data `businessId` and `date`), so the
app can open that day's schedule. See [Push notifications](../../push-notifications.md).

```mermaid
flowchart TD
    Start([Consume AppointmentEvent.EmployeeDaySummary]) --> Dedup{idempotencyKey already processed?}
    Dedup -- Yes --> Skip([Skip - already handled])
    Dedup -- No --> Send[SendNotification to=employeeUserId]
    Send --> GetSettings[transaction - NotificationSettingsDataSource.getByUserId employeeUserId]
    GetSettings -- not found - account deleted --> Dropped([Marked processed - notification dropped, logged])
    GetSettings -- throws --> Dlt([Sent to AppointmentEvent.EmployeeDaySummary_dlt topic, logged - no auto-retry])
    GetSettings -- found --> TypeAllowed{settings.business.schedule?}
    TypeAllowed -- No --> Ack([Marked processed - notification suppressed])
    TypeAllowed -- Yes --> Priority[In that transaction, for push and Telegram among the enabled channels: push counts if a device has a push token - DeviceDataSource.getByUserId, Telegram if a Telegram target is stored - NotificationTargetDataSource.hasTelegram]
    Priority --> Reached{Push or Telegram reaches the user?}
    Reached -- Yes --> Free[Outside that transaction: senderMap.channel.send employeeUserId notification for each of them - never email]
    Reached -- No --> Rest[Outside that transaction: senderMap.channel.send employeeUserId notification for each other enabled channel - email]
    Free --> Ack2([Marked processed])
    Rest --> Ack2
```
