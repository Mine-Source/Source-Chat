#!/usr/bin/env bash
set -Eeuo pipefail

jar_file="${1:-}"
if [[ -z "${jar_file}" || ! -s "${jar_file}" ]]; then
  echo "Usage: $0 path/to/SourceChat.jar" >&2
  exit 2
fi

listing="$(mktemp)"
descriptor="$(mktemp)"
trap 'rm -f "${listing}" "${descriptor}"' EXIT

jar tf "${jar_file}" > "${listing}"
unzip -p "${jar_file}" plugin.yml > "${descriptor}"

grep -Fq 'main: dev.minesource.sourcechat.SourceChat' "${descriptor}"
grep -Fq "softdepend: [PlaceholderAPI, Vault]" "${descriptor}"
grep -Fq "api-version: '1.21'" "${descriptor}"

# The server supplies Bukkit, Paper, Adventure, Bungee chat and optional plugin APIs.
# None of those API classes may be shaded or copied into the SourceChat artifact.
for prefix in \
  'org/bukkit/' \
  'io/papermc/paper/' \
  'com/destroystokyo/paper/' \
  'net/kyori/adventure/' \
  'net/md_5/bungee/' \
  'me/clip/placeholderapi/' \
  'net/milkbowl/vault/'; do
  if grep -qE "^(${prefix})" "${listing}"; then
    echo "Forbidden server/plugin API classes are bundled in the JAR: ${prefix}" >&2
    grep -E "^(${prefix})" "${listing}" >&2
    exit 1
  fi
done

if ! grep -q '^dev/minesource/sourcechat/SourceChat.class$' "${listing}"; then
  echo "SourceChat entrypoint class is missing from the artifact." >&2
  exit 1
fi

echo "Platform artifact audit: PASS"
echo "JAR: ${jar_file}"
echo "SHA-256: $(sha256sum "${jar_file}" | awk '{print $1}')"
echo "Descriptor: plugin.yml present; Bukkit API level 1.21; PlaceholderAPI/Vault optional."
echo "Packaging: no Bukkit, Paper, Adventure, Bungee, PlaceholderAPI or Vault API classes bundled."
