#!/usr/bin/env bash
# Jar dla Folii z jara Paper: kopia + "folia-supported: true" w plugin.yml.
# Uzycie: scripts/folia-jar.sh <plugin.jar> [<plugin-folia.jar>]
set -euo pipefail
in="$1"
out="${2:-${in%.jar}-folia.jar}"
out_abs="$(cd "$(dirname "$out")" && pwd)/$(basename "$out")"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
cp "$in" "$out_abs"
unzip -q -o "$in" plugin.yml -d "$tmp"
sed -i '/^folia-supported:/d' "$tmp/plugin.yml"
printf '\nfolia-supported: true\n' >> "$tmp/plugin.yml"
(cd "$tmp" && zip -q "$out_abs" plugin.yml)
echo "Zbudowano $out_abs"
