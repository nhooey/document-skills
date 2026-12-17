---
name: markdown-hygiene
description: Load before formatting Markdown tables, Mermaid, collapsible blocks, or terminal output; not for prose structure or git workflow.
tags: [markdown, terminal, writing]
---

# Markdown hygiene

_Format Markdown so diffs stay clean, parsers do not misread syntax, and terminal output aligns without broken tables or raw diagrams._

Content shape, heading outlines, and what to fold belong to `writing-hygiene`.
This skill covers the Markdown mechanics that make those structures render cleanly.

## Topic map

| Topic                                                                  | When to read                                                                                                           |
| ---------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------- |
| [`references/syntax.md`](references/syntax.md)                         | Writing `.md` files, GitHub issues/PRs/comments, tables, `<details>`, Mermaid, or alert callouts.                      |
| [`references/terminal-rendering.md`](references/terminal-rendering.md) | Writing terminal replies, CLI output, commit messages, or raw-viewed Markdown.                                         |
| [`harness/antigravity.md`](harness/antigravity.md)                     | Running in Antigravity CLI (`agy` table blank spacer rows and list-to-heading vertical spacers).                       |
| [`harness/claude-code.md`](harness/claude-code.md)                     | Running in Claude Code (`!cat` preferences loading, `!` command prefix, terminal width, native table/heading spacing). |
| [`model-tiers/standard.md`](model-tiers/standard.md)                   | Worked examples for tables, `<details>`, U+2800 list gaps, hard breaks, escaping, and callouts.                        |

## Core rules

### Inline code, line breaks, and prose

- **Inline code:** wrap file paths, CLI flags, commands, environment variables, and code identifiers in backticks across `.md` files, commit messages, PR descriptions, and terminal replies.
- **Repository `.md` files:** write one sentence per line and never wrap mid-sentence.
  Enforce sentence breaks with `scripts/sentence_per_line.clj` (`nix run github:nhooey/document-skills#markdown-sentence-per-line -- [--fix] FILE...`), and structural heading, list, and table syntax with `.rumdl.toml` (`rumdl check --config .rumdl.toml`) plus the `PostToolUse` reminder hook in [`hooks/hooks.json`](hooks/hooks.json).
- **GitHub comments, issues, and PR bodies:** join each paragraph onto a single line, because GitHub turns every newline into a visible line break.
- **Commit messages:** write unwrapped paragraphs or one sentence per line with no mid-sentence hard line wrapping, so commit bodies mirror cleanly into GitHub PR descriptions.

### Tables, folding, and Mermaid

- **Table cells:** pipe style, column counts, and surrounding blank lines are enforced by `.rumdl.toml`; escape literal `|` as `\|` even inside code spans, use `—` or `N/A` instead of blank cells, use `✅`/`❌` only in all-binary columns with `<br/>` for qualifiers in GitHub/HTML Markdown (omit `<br/>` in terminal tables), and link each row's first column.
- **Collapsed `<details>`:** leave a blank line after `</summary>` and after `</details>`, use HTML tags (`<b>`, `<code>`) inside `<summary>`, and omit `<details>` in terminals and commit messages.
- **Safe Mermaid subset:** use only `flowchart TD`/`LR`, `sequenceDiagram`, `stateDiagram-v2`, `classDiagram`, `erDiagram`, and `xychart-beta`; quote labels with punctuation; avoid HTML tags inside labels; never emit raw Mermaid in terminals.

### Terminal rendering

- **Tables:** use plain Markdown tables in terminal renderers, placed outside list items and code blocks, fitted to the terminal width budget (latest width note, else preferences `- Table width: N`, else `100`).
  Use `scripts/box_table.py` only where nothing renders Markdown, and probe new wide glyphs with `python3 -I scripts/box_table.py --probe '🔗'`.
- **Harness-specific terminal tables and spacers:** in Antigravity CLI (`agy`) terminal replies, insert blank table spacer rows (`| | | |` matching the column count) between body rows, omit `<br/>` tags inside table cells (which `agy` strips without adding whitespace), and add a `⠀` (U+2800) or `---` spacer before headings that immediately follow a list; see [`harness/antigravity.md`](harness/antigravity.md).
  Do not add these spacers in Claude Code (its renderer draws row dividers and heading gaps natively; see [`harness/claude-code.md`](harness/claude-code.md)), tracked `.md` files, GitHub PRs/issues/comments, or as substitutes for missing data cells (which still use `—` or `N/A`).
- **Multi-line list gaps:** separate multi-line list items with an indented U+2800 (`⠀`) line directly under the item's last line, with no blank line around it.
- **Hard breaks and links:** use two trailing spaces (not `\`) to stack lines cleanly when viewed raw; wrap every URL as a Markdown link with a descriptive label and keep clickable links out of code blocks.
- **Command markers:** prefix agent-prompt commands with `✴️ ❯` and reader-terminal commands with `💻 ❯`, each on its own line in inline code.

## Preferences

Read `markdown-hygiene.preferences.md` next to this skill's folder, then `.agents/skills/markdown-hygiene.preferences.md` in the project.
A project's file overrides the user's, and the user's overrides this skill's defaults.
Supported settings:

- `- Table width: N` — target terminal column width for tables (default `100`).

For Claude Code's automatic `!cat` preference loader, see [`harness/claude-code.md`](harness/claude-code.md).

## Related skills

When one of these applies and it's in your skill listing, load it without asking.
If it isn't in your listing, tell the user which skill is missing and ask whether to install it from the same collection this skill came from; don't apply it from memory.

- `writing-hygiene`: content shape, heading outlines, grouping, and what to fold or order where nothing folds.
- `git-hygiene-and-workflows`: commit message structure, unwrapped bodies, and git workflow rules.
- `github-pull-requests`: joining paragraph lines when mirroring a commit body into a pull request.
- `coding-agent-kanban-turn-responses`: coding agent turn responses applying these terminal rules.
- `coding-agent-workflows`: where this skill's preferences files live and who writes them.
