# Operator guide

`bookkme` is the command-line tool for operating BookkMe's production. It is one program with the Ansible playbooks, scripts and production configuration of its release inside, so it needs neither Java nor a checkout of this repository.

Every command names its environment right after `bookkme`: `bookkme prod …` or `bookkme dev …`. There is no default, and no setting or environment variable can fill it in. `bookkme prod` alone opens a menu with the same commands.

**`bookkme` isn't released yet.** Until the first release, every operation stays a `make` target, described in [`deployment/ansible/README.md`](../deployment/ansible/README.md).

## Install

You need a Mac with Apple silicon or a Linux x64 machine, and:

- [GitHub's `gh`](https://cli.github.com), logged in with `gh auth login`. The install script uses it to check that this repository's publish workflow built the program.
- The full Ansible package, ansible-core 2.21 or newer: `brew install ansible`, or `pipx install --include-deps ansible`.
- The vault password, as described under One-time setup in [`deployment/ansible/README.md`](../deployment/ansible/README.md#one-time-setup).

```sh
curl -fsSL https://raw.githubusercontent.com/nocturneproperties/bookkme/main/cli/install.sh | bash
bookkme --version
```

The script puts `bookkme` in `~/.local/bin` and needs no root rights. It installs nothing when the checksum is wrong, when GitHub can't confirm who built the program, or when `gh` is missing.

## The vault

The vault is one encrypted file with every production secret: `~/.bookkme/vault.yml`. It lives outside the program and the checkout, so updating or removing `bookkme` never touches it. Git doesn't have a copy, so keep one of your own, and keep the vault password in your password manager.

### Take over the vault you have

**When:** production already runs. This is the case for BookkMe itself.

```sh
bookkme prod vault create --from deployment/ansible/inventory/group_vars/all/vault.yml
```

It checks that your vault password opens the file, asks for confirmation, moves the file to `~/.bookkme/vault.yml` and leaves a link in its place, so the `make` targets keep using the same vault. To undo it, move the file back over the link.

### Create a new vault

**When:** only for a new installation. A new vault gets new keys, which can't open the encrypted data of an existing one.

```sh
bookkme prod vault create
bookkme prod vault edit
```

The first command generates every key and password and lists the values only you know. The second opens the vault in `$EDITOR` to fill them in, and encrypts it again when you close the editor. To use another editor, name it: `bookkme prod vault edit nano`. One with its own window must wait until you close the file, as in `bookkme prod vault edit code --wait`, or your changes are lost. `deployment/ansible/vault.example.yml` shows the expected structure.

`vault create` never replaces a vault that is already there.

## Update or go back

Run the install script again to get the newest version. Name a version to install exactly that one, for example to go back:

```sh
curl -fsSL https://raw.githubusercontent.com/nocturneproperties/bookkme/main/cli/install.sh | bash -s -- 0.1.0
```

To remove `bookkme`, delete `~/.local/bin/bookkme`.

## Check the infrastructure

**When:** before applying a change to the servers, or to see whether they still match the release.

```sh
bookkme prod infra check
bookkme prod infra check --tags nginx,monitoring
```

It connects to production and shows what applying this release's infrastructure would change. It changes nothing, so there is nothing to undo. The tags are listed under Commands in [`deployment/ansible/README.md`](../deployment/ansible/README.md#commands).

It compares production with the files in the installed release, not with your checkout. `bookkme --version` shows which release that is.

## Release a new version

The first release waits until `bookkme` covers every operation, so that nobody has to work with half a tool.

A change to nginx, an alert, a playbook or anything else in `deployment/prod`, `deployment/adminpanel` or `deployment/ansible` reaches `bookkme` only through a release. The version is independent of the server's.

1. Raise `version` in `cli/build.gradle.kts` and describe the change in `cli/RELEASE_NOTES.md`, in the same pull request as the change.
2. After the merge, push the tag `bookkme-cli/<version>`.
3. The `Publish the CLI` workflow tests, builds and publishes it within a few minutes. It refuses a tag that differs from the version or has no release notes, and it never connects to production.
4. Run the install script again.

To try a change before releasing it, build it from a checkout with [GraalVM](https://www.graalvm.org) 25 in `GRAALVM_HOME`. Such a build only works in check mode:

```sh
./gradlew :cli:nativeCompile
cli/build/native/nativeCompile/bookkme prod infra check
```
