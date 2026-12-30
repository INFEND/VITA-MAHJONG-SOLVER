#!/usr/bin/env bash
set -euo pipefail
if [[ $# -lt 1 ]]; then echo 'Usage: bash scripts/replay.sh screenshot.png|diagnostic.zip [auto|classic|tray]' >&2; exit 2; fi
input="$(realpath "$1")"
mode="${2:-auto}"
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
javac -d "$tmp" app/src/main/java/dev/infend/vitasolver/core/*.java tests/VitaReplay.java
java -Djava.awt.headless=true -cp "$tmp" VitaReplay "$input" "$mode"
