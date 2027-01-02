# Running as microservices

BookkMe is made of six services:

| Service | Responsibility |
|---|---|
| `auth` | Accounts, sign-up and email changes with email verification, passkey and Telegram sign-in, access tokens, devices |
| `user` | Profiles, legal document versions and acceptance, data export |
| `business` | Businesses, services, staff and invitations, permissions, clients, price quotes |
| `appointments` | Booking requests, approvals, appointments, schedules and history |
| `notifications` | Push, email and Telegram notifications, device tokens, notification settings |
| `billing` | Subscriptions for online booking; still being built; [App Store](app-store.md) and [Google Play](google-play.md) purchases work once each is connected; while its flag `subscription_required` is off, everyone can use every feature without one |

The same code runs in two ways:

- **As one server** (the default in the [README](../README.md)). All six services start in one process and pass events to each other in memory. You only need MariaDB and Valkey. This is what we run in production, and it is the right choice for a single business.
- **As six separate services.** Each service has its own entry point, its own image and its own database user that can only reach its own schema. The services send events to each other through **Apache Kafka** and call each other over internal HTTP. Choose this when you need to scale or deploy the services independently.

## Try it locally

Create the two local files described under [Try it locally](../README.md#try-it-locally) in the README, then:

```sh
cd deployment/dev
sh rollout.sh
```

The script starts MariaDB, Valkey, Kafka (with Kafka UI on `http://localhost:8080`) and nginx, builds an image for each service and starts them. nginx on `http://localhost` routes `/api/auth`, `/api/user`, `/api/business`, `/api/appointments`, `/api/notifications` and `/api/billing` to the matching service, and each service serves its own Swagger UI, for example `http://localhost/api/appointments/internal/swagger`. Ports `8000`–`8004` and `8006` are Java debugger ports, one per service, so you can attach your IDE. The script also starts a debug service at `/api/debug`, which signs anyone in by email alone, so keep this setup on your own machine. `bookkme dev rollout --microservices` runs the same script ([operator guide](operator-guide.md#work-on-the-dev-environment)).

## Configuration

Each service takes the variables from [Configuration](configuration.md), with its own values; `deployment/dev/service/<service>.env` has an example for each. The differences from the single server:

| Variable | Purpose |
|---|---|
| `APPLICATION_SERVICE_NAME` | `auth`, `user`, `business`, `appointments`, `notifications` or `billing`; it also sets the route prefix `/api/<name>` |
| `APPLICATION_DB_USER`, `APPLICATION_DB_PASSWORD` | The service's own database user, with rights on its own schema and, for every service but `auth` and `billing`, on its `<service>_short_retention` key schema |
| `APPLICATION_KAFKA_HOSTS` | Kafka bootstrap servers, separated by commas |
| `APPLICATION_<SERVICE>_SERVICE_HOSTNAME` | Where to reach the other services it calls, on port 80 |

Each service needs these secrets, as [files](configuration.md#secret-files) or, for those that have one, as variables:

| Secret | Services |
|---|---|
| `subject_master_key`, `blind_index_key` | Every service, with the same values everywhere |
| `signing_key_encryption_key` | `auth` and `business`, which sign tokens |
| `hostinger_mail_token` | `auth` and `notifications` |
| `email_code_secret` | `auth` |
| `firebase_key`, `telegram_bot_token` | `notifications` |
| `app_store_private_key`, `google_play_service_account` | `billing` |

`auth` needs `APPLICATION_PASSKEY_ORIGINS`, `auth` and `notifications` also need the other email settings, `notifications` needs `APPLICATION_TELEGRAM_BOT_USERNAME` for confirmation links, and `auth` needs `APPLICATION_NOTIFICATIONS_SERVICE_HOSTNAME` to have the bot send them. `billing` needs the other four `APPLICATION_APP_STORE_*` settings when the App Store is connected, `APPLICATION_GOOGLE_PLAY_PACKAGE_NAME` when Google Play is connected, and `APPLICATION_STORE_PRODUCT_SUFFIX` for test apps. `user` needs the hostname variables of `auth`, `business`, `appointments`, `notifications` and `billing` to build a personal data export.

## Images

`./gradlew :service:<service>:microservice:publishImageToLocalRegistry` builds one service's image (`<service>` is `authorization`, `user`, `business`, `appointments`, `notifications` or `billing`). Release images are published as `ghcr.io/nocturneproperties/bookkme-<service>:<version>`. `cli/deployment/prod/microservice` and `cli/deployment/prod/kafka` show a Docker Swarm setup for this mode.

Deploy `cli/deployment/prod/microservice` once per service, as its own stack. Create the secrets above with `docker secret create` first, plus `mariadb_encryption_key`, and the overlay networks `operational` and `storage`. Label the node that keeps the data `database=true`. Write the service's variables to `microservice.env`, without the secrets, and set in the shell `APPLICATION_SERVICE_IMAGE`, `APPLICATION_SERVICE_VERSION`, `APPLICATION_SERVICE_NAME`, `APPLICATION_DB_USER`, `APPLICATION_DB_PASSWORD`, `APPLICATION_DB_PORT`, `APPLICATION_REDIS_PASSWORD`, `SERVICE_DB_ROOT_PASSWORD` and `SERVICE_DB_SCHEMA` (the service's name, but `authorization` for `auth`). `auth`, `business`, `notifications` and `billing` add their own file from `ext/`; a token or key you don't use still needs its secret, with an empty line in it:

```sh
docker stack deploy -c microservice-container-compose.yml -c ext/auth-extension.yml auth
```

## How the services communicate

Each service owns its data and never reads another service's database. They work together in two ways:

- **Events** for anything that happened. A service announces a change, such as `appointment.request_created`, `business.client_deleted` or `auth.user_deleted`, and every service that cares reacts to it in its own time. Notifications, for example, reacts to booking requests, approvals and cancellations by sending pushes, emails and Telegram messages, and every service deletes its own data when it receives `auth.user_deleted`.
- **Internal HTTP calls** for data a service needs right away, such as the booking flow asking `business` for a service's price and duration. These routes live under `/api/internal` and need no sign-in, so they must never be reachable from the internet.

Events are reliable:

- **Transactional outbox.** A service saves an event in its own `outbox_event` table in the same database transaction as the change it describes. A background relay publishes saved events afterwards. A failed change never produces an event, and an event is not lost when Kafka is down; it waits in the outbox.
- **At-least-once delivery, handled once.** An event can arrive more than once, after a crash or a restart, so each consumer records which events it has handled in Valkey and skips the repeats.
- **Retries and parking.** A failed handler is retried twice within about a second through a retry topic of its own, then after 1, 4 and 16 minutes from an `exhausted_event` table. After the last attempt the event stays parked there and raises a metric for alerts. Parked events are replayed on the next start, or when an operator asks for it, and are deleted after 30 days.

The single server uses exactly the same producers, outbox and consumers, with an in-memory transport in place of Kafka. Events are encoded as ProtoBuf and described by the `client` module of the service that publishes them. [`transactional-outbox.md`](transactional-outbox.md) and [`exhausted-events.md`](exhausted-events.md) go into detail.
