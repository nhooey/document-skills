# shellcheck shell=bash
# Build the Antigravity plugin derivation from plugins/antigravity/ with
# hooks.json wired to the Nix-store agy-markdown-lint binary.
# shellcheck disable=SC2154 # $out, $pluginJson, and $hooksJson are set by Nix.
set -o errexit -o nounset -o pipefail

mkdir -p "$out"
cp "$pluginJson" "$out/plugin.json"
cp "$hooksJson" "$out/hooks.json"
jq empty "$out/plugin.json"
jq empty "$out/hooks.json"
