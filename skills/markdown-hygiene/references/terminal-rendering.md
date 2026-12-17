# Markdown in a terminal

A terminal draws text on a fixed-width grid and either prints Markdown raw or passes it through a partial renderer.
These rules apply on top of [`syntax.md`](syntax.md).

## Tables

### Placement and formatting

- **Use plain Markdown tables in terminal renderers** (such as coding agent replies), which draw box borders, bold headers, and wrap cells to the window.
- **Not inside a list item:** a table indented under a list item prints as raw pipe rows glued to the item's text.
  End the list with a blank line, name the item on its own line, add a blank line, then the table, then a blank line.
- **Not inside a code block:** a Markdown table inside a fenced block prints as raw `|` and `---`.
- **Keep cell link labels short:** a link label that wraps across lines in a cell can stop being clickable.
- **No `<br/>` tags in terminal table cells:** terminal renderers either print `<br/>` verbatim or strip it without inserting a newline or space (as `agy` does, gluing adjacent text together).
  Split items across rows, separate compact items with punctuation, or use a nested list instead, reserving `<br/>` for GitHub-rendered Markdown and tracked `.md` files.
- **Pad source columns** to their widest cell so the table also reads cleanly when viewed raw.

### Row separation in terminal renderers

- **Antigravity CLI (`agy`) terminal replies:** `agy` renders GFM table body rows directly adjacent with no horizontal divider between them, making adjacent (especially multi-line wrapped) rows hard to separate visually.
  Insert a blank spacer row (`| | | |` matching the table's column count) between body rows so each row has clean visual separation without breaking column auto-sizing, bold text, or clickable links; see [`harness/antigravity.md`](../harness/antigravity.md).
- **Scope limit:** blank spacer rows apply only to `agy` terminal replies.
  Do not add them to tracked `.md` files or GitHub PRs, issues, or comments (which render HTML table borders and row striping), and still use `—` or `N/A` rather than blank cells for missing values in real data rows.
- **Claude Code terminal replies:** do **not** insert blank spacer rows in Claude Code, because its native renderer already draws Unicode box-drawing horizontal dividers (`├───┼───┤`) between every body row; see [`harness/claude-code.md`](../harness/claude-code.md).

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

1. The latest conversation note stating the terminal width (if the harness provides one).
2. Your preferences (`- Table width: N`).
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
Separate multi-line items with a line containing the item's text-column indent followed by **U+2800 BRAILLE PATTERN BLANK** (`⠀`) and nothing else.

- **Indent to the parent's text column:** 3 spaces under `1. `, 2 under `- `.
- **Place directly under the item's last line** with no blank line above or below it, or renderers draw a double gap.
- **Use only after multi-line items:** consecutive one-line items and the first item after a lead-in take no separator.
- **Verify invisibles by search:** `grep -n $'\u2800'` confirms placement when the character is invisible in an editor.
- **List-to-heading spacing (`agy` only):** in Antigravity CLI (`agy`) terminal replies, put a single `⠀` (U+2800) line or `---` before a heading that immediately follows a list; do not add it in Claude Code, which preserves vertical spacing natively (see [`harness/antigravity.md`](../harness/antigravity.md) and [`harness/claude-code.md`](../harness/claude-code.md)).

## Header lines and hard line breaks

Two lines that must stay stacked (such as a header above a decorative underline, or a label above its value) need **2 trailing spaces** at the end of the first line.
A trailing backslash works in CommonMark but prints as a literal `\` when viewed raw.
Draw underlines (`▔` U+2594 or `━` U+2501) at one glyph per column of the header, counting each emoji as 2 columns.
Repository Markdown files and commit messages keep one sentence per line (or unwrapped paragraphs) with no mid-sentence hard line wrapping.

## Links

- **Make every URL a Markdown link** with a descriptive label (`[the trial projection](http://127.0.0.1:8765/projection)`), including local URLs.
- **Never emit bare URLs:** long URLs wrap across lines and stop being clickable.
- **Never put clickable links inside code blocks:** keep URLs inside code blocks only when the block is literal config or prompt text meant to be copied verbatim.

## Commands for the reader to run

Put each command on its own line with its marker followed by the command in inline code, joined with `&&` so the reader copies a single line:

- **`✴️ ❯`** for input typed at the coding agent's prompt (slash commands, prompt inputs, or shell commands the session can run using the harness's shell prefix).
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
Omit `<details>` in terminal replies, CLI output, and commit messages; use order instead (summary and required actions first, detail last or referenced by path/command), as `writing-hygiene` says.
