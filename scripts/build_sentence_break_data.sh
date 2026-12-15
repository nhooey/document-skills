# shellcheck shell=bash
# Build sentence-break-data.edn from UCD SentenceBreakProperty.txt and CLDR
# common/segments/en.xml, run by the flake's runCommand.
# shellcheck disable=SC2154 # $out and the attributes are set by Nix.
set -o errexit -o nounset -o pipefail

bb "$compiler" "$ucdFile" "$cldrFile" "$out"
