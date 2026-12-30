# shellcheck shell=bash
# postCheck hook for checks.<system>.agy-markdown-lint: run clippy offline
# against all targets after cargo test completes.
# shellcheck disable=SC2154 # Nix provides $buildAndTestSubdir and $CARGO_TARGET.
pushd "$buildAndTestSubdir" || exit 1
cargo clippy \
	--offline \
	--target "$CARGO_TARGET" \
	--all-targets \
	-- -D warnings
popd || exit 1
