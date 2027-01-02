# BookkMe Server

**BookkMe** is an appointment-booking platform for small businesses such as salons, barbers, studios, clinics and tutors. Clients pick a service, a staff member and a time, and get notified about their booking. The business manages its services, staff, working hours, clients and bookings in one place.

This repository holds the BookkMe backend. You can run it yourself to take bookings for your own business, study how it works, or change it to fit your needs, within the terms of the [license](#license). The Android, iOS and web apps that use it are in [bookkme-client](https://github.com/nocturneproperties/bookkme-client).

## Features

**For businesses**

- A business profile with contacts, a location and a logo
- Services and service groups with prices, durations and the staff who provide them
- Staff accounts joined by invite code, with separate view, edit and delete permissions per area
- Handing a staff member's upcoming bookings to someone else in one step, when they leave or are away
- A notice when a staff member asks to delete their account, who then can't be booked by clients
- Working hours, days off and extra working days for the business and for each staff member; a booking must fit both, and staff can follow the business weekly hours or its whole schedule
- A client list with import, notes, search and automatic matching to client accounts
- Suspending a client from booking online, while staff can still book them
- Booking requests you approve, decline or edit, or instant booking, and a booking link such as `bookkme.com/my-salon`; a booking that doesn't fit says which booking or working hours are in the way
- Pausing online booking for a while, without stopping staff from booking
- A limit on how many days ahead clients can book online, two years at most
- A minimum notice before an online booking, up to 7 days
- A list of pending requests that an appointment already blocks, so staff can move or decline them
- Appointment history with completion and no-show tracking
- A seven-digit reference on every booking, to quote on the phone or in a dispute and to search by
- Analytics per day and staff member, and client visit patterns, sent to the app without client names
- Reminders for clients at times the business picks, and an evening summary and 15-minute reminders for staff
- A 14-day demo, with a sample business or an empty one, started with one tap

**For clients**

- Passwordless sign-in with passkeys in the apps and the browser, or from a Telegram Mini App
- Booking, rescheduling and cancelling, with a choice of staff member and free time slots
- Upcoming bookings, history and saved businesses across every business they use
- Push, email and Telegram notifications in the language of their device, with a switch for each, including when the business moves or changes a booking

**For operators**

- One server process backed by MariaDB and Valkey (or Redis); database migrations run at startup
- Personal data encrypted with a key per person, with data export, erasure and retention rules for GDPR
- Limits on what one business or person can create, which you can raise one by one
- Prometheus metrics, structured logs and an OpenAPI description served with Swagger UI
- Draft privacy policy and terms of service in English, Polish and Ukrainian (`docs/legal/template`)

## Try it locally

You need **Docker** with Compose v2, **JDK 21**, about 4 GB of free memory and a Firebase service account key (a free Firebase project is enough; the server does not start without the file).

```sh
git clone https://github.com/nocturneproperties/bookkme.git
cd bookkme/deployment/dev
(printf '1;'; openssl rand -hex 32) > db/encryption.key
cp /path/to/your-firebase-key.json security/firebase-private-key.json
sh rollout-monolith.sh
```

The script starts MariaDB, Valkey and nginx, builds the server image and starts it. When it finishes:

- the API answers on `http://localhost:8085/api/`
- Swagger UI with every route is at `http://localhost:8085/api/monolith/internal/swagger`

Keep this setup on your own machine: it also starts a debug service, where `POST http://localhost/api/debug/sign_in` signs anyone in to any account by email alone. Neither the published images nor the self-hosting setup contain it.

This setup does not send email. It writes every message to the server log instead, verification codes included (`docker logs dev-monolith-1`), so you can sign up without a mail provider. Telegram notifications need your bot's token as `APPLICATION_TELEGRAM_BOT_TOKEN=<token>` in `deployment/dev/.env`, which git ignores.

To stop everything and keep the data:

```sh
docker compose -f monolith-compose.yml down
docker compose -f environment-compose.yml down
```

The operator tool `bookkme` does the same with `bookkme dev rollout` and `bookkme dev stop`, and `bookkme dev status` shows what is running ([operator guide](docs/operator-guide.md#work-on-the-dev-environment)).

## Self-hosting for your business

The [self-hosting permission](LICENSE-SELF-HOSTING.md) lets you run BookkMe to take bookings for your own business, with your staff and your clients using it, and lets a hosting provider or IT contractor run it for you. It does not let you offer BookkMe to other businesses.

`deployment/selfhost` is a Docker Compose setup for one host: the server, MariaDB, Valkey and an nginx reverse proxy.

### What you need

- A Linux server with Docker and Compose v2, at least 2 GB of memory, and ports 80 and 443 open
- A domain that points at the server, and a TLS certificate for it (for example from Let's Encrypt)
- A [Hostinger](https://www.hostinger.com/mail-api) mailbox with Mail API access, for verification codes and email notifications
- A Firebase project and its service account key, for push notifications
- The apps, built for your domain from [bookkme-client](https://github.com/nocturneproperties/bookkme-client)

### Steps

1. **Get the files and generate the secrets.**

   ```sh
   git clone https://github.com/nocturneproperties/bookkme.git
   cd bookkme/deployment/selfhost
   sh generate-secrets.sh
   ```

   This creates `.env` with random passwords and encryption keys, and the `secrets/` folder. Copy both somewhere safe and never change the keys: without them your data cannot be read.

2. **Fill in the first part of `.env`:**

   | Setting | Value |
   |---|---|
   | `BOOKKME_VERSION` | The release to run, one of the [`monolith/<version>` tags](https://github.com/nocturneproperties/bookkme/tags) |
   | `APPLICATION_DOMAIN_NAME` | Your domain, without `https://` |
   | `APPLICATION_EMAIL_SENDER_NAME` | The sender name on emails, such as your business name |
   | `APPLICATION_HOSTINGER_MAIL_TOKEN`, `APPLICATION_HOSTINGER_MAILBOX_ID` | Your Mail API token and the mailbox's resource ID (`AC…`) |

3. **Add your files:**

   - `secrets/firebase_key.json`, the service account key from your Firebase project (Project settings, Service accounts)
   - `certs/fullchain.pem` and `certs/privkey.pem`, your TLS certificate and its key
   - `well-known/assetlinks.json` and `well-known/apple-app-site-association`, which let the Android and iOS apps use passkeys on your domain (described in the [bookkme-client README](https://github.com/nocturneproperties/bookkme-client#3-connect-to-your-own-server))

4. **Start it.**

   ```sh
   docker compose up -d
   docker compose logs -f server
   ```

   The first start creates the database. Once the log says `Application started`, `https://<your domain>/api/user/legal` answers with status 200.

5. **Build the apps** for your domain from [bookkme-client](https://github.com/nocturneproperties/bookkme-client). An Android app you sign yourself also needs its certificate listed in `.env`: see [Android app passkeys](docs/configuration.md#android-app-passkeys).

6. **Publish your legal texts.** Fill in the templates in `docs/legal/template` for your business, have them reviewed, and publish them as described in [`docs/legal-documents.md`](docs/legal-documents.md). From then on everyone accepts the current versions when they sign up.

The published image is built for x86-64. For an ARM server, build it yourself (see [Building from source](#building-from-source)) and set `BOOKKME_IMAGE=bookkme-server` in `.env`.

### Keep it safe

- **Expose only the public routes.** The proxy in `deployment/selfhost/nginx.conf` forwards `/api/auth`, `/api/user`, `/api/business`, `/api/appointments`, `/api/notifications` and `/api/billing` and nothing else. If you use another reverse proxy, do the same and keep its rate limits: everything else the server answers, `/api/internal`, `/metrics` and Swagger UI included, needs no sign-in and must not be reachable from the internet.
- **Back up** the database every day, and keep `.env` and `secrets/` with the backups:

  ```sh
  sh backup.sh > backup.sql
  ```

  To restore, stop the server, load the file and start it again:

  ```sh
  docker compose stop server
  docker compose exec -T database sh -c 'mariadb -uroot -p"$MARIADB_ROOT_PASSWORD"' < backup.sql
  docker compose start server
  ```

  A backup still holds the data of people erased after it was made, so delete old backups on a schedule and say how long you keep them in your privacy policy.
- **Upgrade** by reading the entries in [`RELEASE_NOTES.md`](RELEASE_NOTES.md) between your version and the new one, backing up, setting `BOOKKME_VERSION` in `.env` and running `docker compose pull && docker compose up -d`. Migrations run when the new version starts. Versions follow semantic versioning; while the version is `0.x`, a minor release can contain breaking changes.

`cli/deployment/prod` and `cli/deployment/ansible` contain the production setup we run ourselves on Docker Swarm, with point-in-time backups, monitoring and a VPN. Use them as a reference; they are written for our own infrastructure and will need adapting.

## Documentation

| Topic | Where |
|---|---|
| Connecting the App Store for subscriptions and testing it in the sandbox | [`docs/app-store.md`](docs/app-store.md) |
| Connecting Google Play for subscriptions and testing it with licence testers | [`docs/google-play.md`](docs/google-play.md) |
| Every setting and secret file, Android app passkeys, Telegram sign-in, demo accounts, creation limits, feature flags | [`docs/configuration.md`](docs/configuration.md) |
| Security measures, privacy and GDPR, and what stays your responsibility as the data controller | [`docs/security-and-privacy.md`](docs/security-and-privacy.md) |
| Running the six services separately with Kafka, and how they communicate | [`docs/microservices.md`](docs/microservices.md) |
| Legal texts: templates, publishing a version, acceptance | [`docs/legal-documents.md`](docs/legal-documents.md), [`docs/legal/README.md`](docs/legal/README.md) |
| Operating our production with the `bookkme` command-line tool | [`docs/operator-guide.md`](docs/operator-guide.md) |
| What each push notification carries | [`docs/push-notifications.md`](docs/push-notifications.md) |
| Database diagrams and a diagram of every operation | [`docs/database`](docs/database/README.md), [`docs/operations`](docs/operations/README.md) |
| What changed in each release | [`RELEASE_NOTES.md`](RELEASE_NOTES.md) |

## Building from source

```sh
./gradlew build                                   # compile and test everything
./gradlew :service:appointments:domain:impl:test  # test one module
./gradlew spotlessApply                           # format the code
./gradlew :publishImageToLocalRegistry            # build the image bookkme-server:<version> into local Docker
```

Some tests start MariaDB, Valkey and Kafka with Testcontainers, so the tests need Docker running. The image is built for x86-64 unless you add `-Djib.from.platforms=linux/arm64`.

The server is written in Kotlin with Ktor, Koin, Exposed and Flyway, and speaks ProtoBuf (`Content-Type: application/protobuf`) rather than JSON.

```
src/            the single-server entry point that runs every service in one process
service/        authorization, user, business, appointments, notifications, billing, and a debug service for development only
core/           shared server, database, event and cache code
library/        money, permissions, validation, email, feature flags, scheduling and other building blocks
build-src/      Gradle convention plugins
deployment/     self-hosting setup, local development stack and our production setup
docs/           guides, database and operation diagrams, legal texts
```

[`AGENTS.md`](AGENTS.md) and `docs/agents/` describe the code conventions in detail.

## Support

BookkMe is maintained by a small team, and support is best effort. [GitHub issues](https://github.com/nocturneproperties/bookkme/issues) are for bugs only: include the version you run and the steps that reproduce the problem. Please do not report security vulnerabilities in a public issue; use GitHub's private vulnerability reporting for this repository instead.

Suggest features in [GitHub Discussions](https://github.com/nocturneproperties/bookkme/discussions), not in issues, and describe the problem you want solved. **Feature requests opened as issues will be closed.**

**We do not accept contributions.** Pull requests will be closed without review; this keeps the code, its licensing and its legal texts under one owner. You are welcome to fork the project and change your copy within the terms of the license.

## License

BookkMe is **source-available** under the **Functional Source License, Version 1.1, ALv2 Future License** (`FSL-1.1-ALv2`) — see [`LICENSE`](LICENSE) — plus an [additional permission for self-hosting](LICENSE-SELF-HOSTING.md).

- **Allowed:** reading, modifying and running the code for any purpose other than a competing product — internal use, non-commercial education and research, and self-hosting BookkMe to take bookings for your own business, with your own clients booking through it.
- **Not allowed:** offering BookkMe, or a product built from it, to other businesses — as a hosted service, as software you sell, or as part of a booking platform.
- **Becomes Apache 2.0 after two years:** each version is also licensed under the Apache License, Version 2.0 from the second anniversary of its release.
- **Earlier versions stay Apache 2.0:** versions published before the switch to FSL — every commit whose `LICENSE` file is the Apache License — were released under the Apache License, Version 2.0 and remain available under it.
