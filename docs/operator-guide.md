# Operator guide

`bookkme` is the command-line tool for operating BookkMe's production. It is one program with the Ansible playbooks, scripts and production configuration of its release inside, so it needs neither Java nor a checkout of this repository.

Every command names its environment right after `bookkme`: `bookkme prod …` or `bookkme dev …`. There is no default, and no setting or environment variable can fill it in. Only `bookkme update` and `bookkme --version` name none, because they are about the program itself. `bookkme prod` alone opens a menu with the same commands.

## Install

You need a Mac with Apple silicon or a Linux x64 machine, and:

- [GitHub's `gh`](https://cli.github.com), logged in with `gh auth login`. The install script uses it to check that this repository's publish workflow built the program.
- The full Ansible package, ansible-core 2.21 or newer: `brew install ansible`, or `pipx install --include-deps ansible`.
- The vault password, as described under One-time setup in [`cli/deployment/ansible/README.md`](../cli/deployment/ansible/README.md#one-time-setup).

```sh
curl -fsSL https://raw.githubusercontent.com/nocturneproperties/bookkme/main/cli/install.sh | bash
bookkme --version
```

The script puts `bookkme` in `~/.local/bin` and needs no root rights. It installs nothing when the checksum is wrong, when GitHub can't confirm who built the program, or when `gh` is missing.

## The vault

The vault is one encrypted file with every production secret: `~/.bookkme/vault.yml`. It lives outside the program and the checkout, so updating or removing `bookkme` never touches it. Git doesn't have a copy, so keep one of your own, and keep the vault password in your password manager.

### Take over the vault you have

**When:** production already runs and its vault is somewhere else, for example on another machine.

```sh
bookkme prod vault create --from <path of the vault>
```

It checks that your vault password opens the file, asks for confirmation and moves the file to `~/.bookkme/vault.yml`. To undo it, move the file back.

### Create a new vault

**When:** only for a new installation. A new vault gets new keys, which can't open the encrypted data of an existing one.

```sh
bookkme prod vault create
bookkme prod vault edit
```

The first command generates every key and password and lists the values only you know. The second opens the vault in `$EDITOR` to fill them in, and encrypts it again when you close the editor. To use another editor, name it: `bookkme prod vault edit nano`. One with its own window must wait until you close the file, as in `bookkme prod vault edit code --wait`, or your changes are lost. `cli/deployment/ansible/vault.example.yml` shows the expected structure.

`vault create` never replaces a vault that is already there.

### Update the vault

**When:** the release notes ask for it, or a deploy says that a generated value is missing.

```sh
bookkme prod vault update
```

It adds what this release needs and removes what is no longer used. It never replaces a value that is set. It lists the names of what it adds, generates and removes, and which values only you can fill in with `vault edit`, then asks before saving. Save a copy of the vault afterwards.

### Look something up

```sh
bookkme prod vault view
```

It shows the decrypted vault in your terminal. Nothing is written to a disk.

## SSH keys and access levels

The vault holds the list of every SSH key that may log in to the servers. A key that isn't on it is refused by the servers themselves, with `bookkme` or with plain `ssh`. Each operator has one of two levels:

| Level | Can run | Login |
|---|---|---|
| `operations` | `account`, `recovery`, `legal`, `flag`, `events` and `trace` commands | `operations`, which can only start these commands: no shell, file copy, port forwarding or Docker |
| `infrastructure` | The same, and deploys, `infra` and `backup` | `root` |

An infrastructure key is full access to the servers, so give it to as few people as possible.

### Add, change or remove an operator

**Check first:** the list needs every key that is still in use, your own included. Everything else stops working, and so does every login other than `root` and `operations`.

```sh
bookkme prod vault edit
bookkme prod infra apply --tags ssh
```

In the vault, each operator has a name in lowercase letters, a level and one or more public keys:

```yaml
vault_operators:
  anna:
    level: operations
    ssh_keys:
      - ssh-ed25519 AAAA…
```

Use a separate key for each person, since the servers take the operator's name from the key. Applying the list writes it to every server and ends the open connections of keys that lost their access. A list without the infrastructure key you are connected with is refused and changes nothing. The key only loses its access when the list is applied, not when you save the vault. Send a new operator the server's address and its host key fingerprint (`ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub` on the server) to compare on the first connection.

**Undo:** log in through the hosting provider's browser console and restore the previous key file. Each change leaves a dated copy next to it:

```sh
ls /root/.ssh
cp /root/.ssh/authorized_keys.<number>.<date>~ /root/.ssh/authorized_keys
```

If the login itself is refused, also delete `/etc/ssh/sshd_config.d/11-access.conf` and run `systemctl reload ssh`.

### Check your own access

**When:** your key was just added, or a command says that the server refuses you.

```sh
bookkme prod access check
```

It shows the name and level the server knows your key by, and changes nothing.

**With a vault,** every command that works on production data reads the address of the server that runs the database from it (`worker-1` in `vault_hosts`), so a change there counts from the next command on. This takes about a second and needs Ansible and the vault password. `--server <address>` checks another server and is not remembered.

**Without a vault,** name that server once, with the address you got when your key was added:

```sh
bookkme prod access check --server <address>
```

It is remembered in `~/.bookkme/server`, so leave out `--server` the next time. Another server shows your level too, but isn't remembered.

The server has its own part of `bookkme`, which `infra apply` installs. When it doesn't match yours, the command says whether to update `bookkme` or the server. After several refused attempts, newer servers ignore your address for a while, so wait a minute before trying again.

## Find an account

**When:** a request is about one person's account, and you need its id or state.

```sh
bookkme prod account find
```

It asks for the email address, which it never shows, and prints the account's id, its state (`active`, `dormant`, `demo`, `deletion requested`, `deletion scheduled`, `cancellation requested` or `erasure requested`), whether it is on hold, whether recovery is open and how many businesses it owns. It changes and records nothing. An `operations` key is enough, and you need no vault.

## Keep an account from being deleted

**When:** the account's data has to stay for a while, because the person asked to restrict its use instead of erasing it, or because it is needed for a legal claim.

**Check first:** who is asking, as the request procedure says.

```sh
bookkme prod account hold
bookkme prod account hold --request 142 --check
```

It asks for the request number and the email address, shows the account and sets the hold after you confirm. `--check` only shows the account. While the hold is set:

- The person can't delete the account in the app, and a deletion scheduled earlier waits. `account keep` can still cancel it.
- An account that nobody uses gets no warnings and isn't deleted.
- `account erase` refuses it.

The person can still use the account. An account whose erasure is already requested can't be held any more.

**Undo:** lift the hold once its reason has ended, and only after telling the person.

```sh
bookkme prod account release
```

If a deletion was scheduled before the hold, it goes on: the account is erased on the date the command shows, or within the hour if that date has passed. Warnings about an unused account start again from the first one.

## Erase an account

**When:** someone who can't use the app asks for the erasure of their account, or the request procedure says that an account has to go. Whoever can use the app deletes the account there.

**Check first:** the person confirmed the request, a second person compared the account's id with it, and the owner of a business exported the data they want to keep. An account on hold is refused until `account release` lifts the hold.

```sh
bookkme prod account erase --check
bookkme prod account erase
```

It asks for the request number and the email address, shows the account and how many businesses it owns, and schedules the erasure after you confirm. Those businesses are erased with it, including their employees, clients and appointments.

The account is erased 7 days later, as after a deletion in the app. It works as usual until then, and the person is told at once and again 2 days and 1 day before. `account find` shows the date.

**Undo:** within the 7 days, cancel it. The person can also do that in the app.

```sh
bookkme prod account keep
```

`account keep` also cancels a deletion the person asked for in the app. The server cancels it within a minute and tells the person.

If `account find` still shows `deletion requested` or `cancellation requested` after a few minutes, look at the server's log for the job `auth-handleRequestedDeletions`. An account put on hold in between stays at `deletion requested` until the hold is lifted.

### Erase at once

**When:** the request procedure says that the 7 days can't be waited out. It also works for an account whose deletion is already scheduled.

```sh
bookkme prod account erase --now
```

To confirm, type the account id it shows. The server erases the account within a minute and sends no notice. If the account gets or loses a business after it was shown, nothing happens and you start again.

To see that it is done, run `account find` a minute later: it no longer finds the address. If it still shows `erasure requested`, look at the server's log for the job `auth-reapplyErasures`.

**It can't be undone.** Never delete an account's rows with SQL: that skips the other services, and a restored backup would bring the account back.

## Let someone back into their account

**When:** someone lost every passkey but still reads the account's mailbox. How recovery works is in [`email-verification.md`](email-verification.md#account-recovery).

**Check first:** who is asking, as the request procedure says.

```sh
bookkme prod recovery open
bookkme prod recovery open --request 142 --hours 24
```

It asks for the request number and the email address, shows the account and opens recovery for 48 hours after you confirm. `--hours` takes 1 to 720, and `--check` only shows the account. The person can start at once, and recovery closes by itself once they used it. Demo accounts, and Telegram accounts without a real address, can't be recovered this way.

**Undo:** close it early.

```sh
bookkme prod recovery close
```

### Tell people to update the app

**When:** once, after the app version with the new passkey domain is in the stores. It reaches the people whose recovery a server update opened and who haven't recovered yet.

```sh
bookkme prod recovery announce --check
bookkme prod recovery announce
```

It shows how many people get the notice and asks before requesting it. The server then sends the emails and pushes, at most 100 people every 5 minutes, and opens recovery for 7 days from that moment. Running it again tells nobody twice. **It can't be undone.**

## Publish a legal document version

**When:** a new version of the privacy policy, the terms or the data processing agreement is final in English, Polish and Ukrainian, and the site that has it is deployed. This is step 4 of [Updating the legal documents](legal/updating.md#6-publish). What a version is and whom it affects is in [`legal-documents.md`](legal-documents.md).

**Check first:** open the version's page in every language, and compare the date it names with the one you publish. The command checks that the pages exist, not what they say.

```sh
bookkme prod legal publish privacy 2027-03-01 --effective '2027-03-01 00:00:00' --check
bookkme prod legal publish privacy 2027-03-01 --effective '2027-03-01 00:00:00'
```

Name the document (`privacy`, `terms` or `dpa`) and the version as in the address of its page, `https://bookkme.com/privacy/2027-03-01`. That address is what the apps link to. `--effective` is the moment it takes effect in UTC. The command shows the version in effect and that moment, asks for the request number and publishes after you confirm. `--check` only shows.

When the version takes effect later, the command then shows whom a notice reaches, asks what changed in each language and whether to announce it now, under the same request number. If you say no, the version stays published, and you [announce it](#announce-a-legal-document-version) later with the command it names.

It refuses a version:

- whose page is missing in any of the three languages,
- that is already published,
- that would never apply, because another one took effect later or takes effect at the same moment.

It warns when the moment is now or in the past. The version is then required at once: the privacy policy and the terms for every sign-up, and each of the three for creating a business and starting a demo.

**It can't be undone.** A published version is never edited or deleted, because it is the record of what people accepted. To correct a mistake, publish a new version.

## Announce a legal document version

**When:** the version is published and changes something people must know in advance, and you didn't announce it while publishing. The last person has to be told at least 15 full days before it takes effect. This is step 5 of [Updating the legal documents](legal/updating.md#6-publish).

**Check first:** open the version's page once more. After the announcement its text can't change any more. Have the approved lines that say what changed ready in English, Ukrainian and Polish ([Updating the legal documents](legal/updating.md#2-draft)).

```sh
bookkme prod legal announce privacy 2027-03-01 --check
bookkme prod legal announce privacy 2027-03-01
```

The privacy policy and the terms go to every account, the data processing agreement only to people who own a business. Accounts being erased are left out, and people who sign up later aren't told, because they accept the version at sign-up or in the app.

The command shows how many people the notice reaches by email, push and Telegram, how many it can't reach, and how long the sending takes. Email goes to everyone with a real address, also when they turned email off. Whether someone who signed in with Telegram added a real address can't be read from the database, so those are counted separately as "up to". It then asks for the request number and for what changed, one line of at most 400 characters in each language. Every document needs it. The command shows the three lines again and marks the accounts after you confirm. The email and the Telegram message carry the line in the person's language; the push only names the document and the date. It sends nothing itself: the server sends at most 12 notices every 10 minutes, about 1,700 a day, to stay within the mail provider's limits.

When the last person would be told less than 15 days ahead, it warns and makes you type the version instead of `y`. Only a legal obligation or an immediate danger allows that.

It refuses a version that isn't published, is already in effect or was already announced. Run it with `--check` later to see how many accounts are still marked. None left means that every notice is queued. A notice whose email fails is tried 3 times and then raises the `EventsExhausted` alert ([replay it](#replay-parked-events)).

**It can't be undone.**

## Turn a feature on or off

**When:** a feature behind a flag goes live, or has to be switched off without a deploy. What each flag turns on is in [Feature flags](configuration.md#feature-flags).

**Check first:** the release notes of the server and the apps, which say what has to be ready before a flag is turned on. If a new app version puts a feature people already use behind a flag, turn the flag on before that version is released, or the update hides the feature. Never turn on `subscription_required` before a store is connected: owners would need a subscription that nobody can buy.

```sh
bookkme prod flag list
bookkme prod flag set <flag> on --check
bookkme prod flag set <flag> on
```

`flag list` shows every flag the server knows, whether it is on, whether the apps can see it and which service owns it. It changes and records nothing. `flag set` takes the flag and `on` or `off`, asks for the request number and changes it after you confirm. `--check` only shows what would change. It refuses a flag the server doesn't know and one that is already in that state.

The change applies at once to everyone, without a restart. The apps read the flags when they start, so an app that is already open keeps the old value until its next start.

**Undo:** set the flag back.

## Replay parked events

**When:** the `EventsExhausted` alert fires, and what made the events fail is fixed. The alert means that a service failed to handle an event for about 25 minutes, all its retries included, for example because the mail provider was down, or when the service can't read it at all (`Cannot decode an event, parking it` in the log). Until it is replayed, its work isn't done: a parked `auth.user_deleted` is an erasure that hasn't run. How parking works is in [Exhausted events](exhausted-events.md).

**Check first:** why the events failed. Look in the server's log for `Error while processing event for topic`, and [follow the trace](#follow-a-request-through-the-logs) that line names to see what led to it. If the cause is still there, they fail again. A fix in the code needs no command, because every start of the server replays all parked events. Before replaying an `auth.device_created` parked before 0.27.0, read [Device events after account scoping](exhausted-events.md#device-events-after-account-scoping).

```sh
bookkme prod events list
bookkme prod events replay notifications appointment.cancelled --check
bookkme prod events replay notifications appointment.cancelled
```

`events list` shows how many events are parked for each service and topic, since when, and whether their replay is already requested. That includes events the server will still retry by itself, which raise no alert. It shows nothing of what an event contains, and changes and records nothing. The alert names the same service as a consumer group: `auth_group` is `authorization`, every other one is the service's name with `_group`.

`events replay` takes the service and the topic as the list shows them, asks for the request number and requests the replay of all their parked events after you confirm. `--check` only shows how many that are. If their number changes after it was shown, nothing happens and you start again. The server then replays them within a minute.

Run `events list` again two minutes later. Events that are gone were handled. One that is still there failed again, or this version of the server can't replay it, which its log says as `Cannot replay a parked event`. [Exhausted events](exhausted-events.md#operator-steps) says what to do then. A parked event is deleted after 30 days, replayed or not.

**It can't be undone.**

## Follow a request through the logs

**When:** you want to know what one request or scheduled job did: which events it sent, who handled them, which notifications went out and where it failed.

**Check first:** the trace id, 32 digits and letters. It is in the `X-Trace-Id` header of every answer, in every log line after `trace=`, and in the `trace` column of a waiting or parked event.

```sh
bookkme prod trace 4bf92f3577b34da6a3ce929d0e0e4736
```

It prints every log line of that trace, oldest first, and changes and records nothing. Each line names its step and the step that caused it:

```
[trace=4bf92f3577b34da6a3ce929d0e0e4736 event:91c2… request:07ab…]: Handled event appointment.cancelled, consumer group: notifications_group
```

| Step | What it is |
|---|---|
| `request:…` | A request. Its last line says who sent it: `by user:<id>`, `anonymous` or `internal:<service>` |
| `event:…` | One event, in every service that handles it, its retries and replays included |
| `job:<name>` | One run of a scheduled job |

- The logs are kept for 14 days. The oldest 5,000 entries of a trace are shown, and the command says when there are more.
- The lines hold ids of users and devices, but no names, addresses, phone numbers or tokens. Treat them as personal data all the same.
- A new line takes a few seconds to appear.
- A change made with `bookkme` itself has no request. What the server does because of it, such as an erasure, is in the trace of the job that picked it up, and who asked for it is in [the record of operations](#the-record-of-operations).

In Grafana, the dashboard `Trace` shows the same lines for an id.

## The record of operations

Every change to an account or a feature flag, every published or announced legal document version and every requested replay is recorded in the same step as the change itself: the time, the operator, the command, the request number and the result, without anything about a person. The operator's name comes from the SSH key. A change that can't be recorded doesn't happen.

The commands can't read or edit the record. Someone with the infrastructure level reads it on the database's server:

```sh
docker exec -it $(docker ps -qf label=com.docker.swarm.service.name=monolith_database) sh -c 'mariadb -uroot -p"$MARIADB_ROOT_PASSWORD" -e "SELECT * FROM operations.operation_record ORDER BY id DESC LIMIT 50"'
```

When a command says that the connection ended without an answer, look at the account, the list or the record before you repeat it.

## Work on the dev environment

The dev environment is a few containers on your own machine. These commands use only the Docker on that machine, whatever Docker context is selected, and need no confirmation. What to install and create before the first rollout is under [Try it locally](../README.md#try-it-locally).

### Start and stop it

```sh
bookkme dev rollout
bookkme dev rollout --microservices
bookkme dev stop
```

`rollout` builds the server from the checkout you are in, as it is, and starts it with its database, cache and nginx. It runs `deployment/dev/rollout-monolith.sh`, or `rollout.sh` for the six services with Kafka, and stops at the first step that fails. Run `stop` before you switch from one to the other. `stop` works from any folder. It removes the containers and keeps their data for the next rollout.

### See what is running

```sh
bookkme dev status
```

It lists the containers and then tests the way a phone takes to them. `local.bookkme.app` and `local-app.bookkme.app` send each request back to the VPN address it came from, so a phone needs all of this on your machine:

| Part | Needed for |
|---|---|
| The VPN | Both addresses |
| The SOCKS5 proxy on port 8889 | The mobile apps, on `local.bookkme.app` |
| The HTTP proxy on port 8082 | The web app and the Telegram Mini App, on `local-app.bookkme.app` |
| The web app's dev server on port 8081, from `bookkme-client` | `local-app.bookkme.app` |

A missing part is only a warning, since the API still answers on `http://localhost/api/`. An address that needs it is shown as not tested. When every part is there, the command sends a request to each address through its proxy. If only the web app's address fails, check that its dev server accepts connections from outside `localhost`.

### Let a phone reach it

**Check first:** the phone and your machine are on the same network, and [`gost`](https://gost.run) 3 is installed (`brew install gost`).

```sh
bookkme dev proxy --phone 192.168.1.16
```

It runs both proxies and shows the address and ports to enter on the phone. `--phone` is the phone's own address, from its Wi-Fi settings. It is remembered in `~/.bookkme/phone`, so name it again only when it changes. The proxies lead into the VPN, so they refuse every device other than that phone and your machine. On another network, check the phone's address before you start them, since the remembered one may belong to someone else there.

**Undo:** Ctrl+C stops both.

### Use the other commands on it

`bookkme dev account …`, `bookkme dev recovery …`, `bookkme dev legal …`, `bookkme dev flag …` and `bookkme dev events …` do the same on the local Docker stack, without SSH, and record the operator as `dev`. `bookkme dev trace <id>` reads the logs of its containers, the six services included, and finds nothing from before the last rollout, which replaces them. `legal publish` checks the pages of the public website there too. The stack must be running, and the server must have started on its database once.

## Update or go back

```sh
bookkme update
bookkme update 0.1.0
```

The first command installs the newest version, the second exactly the one you name, for example to go back. Both run the install script that is part of your `bookkme`, with the same checks as the first installation, so `gh` must be logged in. If something is wrong, your version stays. Your vault and backups are never touched. `bookkme` doesn't look for new versions on its own.

If `bookkme update` itself doesn't work, run the [install script](#install) again. It takes a version too:

```sh
curl -fsSL https://raw.githubusercontent.com/nocturneproperties/bookkme/main/cli/install.sh | bash -s -- 0.1.0
```

To remove `bookkme`, delete `~/.local/bin/bookkme`.

## Before a command changes production

A command that changes production first runs in check mode and shows what would change. Then it asks for confirmation, naming production again. Any answer but `y` leaves everything as it was, and so does a check that fails. To see only the check, add `--check`, or use `infra check` for the infrastructure.

The commands work with the files in the installed release, not with your checkout. `bookkme --version` shows which release that is.

## Deploy the server

**When:** a new version is published, or the running one has to be replaced by an earlier one.

**Check first:** read the version's upgrade steps in [`RELEASE_NOTES.md`](../RELEASE_NOTES.md). If it has migrations, [rehearse them](#rehearse-the-migrations-of-a-version). If it changes what the legal texts say, check whether it [has to wait for them](legal/updating.md#5-choose-the-effective-date).

```sh
bookkme prod deploy server 0.25.0 --check
bookkme prod deploy server 0.25.0
```

The check shows the running version next to the requested one. The check doesn't start the new version, so it can't tell whether that will work.

- `--stop-first` stops the old server before the new one starts. Use it only when the release notes ask for it, because the app is down in between.
- `--first` creates the server's stack on a new installation. Without it, a stack that doesn't exist yet is refused, so a wrong name never starts a second copy.

Each server version states the oldest `bookkme` that can deploy it. If yours is older, nothing happens and the command shows how to install the right one.

**Undo:** deploy the previous version with the same command. Migrations that already ran stay applied. Versions before 0.25.0 are refused, because they read their keys from environment variables: deploy one with the deployment files of its own release (tag `monolith/<version>`).

## Deploy the website or the web app

```sh
bookkme prod deploy site 1.0.0
bookkme prod deploy webapp 1.0.0
```

`--check` and `--first` work as for the server. **Undo:** deploy the previous version.

## Check and apply the infrastructure

**When:** after installing a `bookkme` release that changes nginx, monitoring, the VPN or anything else around the app, or to see whether the servers still match the release.

```sh
bookkme prod infra check
bookkme prod infra apply
bookkme prod infra apply --tags nginx,monitoring
```

`infra check` changes nothing. `infra apply` shows the same and then asks. The tags are listed under Commands in [`cli/deployment/ansible/README.md`](../cli/deployment/ansible/README.md#commands).

When applying the VPN creates a new device, it saves that device's config in `~/.bookkme/vpn-clients` and says so. The file holds a private key, so import it into WireGuard and delete it. How to get an existing device's config again is under VPN clients in [`cli/deployment/ansible/README.md`](../cli/deployment/ansible/README.md#vpn-clients).

**Undo:** install the previous `bookkme` release and run `infra apply` again.

## Set up new servers

**When:** on a new installation, or when a release adds a stack that production doesn't have yet.

```sh
bookkme prod infra bootstrap
bookkme prod infra bootstrap --tags backup
```

It does what `infra apply` does and also creates missing stacks. It asks without showing a preview, because the check can't run on a server that has no Docker yet. Once the servers are set up, `--check` shows what it would do.

## Fetch the backups

**When:** before a restore drill or a rehearsal.

```sh
bookkme prod backup fetch
```

It copies the encrypted backups to `~/.bookkme/backups`, removes local copies that production has already deleted, and doesn't change production. Fetch again regularly or delete the folder, so that no copy outlives the 30 days the backups are kept.

## Test that the backups restore

**When:** once a month, and before a real restore. It needs Docker, `gpg` and the backups' private key.

```sh
bookkme prod backup drill
bookkme prod backup drill --until '2026-11-02 14:30:00'
```

It restores the fetched backups into a throwaway database on your machine and prints the number of rows per table. `--until` restores up to a moment in UTC. The keys come straight from the backup server and are never saved on your machine. What the output means is under Restore drill in [`cli/deployment/ansible/README.md`](../cli/deployment/ansible/README.md#restore-drill).

## Rehearse the migrations of a version

**When:** before deploying a server version with new migrations. Fetch the backups first.

```sh
bookkme prod backup rehearse 0.25.0
bookkme prod backup rehearse --checkout ~/bookkme
```

It restores the backups like the drill, runs the version's migrations on the copy and lists every table whose number of rows changed. Each of them must have changed on purpose. The first form downloads the migrations of a published version from GitHub. A version that needs a newer `bookkme` is refused, as in a deploy. The second uses a checkout, to test migrations before they are released. Both take `--until`.

## Release a new version

A change to nginx, an alert, a playbook or anything else in `cli/deployment` reaches `bookkme` only through a release. The version is independent of the server's.

1. Raise `version` in `cli/build.gradle.kts` and describe the change in `cli/RELEASE_NOTES.md`, in the same pull request as the change.
2. After the merge, create a release on GitHub with the new tag `bookkme-cli/<version>` and write its notes. Don't mark it as the latest release, which stays the server's.
3. The `Publish CLI` workflow tests and builds the binaries and attaches them to the release. Until it finishes, installing or updating to this version fails. It refuses a tag that differs from the version or has no release notes, and it never connects to production.
4. When the workflow is done, run `bookkme update`.

To try a change before releasing it, build it from a checkout with [GraalVM](https://www.graalvm.org) 25 in `GRAALVM_HOME`. Such a build only works in check mode:

```sh
./gradlew :cli:nativeCompile
cli/build/native/nativeCompile/bookkme prod infra check
```
