# Claude Code harness notes

Claude Code-specific conventions for `markdown-hygiene`.

## Your preferences

!`cat "$(dirname "${CLAUDE_SKILL_DIR}")/markdown-hygiene.preferences.md" "${CLAUDE_PROJECT_DIR}/.agents/skills/markdown-hygiene.preferences.md" 2>/dev/null || true`

Claude Code expands the `!` command line above at skill load time, substituting `${CLAUDE_SKILL_DIR}` with the skill's path (keeping symlinks intact so `dirname` finds the user's preferences file beside a Nix store symlink) and `${CLAUDE_PROJECT_DIR}` with the project root.
A project's file overrides the user's, and the user's overrides this skill's defaults.

## Terminal width notes

When the terminal window width changes, Claude Code may include a conversation note saying `The terminal is N columns wide`.
Use the latest such note as the highest-priority width budget before `- Table width: N` in preferences and the `100`-column default.

## Agent prompt shell prefix

Under the `✴️ ❯` command marker, shell commands the Claude Code session can run start with `!` inside inline code (`✴️ ❯` `` `! git status` ``) so the output lands in the conversation.
Slash commands or prompt inputs omit the prefix (`✴️ ❯` `` `/review` ``).

## Terminal tables and list-to-heading spacing

Do **not** insert blank `| | | |` spacer rows between table body rows or `⠀` (U+2800) / `---` list-to-heading spacers in Claude Code terminal replies.
Claude Code's native terminal renderer already draws Unicode box-drawing horizontal dividers (`├───┼───┤`) between every body row and preserves vertical spacing before headings, so adding blank spacer rows produces redundant empty boxed rows and doubles table height.
If table borders look invisible under a custom theme, that is a theme contrast issue where the `subtle` border token matches the background, not a missing divider.
