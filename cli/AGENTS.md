# bookkme command-line tool — Playbook

The operator's tool: a native Kotlin binary with the deployment files embedded. Claude Code loads this file through `cli/CLAUDE.md` whenever it reads a file under `cli/`; every rule in the root `AGENTS.md` still applies, except where "What differs from the server" says otherwise. Read it before changing the CLI's workflows (`.github/workflows/cli-*.yml`) or its install script too. How operators use the tool is in `docs/operator-guide.md`; keep that guide current in the same change.

## Structure

```
com.bookk.cli
  Main.kt                  builds everything by hand and exits with the code
  CommandRefused, Environment, ExitCode   what every package may use
  command/                 what the operator types, the CLI's routes
    BookkmeCli             the first word: --version, the environment, then the menu or one command
    Menu, CommandRunner    the interactive menu, and running one command
    UpdateCommand          the one command without an environment
    CommandTree            which groups exist for prod and dev
    Operations             everything the commands may call
    base/                  BookkmeCommand, ProgramCommand, CommandGroup, Version
    <group>/               <Group>Commands.kt (the group) and one <Group><Verb>Command per command
  account/                 finding, holding and erasing an account, opening, closing and announcing recovery
  legal/                   publishing a legal document version once its pages are live, and announcing it
  flag/                    listing the server's feature flags, turning one on or off
  event/                   listing the parked events, requesting their replay
  trace/                   printing the log lines of one request or job
  vault/                   creating, taking over, updating, editing and viewing the vault
  backup/                  restoring the fetched backups on the operator's machine
  dev/                     starting, stopping and checking the dev stack, and the proxies for a phone
  access/                  checking the access, and the ways to a server: OperationsLogin (prod), DevStack (dev)
  ansible/                 running the embedded playbooks
  release/                 what this build is, which files it embeds, what a server release needs, updating the tool
  system/                  the operator's machine: terminal, programs, ~/.bookkme
```

The layers are the server's, as packages instead of modules:

| Server | CLI | What it does |
|---|---|---|
| route | `command/<group>/<Group><Verb>Command` | declares the options and arguments, calls one operation, nothing else |
| operation | `CreateVault`, `OpenRecovery`, `DrillBackups`, `CheckAccess` | one class per use case: guards, shows, asks, changes, reports |
| datasource | `Accounts`, `Playbooks`, `VaultWriter`, `RestoreScript`, `ServerReleases`, `DevContainers` | runs the programs, talks to the server, touches files |

**Dependencies point one way:** `command` → `account`, `legal`, `flag`, `event`, `trace`, `vault`, `backup`, `dev` → `access` → `ansible` → `release` → `system`. No package imports from `command/`, and `system/` imports only from the root package. A new import against this order means the class is in the wrong package.

## What differs from the server

- **An operation is one class without an interface and without `Impl`,** since nothing is split into modules. An interface exists only where something real has two implementations or the edge of the machine must be replaced in tests: `Console`, `Programs`, `OperationsServer`, `TraceLogs`.
- **A refusal is thrown, not returned.** `CommandRefused(message)` replaces `Result` and `sealed interface Error`; `CommandRunner` is the only place that catches it. The message says what is wrong, that nothing was changed (only when that is certain) and what to do next.
- **No Koin and no reflection,** for the native binary. `Main.kt` builds the shared objects, and `<Package>Operations` (`VaultOperations`, `BackupOperations`, `AccountOperations`, `LegalOperations`, `FlagOperations`, `EventOperations`, `DevOperations`) builds the operations of its package.
- **Nothing suspends.** The tool does one thing at a time and waits for the programs it starts.

## Code style

The root conventions hold: block bodies, no comments, 120 columns, members in reading order (public ones first, then each private one below its first caller). For the CLI they mean:

- **An operation's `invoke` reads as what the operator sees:** the guards (`build.requireRelease()`, `operatorFolder.requireVault()`), a blank line, then show, ask, change, report. A step of more than one line becomes a private method (`OpenRecovery.open`, `CreateVault.generateInto`).
- **A command holds no decision** beyond choosing the operation its options ask for (`VaultCreateCommand`: with `--from` or without). It never uses `Console` or `Programs`.
- **A command that is one playbook needs no operation:** it builds the `Playbook` from its options and hands it to `Playbooks` (`infra`, `deploy`, `backup fetch`). `DeployServerCommand` only adds the guard `ServerReleases.requireSupported` before it.
- **A guard two operations share is a `require…` method on the object that knows the answer** (`OperatorFolder.requireNoVault`, `CliBuild.requireRelease`), never a copied `if`.
- **A path, program or option used twice has one home:** `VaultPrograms` for the vault's command lines, `OperationsProgram` for the server program's files, `Download` for reading a web address with `curl`, `LocalDocker` for the Docker on this machine, `RequestOption.kt`, `UntilOption.kt` and `Moment` for options, `OperatorQuestions` for what several commands ask.
- **A file has one job.** A class that both decides and transports, or holds several use cases, is split.

## Recipe: new command

1. Write the operation's failing tests, then the operation in its package, and add it to the package's `<Package>Operations`. A new package is handed over through `Operations` and built in `Main.kt`.
2. Add `command/<group>/<Group><Verb>Command.kt`. Extend `BookkmeCommand(name, summary)`, or `ProgramCommand` when it hands over to a program and returns that program's exit code.
3. List it in `<Group>Commands.kt`. A new group goes into `CommandTree`: `prodOnlyCommands`, `devCommands` for dev only, or `commandsForEvery` for both.
4. Test the command line in `BookkmeCliTest` (options, exit code, what must not run).
5. Update `docs/operator-guide.md` and the unreleased entry of `cli/RELEASE_NOTES.md`.

## Testing

`./gradlew :cli:test`; formatting is `./gradlew spotlessApply` on the root project, as `:cli` has no such task. The root testing rules hold (`runUnitTest`, `given()`/`whenn()`/`then()`, a fresh `SutFixture` per test). Tests mirror the packages, and the operations of one package may share a test class that calls them through `<Package>Operations` (`VaultOperationsTest`).

- Use the fakes instead of new mocks: `FakeConsole` (answers, questions, output), `FakeOperationsServer` (requests of account commands), `FakeServerSetup` (what a server says about itself), `Programs.installAnsible()`.
- `BookkmeCliTest` mocks each operation on its own and passes it through `mockVaultOperations(…)` or `mockBackupOperations(…)`. Don't verify through the group (`verify { vault.create() }`): building the menu reads every operation, so MockK counts those reads as well.
- A refusal is asserted by type and by the part of the message the operator acts on. Every change needs a test that it doesn't happen without a confirmation, and one that it doesn't happen from a checkout.
- `cli/smoke-test/smoke-test.py <binary>` tries the binary in a terminal. It also takes the JVM build (`:cli:installDist`, then `cli/build/install/cli/bin/cli`) where GraalVM is missing, which doesn't replace a run on the native binary. Never start it in the background with `&`: Ctrl-C is ignored there and it times out.

## Rules

**The environment is a word in every command.** `BookkmeCli` reads `prod` or `dev` from the first argument itself, before Clikt parses anything, and refuses a command without it. The exceptions are `--version` and what `commandsWithoutEnvironment` lists (`update`), which only concern the program on the operator's own machine; a command that reaches a server or the dev stack never goes there. Never give it a default, a setting or an environment variable. The module uses `clikt-core`, which reads no environment variables or argument files unless told to; don't switch to `clikt` or set `readEnvvar`. `clikt-core` doesn't exit the process either, so `BookkmeCli.run` returns the exit code and `main` exits with it.

**The menu is built from the command tree** (`commandsOf(environment, …)`) and runs the same commands through `CommandRunner`, so a new command needs nothing else. Throw `CommandRefused(message)` for anything the operator must fix first. A command that hands over to a program extends `ProgramCommand` and returns that program's exit code. A version typed by the operator is checked with `Version.isValid`, since it becomes part of an Ansible variable and a URL.

**Playbooks run only through `Playbooks`.** `check` changes nothing. `apply` is for everything that changes production: it runs the check, stops if that fails, asks the given question, which names PRODUCTION, and only then runs the playbook. `hasPreview = false` is only for `infra bootstrap`, whose check can't run on a server without Docker. `run` asks nothing and is only for playbooks that leave production as it is (`fetch-backups.yml`). `Playbooks` refuses everything but `check` when the binary was built from a checkout (`CliBuild.requireRelease`), and `Ansible.preparedWithOperatorFiles` links the operator's files. `--check` skips stack deploys, so the deploy roles print the running and the requested image themselves (`roles/stack/tasks/compare.yml`), and the `stack` role compares the stack's Docker configs with those the swarm holds (`configs.yml`). `Ansible.prepared` checks the installed Ansible, unpacks the embedded files, drops every `ANSIBLE_*` variable except the vault password and sets `ANSIBLE_CONFIG`, so no local setting reaches production.

**Every Docker command goes through `LocalDocker`,** which names the `default` context and drops `DOCKER_HOST` and `DOCKER_CONTEXT`, since the operator's selected context may be the production swarm. `LocalDocker.listDevContainers`, the only way to find the dev stack, takes only containers with the label `com.bookkme.dev=true`, because Compose names every project in a folder called `dev` the same. Every service in the dev compose files sets that label (`DevComposeFilesTest`), or the `dev` commands miss it.

**The proxies for a phone lead into the VPN,** so `Gost` admits only single addresses: the machine's own and the phone's, which `PhoneAddress` checks on every start, the remembered one too. Never add an option for a range or for the whole network. gost before version 3 has no `admission` setting and would let everyone in, so `requireInstalled` refuses it, and every `GOST_*` variable is dropped because one of them opens gost's own API.

**The embedded files are what Git lists under `cli/deployment/ansible` and `cli/deployment/prod`** (tracked files plus new ones that aren't ignored), with their modes. Don't replace `EmbedFiles` with Gradle's `Zip` or `Copy`: those skip `.gitignore` files by default and would embed ignored ones such as the vault, and the stack role copies with `mode: preserve` and deletes files missing from the source, so a missing file or another mode shows up as a change on the servers. Releases are public: secrets, server addresses and the SSH key list stay in the vault (`EmbeddedDeploymentTest`).

**Everything of the operator lives in `~/.bookkme`** (`OperatorFolder`), never in the release or its unpacked folder, which is deleted after each run. `OperatorFolder.linkInto` links the vault, `backups` and `vpn-clients` into the unpacked folder. A playbook or script that writes another file for the operator needs its folder in `KEPT_FOLDERS`, or the file is lost.

**The server decides who gets in, never the CLI.** `vault_operators` lists every SSH key with its operator and level, and `roles/ssh_access` writes it to the servers (`cli/deployment/AGENTS.md`). Commands on accounts, recovery, legal documents, flags and events go through `OperationsLogin`, the restricted `operations` user, with an infrastructure key too, so they take one path and an operator without a vault can run them. `DatabaseServer` knows the address: with a vault it is read from there for each command (`scripts/database-server.sh`, the host labelled `database: "true"`), never from the remembered `~/.bookkme/server`, which only serves operators without one. A vault that can't be read refuses the command instead of falling back, since the remembered address may be an old server. That login starts `roles/ssh_access/files/bookkme-operations.py`, which gets the operator's name and level from the key's line in `authorized_keys`: never send or trust a name from the CLI, and refuse every request it doesn't know. `OperationsProgram` compares the digests of that program and of the installed `operations.sql` with the embedded ones before anything else, and the release that installed it (`BOOKKME_RELEASE`, `/etc/bookk/release`) only says which side is older. So a change to either file needs no version of its own, but operators can't work until `infra apply --tags ssh` has run.

**An operation on production data is a stored procedure in `roles/ssh_access/files/operations.sql`, and the record is part of it.** `Accounts` talks to an `OperationsServer`: `OperationsLogin` for `prod`, `DevStack` for `dev`, which runs the same Python program and SQL against the local containers, so both paths stay one. A request is one word as the SSH command, and its values are `name=value` lines on stdin, never arguments. To add one: a procedure that takes the operator and the request number, locks the row, checks that it is still the one that was shown (`SIGNAL SQLSTATE '45000'` with a sentence for the operator otherwise), changes it and inserts into `operations.operation_record` in one transaction, then returns the state it reads back; an entry in `REQUESTS` with a strict parser per field; and the grants its owner `bookkme_operations` needs. The result text must hold nothing about a person, no ids or exact times either, since those lead back to a row. Show, ask and only then change (`requireConfirmation`, or `requireTyped` with the account id for what can't be undone), and pass what was shown (the account id, the number of rows) so the procedure can refuse when it no longer holds. A request without an answer may have changed something, so never say otherwise. `OperationsProgramMariaDbTest` runs the program against MariaDB with the real migrations; it is skipped without Docker.

**A new feature flag needs no change here.** `list_flags` returns every row of `appointments.feature_flag` in one value (`name:on:apps:appointments,…`), and `set_flag` refuses a name without a row, so the service's migration alone decides which flags exist. Only the first flag of another service changes this: both procedures, the grants and the check in `tasks/database.yml` then cover its table too (`docs/agents/domain-rules.md`).

**A new service that parks events is added by hand.** `list_parked_events`, `replay_parked_events`, the grants on its `exhausted_event`, the `service` values in `bookkme-operations.py` and the check in `tasks/database.yml` each name every service. The grants leave out `payload` and `idempotency_key`, so no procedure can read what an event contains; keep it that way. The procedure only sets `replay_requested`, and `ExhaustedEventReplayer` does the rest (`docs/exhausted-events.md`).

**A page of the website is live only when it names its own address.** The site answers 200 with an empty shell for every address it doesn't know, so a status says nothing. `LegalPages` therefore looks for `<link rel="canonical">` with exactly the address it asked for, in each language (`/`, `/uk`, `/pl`), and the page of another version or language doesn't count. A change to the site's addresses or languages changes `LegalVersion.addressIn` and `PageLanguage` too.

**The way to the database needs no password.** The program runs as `operations` and may start only `bookkme-database`, `bookkme-index-key` and `bookkme-logs` through `sudo`, without arguments. The second prints the blind index key from the secret file inside the app's running container; it is never written to the server's disk. The first opens `mariadb --sandbox` inside the database container as the account `bookkme_cli`, which logs in over the socket as the container's user `mysql`, and may only execute the procedures of the `operations` schema. The procedures run as `bookkme_operations`, a locked account with grants on single columns, never as root. `operations.sql` is applied again on every `ssh` run and before every `dev` command, so every statement must be safe to repeat. A grant on another table or a column from a newer migration goes into the check of the app's tables in `tasks/database.yml` as well (with the count in `ssh_access_database_ready`), or `infra apply` fails on a server that hasn't migrated yet. `operations.sql` turns `sql_log_bin` off after creating the schema and table: a grant or user in the binary log would make a restore fail in a database that lacks them.

**`trace` reads the logs, not the database.** On `prod` it is the request `trace-logs`, the only one without a procedure: `bookkme-logs` runs as root, so it checks the id itself, before it becomes part of the query, and can ask for nothing but one trace. It is not recorded, since it changes nothing. The program answers numbered lines (`1=…`) and `complete=yes|no`, without control characters, which could change what the operator's terminal shows. `DevTraceLogs` reads `docker logs` of every dev container instead, since dev has no Loki. The text both look for is the pattern in `core/src/main/resources/logback.xml`.

**A server version states the oldest CLI that can deploy it** in `cli.minimumVersion` (root `gradle.properties`), which `ServerReleases` reads from the version's tag. When a server change needs a change in `cli/deployment` to be deployed, set it to the CLI version that has that change, in the same pull request. It can't be newer than `version` in `cli/build.gradle.kts` (`ServerReleasesTest`), so publish that CLI release before the server's. A version without the property was released before the CLI and is accepted.

**The vault is created by the binary, never by hand** (`CreateVault`, `TakeOverVault`). It is the only copy of the key that opens every person's encrypted data, so no command replaces an existing one: `VaultWriter` writes `vault.yml.new`, checks that the password opens it and only then moves it into place, and `--from` copies before it deletes the original. `UpdateVault` does the same and asks after `import-secrets.py --update` has listed the names it adds, generates and removes. Decrypted secrets go through a pipe (`Programs.pipe`), never to a disk.

**`bookkme` is the only way to change production.** `ansible/Makefile` keeps only `syntax` and `lint`, which check a change without touching a server; never add a target that deploys. A new production operation is a command. Messages in the playbooks and scripts don't name `bookkme` commands, since a restore runs them from a checkout. `-Pcli.release=true` builds a binary that behaves like a release, for trying a command with a temporary `HOME` and a throwaway vault, never against production. Collect the changes since the last `bookkme-cli/<version>` tag in the one unreleased entry of `cli/RELEASE_NOTES.md`.

**Native build.** `:cli:nativeCompile` needs GraalVM 25 in `GRAALVM_HOME`; every other task, the tests included, runs on JDK 21. The `org.graalvm.buildtools.native` plugin comes with the Ktor plugin and must be applied without a version. A new classpath resource must be listed in `META-INF/native-image/com.bookk/cli/reachability-metadata.json`, or the binary can't find it while the JVM tests still pass. `cli/smoke-test/smoke-test.py <binary>` tests the binary itself in a terminal with a fake Ansible; run it after a native build.

**Releases.** The developer creates the GitHub release with its `bookkme-cli/<version>` tag and writes its notes; CI never creates or edits a release, it only attaches files. The tag runs `.github/workflows/cli-publish.yml`, which refuses a tag that differs from `version` in `cli/build.gradle.kts` or has no entry in `cli/RELEASE_NOTES.md` before building anything, builds with `-Pcli.release=true`, attests the binaries and uploads them with `SHA256SUMS` to that release, replacing files of the same name, so the job can be run again. It fails when the tag has no release: create the release, then run the failed job again. A pull request that touches `cli/` or `deployment/dev/`, whose scripts and compose files the CLI tests read, runs `cli-pull-request.yml`, which never publishes: into `develop` it tests the code and builds the binary on Linux only, and into `main` it tests, builds and tries the binaries on both platforms, as a tag does. Both call `cli-build.yml` for testing, building and trying the binary, so a change to those steps goes there. `cli/install.sh` accepts only a binary attested by `cli-publish.yml` from that tag, so the attesting step stays in that file's own `release` job (in a called workflow, the attestation would name the called file), and renaming the file breaks installing until the script changes too. `bookkme update` (`UpdateCli`) runs the `install.sh` embedded in the installed binary, never a downloaded one, so a release already installed keeps its old script: renaming the workflow, the tag prefix, the binaries or `SHA256SUMS` also breaks updating from every earlier release, and the release notes must then tell operators to run the install script from the operator guide.
