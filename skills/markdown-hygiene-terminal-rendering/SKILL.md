---
name: markdown-hygiene-terminal-rendering
description: Load before writing or editing Markdown read in a terminal, including coding agent replies, CLI output, commit messages, plan nodes, reports, or READMEs viewed raw. Covers width-fitted and box-drawn tables, glyph width checks, U+2800 list gaps, hard breaks, clickable links, command markers, and Mermaid terminal fallbacks.
tags: [markdown, terminal, writing]
---

# Markdown in a terminal

_Markdown shown in a terminal must read cleanly raw and render cleanly in terminal interfaces: tables fitted to the width, glyphs of verified width, gaps that survive, clickable links, and diagrams that fall back to text._

A terminal draws text on a fixed-width grid and either prints Markdown raw or passes it through a partial renderer.
These rules apply on top of `markdown-hygiene-syntax`.

## Tables

### Placement and formatting

- **Use plain Markdown tables in terminal renderers** (such as coding agent replies), which draw box borders, bold headers, and wrap cells to the window.
- **Not inside a list item:** a table indented under a list item prints as raw pipe rows glued to the item's text.
  End the list with a blank line, name the item on its own line, add a blank line, then the table, then a blank line.
- **Not inside a code block:** a Markdown table inside a fenced block prints as raw `|` and `---`.
- **Keep cell link labels short:** a link label that wraps across lines in a cell can stop being clickable.
- **Pad source columns** to their widest cell so the table also reads cleanly when viewed raw.

### Box-drawn tables

Draw box borders yourself only where nothing renders Markdown: CLI output, commit or tag messages, or a README read with `cat` or `less`.
`scripts/box_table.py` formats tab-separated stdin as a box table, with `--right N,M` for right-aligned columns:

```bash
printf 'Step\tState\tCount\n1\t✅\t12\n2\t🏃\t3\n' | python3 -I scripts/box_table.py --right 2
```

In Markdown that may or may not be rendered, wrap a drawn box table in a fenced `text` block so renderers preserve its lines.
Keep it strictly within the terminal width and out of cells that need clickable links, because code blocks never wrap and print links as plain text.

### Width budget and column balance

A rendered table is as wide as the sum of its columns' widest cells, plus 3 columns per column for borders and padding, plus 1.
Determine the target terminal width in this order:

1. The latest conversation note saying `The terminal is N columns wide` (added when the window width changes).
2. Your preferences below (`- Table width: N`).
3. Otherwise, `100`.

An agent's shell usually has no TTY, so `$COLUMNS` is empty or `0` and `tput cols` returns `80` regardless of the window.
When a table exceeds the width budget:

- **Shorten the widest cells first:** replace sentences with phrases and move detail to a note under the table so columns wrap to similar line counts.
- **Never squeeze a column narrower than its longest word, link label, or code span**, or the renderer will break tokens mid-word.
- **When shortening is not enough:** split the table in two, transpose rows and columns, or convert it to a list.

## Glyph widths

Terminals disagree on emoji, ambiguous East Asian width symbols, and multi-code-point sequences, which breaks table borders and underlines.

- **Count terminal columns, not characters:** emoji and CJK characters take 2 columns, combining marks and zero-width joiners take 0, and characters followed by U+FE0F (`⚠️`) aim for 2.
- **Probe every new glyph** before using it in a table or underline:

```bash
python3 -I scripts/box_table.py --probe '🔗'
```

If the right-hand borders in the probe output do not align on screen, that terminal disagrees on the glyph's width.

- **Prefer single-code-point wide emoji** (most emoji from U+1F300 up, `✅`, `❌`, `⏳`).
  Avoid in tables: ZWJ sequences (`👩‍💻`), flags (`🇨🇦`), skin-tone modifiers, ambiguous-width symbols (`①`, `→` in some fonts), and U+FE0F text-to-emoji pairs (`⚠️`, `❤️`).
- **Keep a short checked set** per document or tool; a glyph alone on its own line is safe because no alignment depends on it.

## Separator lines between multi-line list items

Terminal renderers fold away blank lines, space-only lines, and U+00A0 no-break spaces between multi-line list items, causing items to run together.
Separate multi-line items with a line containing the item's text-column indent followed by **U+2800 BRAILLE PATTERN BLANK** (`⠀`) and nothing else:

```text
1. **First decision:** the summary line.
   A note under the summary.
   ⠀
2. **Second decision:** the summary line.
   - an option
   - another option
   ⠀
3. **A one-line item.**
4. **Another one-line item.**
```

- **Indent to the parent's text column:** 3 spaces under `1. `, 2 under `- `.
- **Place directly under the item's last line** with no blank line above or below it, or renderers draw a double gap.
- **Use only after multi-line items:** consecutive one-line items and the first item after a lead-in take no separator.
- **Verify invisibles by search:** `grep -n $'\u2800'` confirms placement when the character is invisible in an editor.

## Header lines and hard line breaks

Two lines that must stay stacked (such as a header above a decorative underline, or a label above its value) need **2 trailing spaces** at the end of the first line.
A trailing backslash works in CommonMark but prints as a literal `\` when viewed raw.

```text
**Waiting:**··
▔▔▔▔▔▔▔▔▔▔▔▔
```

Draw underlines (`▔` U+2594 or `━` U+2501) at one glyph per column of the header, counting each emoji as 2 columns.
Repository Markdown files keep one sentence per line for raw viewing (`cat`, `less`), while commit messages stay wrapped at 72 columns for `git log`.

## Links

- **Make every URL a Markdown link** with a descriptive label (`[the trial projection](http://127.0.0.1:8765/projection)`), including local URLs.
- **Never emit bare URLs:** long URLs wrap across lines and stop being clickable.
- **Never put clickable links inside code blocks:** keep URLs inside code blocks only when the block is literal config or prompt text meant to be copied verbatim.

## Commands for the reader to run

Put each command on its own line with its marker followed by the command in inline code, joined with `&&` so the reader copies a single line:

- **`✴️ ❯`** for input typed at the coding agent's prompt:
  - Shell commands the session can run start with the agent's shell prefix inside inline code (in Claude Code, `✴️ ❯` `` `! git status` ``) so the output lands in the conversation.
  - Slash commands or prompt inputs omit the prefix (`✴️ ❯` `` `/review` ``).
- **`💻 ❯`** for commands run in the reader's own terminal (`💻 ❯` `` `sudo darwin-rebuild switch` ``): use this for interactive/TTY tools, `sudo`/password prompts, long-running switches or watch loops, and commands needing an environment the agent session lacks.

Both markers are safe on their own lines; probe their widths before putting either in a table.

## Mermaid diagrams in a terminal

Terminal interfaces and raw pagers do not render `mermaid` fenced blocks and print raw graph DSL instead.
Never emit a raw Mermaid block when the output is read in a terminal:

- **Hierarchies and dependency trees:** fall back to an indented tree (`├──` / `└──` in a fenced `text` block) or a nested list.
- **State tables, matrices, and comparisons:** fall back to a compact Markdown table fitted to the terminal width.
- **Short pipelines and flows:** fall back to a concise single-line or compact ASCII flow (`A -> B -> C`) inside a fenced `text` block.

## Nothing folds

Terminals do not collapse `<details>` blocks and print their tags as literal text.
Omit `<details>` in terminal replies, CLI output, and commit messages; use order instead (summary and required actions first, detail last or referenced by path/command), as `writing-hygiene-progressive-disclosure` says.

## Your preferences

!`cat "$(dirname "${CLAUDE_SKILL_DIR}")/markdown-hygiene-terminal-rendering.preferences.md" "${CLAUDE_PROJECT_DIR}/.agents/skills/markdown-hygiene-terminal-rendering.preferences.md" 2>/dev/null || true`

If your agent doesn't run the line above, read `markdown-hygiene-terminal-rendering.preferences.md` next to this skill's folder, then `.agents/skills/markdown-hygiene-terminal-rendering.preferences.md` in the project.
A project's file overrides the user's, and the user's overrides this skill's defaults.
A preferences file can set the terminal width tables must fit, as `- Table width: 120`.

## Related skills

When one of these applies and it's in your skill listing, load it without asking.
If it isn't in your listing, tell the user which skill is missing and ask whether to install it from the same collection this skill came from; don't apply it from memory.

- `markdown-hygiene-syntax`: Markdown syntax for line breaks, table cells, collapsed sections, escaping, Mermaid diagrams, and GitHub callouts.
- `writing-hygiene-information-shape`: deciding between prose, lists, tables, diagrams, and callouts.
- `writing-hygiene-progressive-disclosure`: ordering summary, actions, and detail where nothing folds.
- `coding-agent-kanban-turn-responses`: coding agent turn responses applying these terminal rules.
- `coding-agent-skill-references`: where this skill's preferences files live and who writes them.
