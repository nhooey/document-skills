# shellcheck shell=bash
# Validate the built Antigravity plugin manifest, root hooks.json, symlink-free
# layout, Nix-store binary wiring, and end-to-end PostInvocation smoke cases.
# shellcheck disable=SC2154 # Nix provides $out and the derivation env vars.
set -o errexit -o nounset -o pipefail

fail() {
	echo "antigravity-plugin-check: $1" >&2
	exit 1
}

[ -f "$PLUGIN_ROOT/plugin.json" ] || fail "missing plugin.json"
[ -f "$PLUGIN_ROOT/hooks.json" ] || fail "missing root hooks.json"
[ ! -e "$PLUGIN_ROOT/hooks/hooks.json" ] || fail "unexpected Claude-style hooks/hooks.json"

symlinks=$(find "$PLUGIN_ROOT" -type l)
[ -z "$symlinks" ] || fail "plugin directory contains symlinks: $symlinks"

jq -e --arg version "$EXPECTED_VERSION" \
	'.name == "document-skills" and .version == $version' \
	"$PLUGIN_ROOT/plugin.json" >/dev/null ||
	fail "unexpected plugin.json name or version"

jq -e 'type == "object" and (has("hooks") | not) and has("document-skills")' \
	"$PLUGIN_ROOT/hooks.json" >/dev/null ||
	fail "hooks.json must use a named top-level hook group without a Claude hooks wrapper"

if grep -Fq '@agyMarkdownLint@' "$PLUGIN_ROOT/hooks.json"; then
	fail "hooks.json still contains unexpanded @agyMarkdownLint@ placeholder"
fi

cmd=$(jq -r '.["document-skills"].PostInvocation[0].command' "$PLUGIN_ROOT/hooks.json")
[ "$cmd" = "$EXPECTED_BIN" ] || fail "unexpected PostInvocation command: $cmd (expected $EXPECTED_BIN)"
[ -x "$cmd" ] || fail "PostInvocation command is not executable: $cmd"

transcripts="$FIXTURES_DIR/tests/fixtures/agy-markdown-lint/transcripts"
template="$transcripts/post-invocation-stdin.json"

run_hook() {
	local transcript="$1"
	jq --arg path "$transcripts/$transcript" '.transcriptPath = $path' "$template" | "$cmd"
}

clean_out=$(run_hook "clean-reply.jsonl")
printf '%s\n' "$clean_out" | jq -e '. == {}' >/dev/null ||
	fail "expected {} for clean reply, got: $clean_out"

tool_only_out=$(run_hook "tool-only-planner-response.jsonl")
printf '%s\n' "$tool_only_out" | jq -e '. == {}' >/dev/null ||
	fail "expected {} for tool-only step, got: $tool_only_out"

no_harness_out=$(run_hook "violation-no-harness.jsonl")
printf '%s\n' "$no_harness_out" | jq -e '
	(has("terminationBehavior") | not)
	and (keys == ["injectSteps"])
	and (.injectSteps | length == 1)
	and (.injectSteps[0].systemMessage.systemMessage | contains("unspaced-table-rows"))
	and (.injectSteps[0].systemMessage.systemMessage | contains("html-break-in-table-cell"))
	and (.injectSteps[0].systemMessage.systemMessage | contains("markdown-hygiene/harness/antigravity.md"))
' >/dev/null || fail "unexpected output for violation-no-harness: $no_harness_out"

loaded_out=$(run_hook "violation-harness-loaded.jsonl")
printf '%s\n' "$loaded_out" | jq -e '
	(has("terminationBehavior") | not)
	and (.injectSteps[0].systemMessage.systemMessage | contains("unspaced-table-rows"))
	and (.injectSteps[0].systemMessage.systemMessage | contains("markdown-hygiene/harness/antigravity.md") | not)
' >/dev/null || fail "unexpected output for violation-harness-loaded: $loaded_out"

checkpoint_out=$(run_hook "violation-after-checkpoint.jsonl")
printf '%s\n' "$checkpoint_out" | jq -e '
	(has("terminationBehavior") | not)
	and (.injectSteps[0].systemMessage.systemMessage | contains("heading-after-list-missing-spacer"))
	and (.injectSteps[0].systemMessage.systemMessage | contains("markdown-hygiene/harness/antigravity.md"))
' >/dev/null || fail "unexpected output for violation-after-checkpoint: $checkpoint_out"

touch "$out"
