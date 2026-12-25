# bookkme release notes

## 0.1.0

The first release of the operator command-line tool.

- `bookkme prod infra check` shows what applying the infrastructure would change, like `make check`, and `--tags` limits it to some parts.
- `bookkme prod` opens a menu with the same commands.
- `bookkme prod vault create` generates the vault of a new installation in `~/.bookkme/vault.yml`, and `--from <file>` takes over an existing one; run it before any other command.
- `bookkme prod vault edit` opens the vault in your editor, or in the one you name, such as `vault edit nano`.
