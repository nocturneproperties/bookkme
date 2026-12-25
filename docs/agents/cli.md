# The bookkme command-line tool

Read before changing `cli/`, its workflow or its install script. Every rule here is as binding as one in `AGENTS.md`. How operators use it is in `docs/operator-guide.md`; keep that guide current in the same change.

```
com.bookk.cli
  Main.kt, CommandRefused.kt   wiring, and the error every layer may throw
  command/                     what the operator types: BookkmeCli (environment, menu), the command tree, Operations
    infra/, vault/, …          the commands of one group, one class per file
  ansible/                     running the embedded playbooks
  vault/                       creating, taking over and editing the vault
  release/                     what this build is and which files it embeds
  system/                      the operator's machine: terminal, programs, ~/.bookkme
```

A new command group gets its folder under `command/`, and what it does a package next to `ansible/` and `vault/`, handed over through `Operations`. Only `command/` and `Main.kt` know the commands: the other packages never import from `command/`. Tests mirror the packages.

**The environment is a word in every command.** `BookkmeCli` reads `prod` or `dev` from the first argument itself, before Clikt parses anything, and refuses a command without it. Never give it a default, a setting or an environment variable. The module uses `clikt-core`, which reads no environment variables or argument files unless told to; don't switch to `clikt` or set `readEnvvar`. `clikt-core` doesn't exit the process either, so `BookkmeCli.run` returns the exit code and `main` exits with it.

**A command is a `CoreCliktCommand` in a `CommandGroup` listed in `commandsOf(environment, …)`.** The menu is built from that tree and runs the same commands, so a new command needs nothing else. Throw `CommandRefused(message)` for anything the operator must fix first.

**Playbooks run only through `Playbooks.run(PlaybookRun)`.** `AnsiblePlaybooks` refuses to run outside check mode when the binary was built from a checkout (`CliBuild.requireRelease`) and links the operator's vault. `Ansible.prepared` checks the installed Ansible, unpacks the embedded files, drops every `ANSIBLE_*` variable except the vault password and sets `ANSIBLE_CONFIG`, so no local setting reaches production.

**The embedded files are what Git lists under `deployment/adminpanel`, `deployment/ansible` and `deployment/prod`** (tracked files plus new ones that aren't ignored), with their modes. Don't replace `EmbedFiles` with Gradle's `Zip` or `Copy`: those skip `.gitignore` files by default and would embed ignored ones such as the vault, and the stack role copies with `mode: preserve` and deletes files missing from the source, so a missing file or another mode shows up as a change on the servers. Releases are public: secrets, server addresses and the SSH key list stay in the vault (`EmbeddedDeploymentTest`).

**Everything of the operator lives in `~/.bookkme`** (`OperatorFolder`), never in the release or its unpacked folder, which is deleted after each run.

**The vault is created by the binary, never by hand** (`OperatorVault`). It is the only copy of the key that opens every person's encrypted data, so no command replaces an existing one: `create` writes `vault.yml.new`, checks that the password opens it and only then moves it into place, and `--from` copies before it replaces the original with a link. Decrypted secrets go through a pipe (`Programs.pipe`), never to a disk.

**No release before the tool is completely usable.** Don't push a `bookkme-cli/<version>` tag for a single finished command. Until the first release every `make` target stays, because a build from a checkout refuses to change production. Collect the changes in the one unreleased entry of `cli/RELEASE_NOTES.md`.

**Native build.** `:cli:nativeCompile` needs GraalVM 25 in `GRAALVM_HOME`; every other task, the tests included, runs on JDK 21. The `org.graalvm.buildtools.native` plugin comes with the Ktor plugin and must be applied without a version. A new classpath resource must be listed in `META-INF/native-image/com.bookk/cli/reachability-metadata.json`, or the binary can't find it while the JVM tests still pass. `cli/smoke-test/smoke-test.py <binary>` tests the binary itself in a terminal with a fake Ansible; run it after a native build.

**Releases.** A `bookkme-cli/<version>` tag runs `.github/workflows/cli-publish.yml`, which refuses a tag that differs from `version` in `cli/build.gradle.kts` or has no entry in `cli/RELEASE_NOTES.md`, builds with `-Pcli.release=true`, attests the binaries and creates the GitHub release with `--latest=false`, so the server's release stays the repository's latest. A pull request that touches `cli/` never publishes: into `develop` it tests the code and builds the binary on Linux only, and into `main` it tests, builds and tries the binaries on both platforms, as a tag does. `cli/install.sh` accepts only a binary attested by that workflow file from that tag, so renaming the workflow breaks installing until the script changes too.
