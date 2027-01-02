# bookkme release notes

## 0.3.0

Shows everything one request or scheduled job caused in the logs.

- `bookkme prod trace <id>` and `bookkme dev trace <id>` print every log line of a trace, oldest first; a request's id is in the `X-Trace-Id` header of its answer. It needs a server of 0.27.0 or newer.
- Sets up, backs up and restores the schema `billing` of server 0.27.0, `events` covers its parked events and `flag` its feature flags; follow the upgrade steps in that version's release notes.
- `bookkme prod vault update` adds the five `vault_app_store_*` values, empty, which connect the App Store in server 0.27.0; `deploy server` refuses to run with only some of them, and `infra apply --tags nginx` adds the rate limit for Apple's and Google's notifications.
- It also adds `vault_google_play_package_name` and `vault_google_play_service_account`, empty, which connect Google Play; `deploy server` refuses only one of them.
- `backup rehearse` also works with a backup taken before a service existed, and with a server version that lacks one.
- **Before using any command on production data**, deploy server 0.27.0 and run `bookkme prod infra apply --tags ssh`, as the program on the server changed.
- `bookkme prod infra apply --tags monitoring` adds the alert `OutboxStuck` and the Grafana dashboard `Trace`, and leaves cached files out of `ContainerHighMemoryUsage` and the memory panels, so Alloy no longer keeps that alert firing. `--tags nginx` keeps cached logos from repeating an old trace id.

## 0.2.0

Reads the server's address from the vault and moves the production deployment into `cli/deployment`; nothing changes on the servers.

- Commands on production data (`access check`, `account`, `recovery`, `legal`, `flag`, `events`) take the server's address from the vault, so `--server` is only needed without one; delete `~/.bookkme/server` if you have a vault, as it is no longer read.
- The `make` targets are gone, except `syntax` and `lint`; use the `bookkme` command for each.
- `bookkme prod vault create --from` no longer leaves a link where the vault was; delete one an earlier version left.
- `bookkme prod infra apply` saves a VPN config only for a device it just created, or for every device in `vpn_clients` when the VPN's subnet changed; delete the files in `~/.bookkme/vpn-clients` you have imported.
- Before pulling this change, move every file Git ignores out of `deployment/ansible` and `deployment/prod`, as Git leaves them behind there; `git status --ignored deployment` lists them.

## 0.1.1

Fixes applying the monitoring stack, which 0.1.0 can't do.

- `bookkme prod infra apply --tags monitoring` no longer fails with `only updates to Labels are allowed`; run it after updating, so the alerts get their new texts.
- `infra check`, `--check` and every deploy stop before changing a stack when one of its Docker configs changed without a new name.

## 0.1.0

The first release of the operator command-line tool.

- `bookkme prod deploy server|site|webapp <version>` shows the running and the requested version, asks and deploys; `--check` only shows, `--first` creates the stack, and `--stop-first` (server) stops the old server first.
- `deploy server` and `backup rehearse` refuse a server version that needs a newer `bookkme` and show how to install it.
- `bookkme prod infra check` shows what applying the infrastructure would change, `infra apply` applies it after asking, and `infra bootstrap` also creates missing stacks; `--tags` limits each to some parts.
- `bookkme prod backup fetch` copies the encrypted backups to `~/.bookkme/backups`, and `backup drill` test-restores them on your machine; delete the old copies in `deployment/ansible/backups`.
- `bookkme prod backup rehearse <version>` runs the migrations of a published server version on the fetched backups, and `--checkout <folder>` those of a checkout.
- `bookkme prod` opens a menu with the same commands.
- `bookkme update` installs the newest `bookkme` with the same checks as the install script, and `bookkme update <version>` a given one, for example to go back.
- `bookkme prod vault create` generates the vault of a new installation in `~/.bookkme/vault.yml`, and `--from <file>` takes over an existing one; run it before any other command.
- `bookkme prod vault edit` opens the vault in your editor, or in the one you name, such as `vault edit nano`.
- `bookkme prod vault update` adds what a release needs without replacing a set value, after listing what changes, and `vault view` shows the vault.
- Only the SSH keys listed under `vault_operators` in the vault can log in to the servers, with the level `infrastructure` or `operations`; before the first `infra apply`, run `vault update` and add every key still needed with `vault edit`, or the run stops.
- `bookkme prod access check --server <address>` shows the name and level the server knows your key by, and which side to update when the server and `bookkme` don't match.
- `bookkme prod account find` finds an account by its email address, with an `operations` key and without the vault.
- `bookkme prod account hold` and `release` set and lift the deletion hold; each takes a request number and is recorded, like the next two.
- `bookkme prod account erase` schedules the same erasure as a deletion in the app, 7 days later and with the same notices; `--now` erases within a minute, after you type the account id.
- `bookkme prod account keep` cancels a scheduled erasure, also one the person requested in the app.
- `bookkme prod recovery open`, `close` and `announce` replace the SQL of `make account-recovery` and `make announce-recovery`; each takes a request number and records the change in `operations.operation_record`. Run `infra apply --tags ssh` before the first use, and again after the first deploy of a new installation.
- `bookkme prod legal publish <privacy|terms|dpa> <version> --effective '<UTC time>'` publishes a legal document version once its page is live in English, Polish and Ukrainian; it takes a request number, is recorded, and replaces the insert in NocoDB. For a version that takes effect later, it then asks whether to announce it.
- `bookkme prod legal announce <privacy|terms|dpa> <version>` has the server tell people about a published version before it takes effect, with what changed in each language, once per version; `--check` shows whom it reaches, and later how many accounts are still marked.
- `bookkme prod flag list` shows the server's feature flags, and `flag set <flag> on|off` turns one on or off for everyone without a restart; it takes a request number and is recorded.
- `bookkme prod events list` shows how many events are parked for each service and topic, and `events replay <service> <topic>` has the server handle them again within a minute; it takes a request number, is recorded and replaces the SQL.
- `bookkme dev account`, `bookkme dev recovery`, `bookkme dev legal`, `bookkme dev flag` and `bookkme dev events` do the same on the local Docker stack.
- `bookkme dev rollout` builds the server from the checkout you are in and starts it on the local Docker, as five services with `--microservices`; `dev stop` stops the stack and keeps its data.
- `bookkme dev status` shows what is running and which part a phone still needs to reach it, and `dev proxy --phone <address>` lets one phone in until Ctrl+C; the proxies need `gost` 3.
- `backup drill` and `backup rehearse` can restore a database that has the record of operations.
- The `SSHLogin` alert no longer fires for the restricted `operations` login.
