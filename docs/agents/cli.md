# The bookkme command-line tool

Read before changing `cli/`, its workflow or its install script. Every rule here is as binding as one in `AGENTS.md`. How operators use it is in `docs/operator-guide.md`; keep that guide current in the same change.

```
com.bookk.cli
  Main.kt, CommandRefused.kt   wiring, and the error every layer may throw
  command/                     what the operator types: BookkmeCli (environment, menu), the command tree, Operations
    infra/, vault/, …          the commands of one group, one class per file
  ansible/                     running the embedded playbooks
  backup/                      restoring the fetched backups on the operator's machine
  server/                      what a released server version needs, read from its tag on GitHub
  vault/                       creating, taking over and editing the vault
  release/                     what this build is and which files it embeds
  system/                      the operator's machine: terminal, programs, ~/.bookkme
```

A new command group gets its folder under `command/`, and what it does a package next to `ansible/` and `vault/`, handed over through `Operations`. Only `command/` and `Main.kt` know the commands: the other packages never import from `command/`. Tests mirror the packages.

**The environment is a word in every command.** `BookkmeCli` reads `prod` or `dev` from the first argument itself, before Clikt parses anything, and refuses a command without it. Never give it a default, a setting or an environment variable. The module uses `clikt-core`, which reads no environment variables or argument files unless told to; don't switch to `clikt` or set `readEnvvar`. `clikt-core` doesn't exit the process either, so `BookkmeCli.run` returns the exit code and `main` exits with it.

**A command is a `CoreCliktCommand` in a `CommandGroup` listed in `commandsOf(environment, …)`.** The menu is built from that tree and runs the same commands, so a new command needs nothing else. Throw `CommandRefused(message)` for anything the operator must fix first. A command that hands over to a program extends `ProgramCommand` and returns that program's exit code. A version typed by the operator is checked with `Version.isValid`, since it becomes part of an Ansible variable and a URL.

**Playbooks run only through `Playbooks`.** `check` changes nothing. `apply` is for everything that changes production: it runs the check, stops if that fails, asks the given question, which names PRODUCTION, and only then runs the playbook. `hasPreview = false` is only for `infra bootstrap`, whose check can't run on a server without Docker. `run` asks nothing and is only for playbooks that leave production as it is (`fetch-backups.yml`). `AnsiblePlaybooks` refuses everything but `check` when the binary was built from a checkout (`CliBuild.requireRelease`) and links the operator's files. `--check` skips stack deploys, so the deploy roles print the running and the requested image themselves (`roles/stack/tasks/compare.yml`). `Ansible.prepared` checks the installed Ansible, unpacks the embedded files, drops every `ANSIBLE_*` variable except the vault password and sets `ANSIBLE_CONFIG`, so no local setting reaches production.

**The embedded files are what Git lists under `deployment/adminpanel`, `deployment/ansible` and `deployment/prod`** (tracked files plus new ones that aren't ignored), with their modes. Don't replace `EmbedFiles` with Gradle's `Zip` or `Copy`: those skip `.gitignore` files by default and would embed ignored ones such as the vault, and the stack role copies with `mode: preserve` and deletes files missing from the source, so a missing file or another mode shows up as a change on the servers. Releases are public: secrets, server addresses and the SSH key list stay in the vault (`EmbeddedDeploymentTest`).

**Everything of the operator lives in `~/.bookkme`** (`OperatorFolder`), never in the release or its unpacked folder, which is deleted after each run. `OperatorFolder.linkInto` links the vault, `backups` and `vpn-clients` into the unpacked folder. A playbook or script that writes another file for the operator needs its folder in `KEPT_FOLDERS`, or the file is lost.

**A server version states the oldest CLI that can deploy it** in `cli.minimumVersion` (root `gradle.properties`), which `ServerReleases` reads from the version's tag. When a server change needs a change in `deployment/ansible`, `deployment/prod` or `deployment/adminpanel` to be deployed, set it to the CLI version that has that change, in the same pull request. It can't be newer than `version` in `cli/build.gradle.kts` (`ServerReleasesTest`), so publish that CLI release before the server's. A version without the property was released before the CLI and is accepted.

**The vault is created by the binary, never by hand** (`OperatorVault`). It is the only copy of the key that opens every person's encrypted data, so no command replaces an existing one: `create` writes `vault.yml.new`, checks that the password opens it and only then moves it into place, and `--from` copies before it replaces the original with a link. `update` does the same and asks after `import-secrets.py --update` has listed the names it adds, generates and removes. Decrypted secrets go through a pipe (`Programs.pipe`), never to a disk.

**No release before the tool is completely usable.** Don't push a `bookkme-cli/<version>` tag for a single finished command. Until the first release every `make` target stays, because a build from a checkout refuses to change production. Remove them, except `syntax` and `lint`, in the pull request that prepares that release, and point `deployment/ansible/README.md` and the other documents that name them to the operator guide. Messages in the playbooks and scripts name neither `make` nor `bookkme`, since both run them. `-Pcli.release=true` builds a binary that behaves like a release, for trying a command with a temporary `HOME` and a throwaway vault, never against production. Collect the changes in the one unreleased entry of `cli/RELEASE_NOTES.md`.

**Native build.** `:cli:nativeCompile` needs GraalVM 25 in `GRAALVM_HOME`; every other task, the tests included, runs on JDK 21. The `org.graalvm.buildtools.native` plugin comes with the Ktor plugin and must be applied without a version. A new classpath resource must be listed in `META-INF/native-image/com.bookk/cli/reachability-metadata.json`, or the binary can't find it while the JVM tests still pass. `cli/smoke-test/smoke-test.py <binary>` tests the binary itself in a terminal with a fake Ansible; run it after a native build.

**Releases.** A `bookkme-cli/<version>` tag runs `.github/workflows/cli-publish.yml`, which refuses a tag that differs from `version` in `cli/build.gradle.kts` or has no entry in `cli/RELEASE_NOTES.md`, builds with `-Pcli.release=true`, attests the binaries and creates the GitHub release with `--latest=false`, so the server's release stays the repository's latest. A pull request that touches `cli/` never publishes: into `develop` it tests the code and builds the binary on Linux only, and into `main` it tests, builds and tries the binaries on both platforms, as a tag does. `cli/install.sh` accepts only a binary attested by that workflow file from that tag, so renaming the workflow breaks installing until the script changes too.
