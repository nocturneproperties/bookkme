#!/usr/bin/env bash
set -euo pipefail

readonly repository="nocturneproperties/bookkme"
readonly workflow="$repository/.github/workflows/cli-publish.yml"
readonly tag_prefix="bookkme-cli/"

fail() {
  printf 'bookkme was not installed: %s\n' "$1" >&2
  exit 1
}

require_gh() {
  command -v gh >/dev/null 2>&1 ||
    fail "GitHub's gh tool is missing, and it checks who built the binary. Install it from https://cli.github.com and run 'gh auth login'."
  gh auth status >/dev/null 2>&1 || fail "gh isn't logged in. Run 'gh auth login' first."
}

platform() {
  case "$(uname -s)-$(uname -m)" in
    Darwin-arm64) echo macos-arm64 ;;
    Linux-x86_64) echo linux-x64 ;;
    *) fail "there is no build for $(uname -s) on $(uname -m)" ;;
  esac
}

latest_version() {
  gh api --paginate "repos/$repository/releases?per_page=100" --jq '.[] | select(.draft | not) | .tag_name' |
    sed -n "s|^$tag_prefix\([0-9]*\.[0-9]*\.[0-9]*\)\$|\1|p" |
    sort -t . -k 1,1n -k 2,2n -k 3,3n |
    tail -n 1
}

check_checksum() {
  local folder="$1" file="$2" expected actual
  expected="$(awk -v file="$file" '$2 == file { print $1 }' "$folder/SHA256SUMS")"
  if command -v sha256sum >/dev/null 2>&1; then
    actual="$(sha256sum "$folder/$file" | awk '{ print $1 }')"
  else
    actual="$(shasum -a 256 "$folder/$file" | awk '{ print $1 }')"
  fi
  [ -n "$expected" ] && [ "$expected" = "$actual" ] || fail "the checksum of $file doesn't match, so the download is broken"
}

check_attestation() {
  gh attestation verify "$1" \
    --repo "$repository" \
    --signer-workflow "$workflow" \
    --source-ref "refs/tags/$2" \
    --deny-self-hosted-runners >/dev/null ||
    fail "GitHub can't confirm that this repository's publish workflow built it from $2"
}

main() {
  local version="${1:-}" target="$HOME/.local/bin" file tag
  require_gh
  file="bookkme-$(platform)"
  [ -n "$version" ] || version="$(latest_version)" || fail "can't read the list of releases"
  [ -n "$version" ] || fail "there is no release yet"
  [[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || fail "'$version' isn't a released version such as 0.1.0"
  tag="$tag_prefix$version"

  download="$(mktemp -d)"
  trap 'rm -rf "$download"' EXIT
  gh release download "$tag" --repo "$repository" --dir "$download" --pattern "$file" --pattern SHA256SUMS ||
    fail "can't download $tag"
  check_checksum "$download" "$file"
  check_attestation "$download/$file" "$tag"

  mkdir -p "$target"
  chmod 755 "$download/$file"
  cp "$download/$file" "$target/.bookkme.new"
  mv -f "$target/.bookkme.new" "$target/bookkme"

  printf 'Installed bookkme %s in %s\n' "$version" "$target"
  case ":$PATH:" in
    *":$target:"*) ;;
    *) printf 'Add %s to your PATH to run it as bookkme.\n' "$target" ;;
  esac
}

main "$@"
