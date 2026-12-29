---
description: Write the short GitHub release notes for the server (prod) and the bookkme CLI
argument-hint: "[server|cli]"
allowed-tools: Read, Write, Bash(git tag:*), Bash(git log:*), Bash(git diff:*), Bash(grep:*), Bash(gh release view:*), Bash(gh release list:*)
---

Write the short release notes that go on the GitHub release page. Scope: `$ARGUMENTS`; empty means both.

| | Server (prod) | CLI |
|---|---|---|
| Version | `version` in `build.gradle.kts` | `version` in `cli/build.gradle.kts` |
| Source | that version's entry in `RELEASE_NOTES.md` | that version's entry in `cli/RELEASE_NOTES.md` |
| Tag | `monolith/<version>` | `bookkme-cli/<version>` |
| Output | `build/release-notes/server-<version>.md` | `build/release-notes/cli-<version>.md` |
| Readers | business owners, their clients, self-hosters | operators of BookkMe's production |

## Steps

1. Read each version and its newest tag (`git tag -l '<prefix>/*' --sort=-v:refname`). If the version is already tagged, there is nothing to release: say so and skip that one.
2. Read the version's entry. Compare it with the commits since the newest tag: `-- cli` for the CLI, `-- . ':!cli'` for the server. If a commit changed something readers would notice and the entry lacks it, leave the source file alone and report it.
3. Read the last release of each kind with `gh release view <tag>` to match its tone.
4. Write the files, replacing older drafts of the same version.
5. Reply with both texts, anything missing or doubtful, and the commands below for the developer to run.

Never create a tag or a release, and never edit `RELEASE_NOTES.md` or `cli/RELEASE_NOTES.md`.

## Writing

- Shorten and select, don't copy. A small release is 5 to 10 lines, a large one at most 40.
- Say what people can do now, in plain words. One bullet is a bold name and one sentence, two at most.
- Use only facts from the source entry. Never promise what the apps show unless the entry says so.
- Leave out empty sections, and start the file with the text itself, not with a title: GitHub shows one.
- Always write "BookkMe", and `bookkme` for the tool. Never name the hosting provider, issue numbers or people.

**Server.** Use these sections, in this order: `## Important` (people must act or lose access), `## New for businesses`, `## New for clients`, `## New for everyone`, `## Changed`, `## Fixed`, `## For self-hosting`.
Leave out routes, field numbers, error codes, class names, and everything only BookkMe's own production needs (vault, nginx, Swarm, NocoDB, `make`, `bookkme prod`). `For self-hosting` names the required steps: new or renamed variables, the oldest version to upgrade from, a changed compose file, and migrations only if they need care. End with:

`See the [full release notes](https://github.com/nocturneproperties/bookkme/blob/monolith/<version>/RELEASE_NOTES.md) for all changes and upgrade steps.`

**CLI.** Start with one sentence on what the release does, then bullets. Add `### Before you update` or `### After you update` with numbered steps only if the operator has to do something, and say when a command is needed. Keep commands and flags exact. End with:

`` Update with `bookkme update`. See the [full release notes](https://github.com/nocturneproperties/bookkme/blob/bookkme-cli/<version>/cli/RELEASE_NOTES.md) for all changes. ``

## Commands to print

Releases are tagged on `main`, so they come after the merge. If `cli.minimumVersion` in `gradle.properties` is newer than the newest `bookkme-cli/*` tag, say that the CLI must be released first.

```sh
gh release create monolith/<version> --target main --prerelease --title "v<version>" --notes-file build/release-notes/server-<version>.md
gh release create bookkme-cli/<version> --target main --prerelease --latest=false --title "CLI v<version>" --notes-file build/release-notes/cli-<version>.md
```
