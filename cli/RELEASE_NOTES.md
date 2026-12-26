# bookkme release notes

## 0.1.0

The first release of the operator command-line tool.

- `bookkme prod deploy server|site|webapp <version>` shows the running and the requested version, asks and deploys; `--check` only shows, `--first` creates the stack, and `--stop-first` (server) stops the old server first.
- `deploy server` and `backup rehearse` refuse a server version that needs a newer `bookkme` and show how to install it.
- `bookkme prod infra check` shows what applying the infrastructure would change, `infra apply` applies it after asking, and `infra bootstrap` also creates missing stacks; `--tags` limits each to some parts.
- `bookkme prod backup fetch` copies the encrypted backups to `~/.bookkme/backups`, and `backup drill` test-restores them on your machine; delete the old copies in `deployment/ansible/backups`.
- `bookkme prod backup rehearse <version>` runs the migrations of a published server version on the fetched backups, and `--checkout <folder>` those of a checkout.
- `bookkme prod` opens a menu with the same commands.
- `bookkme prod vault create` generates the vault of a new installation in `~/.bookkme/vault.yml`, and `--from <file>` takes over an existing one; run it before any other command.
- `bookkme prod vault edit` opens the vault in your editor, or in the one you name, such as `vault edit nano`.
- `bookkme prod vault update` adds what a release needs without replacing a set value, after listing what changes, and `vault view` shows the vault.
- Only the SSH keys listed under `vault_operators` in the vault can log in to the servers, with the level `infrastructure` or `operations`; before the first `infra apply`, run `vault update` and add every key still needed with `vault edit`, or the run stops.
- `bookkme prod access check --server <address>` shows the name and level the server knows your key by, and which side to update when the server and `bookkme` don't match.
- The `SSHLogin` alert no longer fires for the restricted `operations` login.
