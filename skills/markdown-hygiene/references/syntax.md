# Markdown syntax

Detailed syntax rules for repository Markdown files and GitHub-rendered Markdown.

## Line breaks in prose

- **Repository `.md` files:** start each sentence on a line of its own, and never break a line inside one.
  A diff, `git blame`, or review comment then lands on the one sentence it concerns, without reflowing later lines.
  Split a sentence that runs too long into two sentences, align continuation sentences inside list items to the item's text column, and keep Prettier's `proseWrap` at `"preserve"`.
- **Text posted to GitHub:** GitHub turns every newline inside a comment, issue, pull request body, or review comment into a visible line break.
  Join each paragraph into one line there and separate paragraphs with a blank line; lists, tables, and code blocks keep their own lines.
- **Commit messages:** write unwrapped paragraphs or one sentence per line with no mid-sentence hard line wrapping, as `git-hygiene-and-workflows` says.
  Unwrapped commit bodies mirror cleanly into GitHub pull request descriptions without stray mid-sentence breaks, as `github-pull-requests` does.
- **Hard line breaks:** end a line with two trailing spaces or a trailing `\` only where line structure matters, such as a label line above its value.

### Checking one sentence per line

`scripts/sentence_per_line.clj` parses Markdown with `cmark-gfm` and flags any paragraph line, including inside list items and blockquotes, that is followed by another line of the same paragraph and ends without `.`, `!`, `?`, or `…` (before closing emphasis, code, brackets, or quotes).
Code blocks, tables, headings, HTML blocks, YAML frontmatter, GitHub alert markers (`> [!NOTE]`, `> [!TIP]`, `> [!IMPORTANT]`, `> [!WARNING]`, `> [!CAUTION]`) opening a blockquote, paragraph-final lines, lines followed by a list item, and hard breaks are skipped.
It prints `FILE:LINE:` for each flagged line and exits `0` when clean, `1` when any line is flagged, and `2` on an error.
Pass `--fix` to rewrite each flagged paragraph in place while preserving list indentation, block-quote prefixes, opening GitHub alert markers, and hard line breaks; uncertain breaks (such as abbreviations, decimals, or version numbers) are left unsplit and listed on `stderr`.

```bash
nix run github:nhooey/document-skills#markdown-sentence-per-line -- README.md docs/*.md
nix run github:nhooey/document-skills#markdown-sentence-per-line -- --fix README.md docs/*.md
```

Wire it into `treefmt-nix` so `nix fmt` and `nix flake check` enforce it:

```nix
treefmt.settings.formatter.markdown-sentence-per-line = {
  command = lib.getExe inputs.document-skills.packages.${system}.markdown-sentence-per-line;
  includes = [ "*.md" ];
};
```

When converting a hard-wrapped file, touch only prose paragraphs, verify with `git diff --word-diff` that no words changed, run the check, and commit the conversion on its own so it can go in `.git-blame-ignore-revs`.

## Structural syntax lint

`.rumdl.toml` enforces structural Markdown rules that Prettier does not check: incrementing heading levels (`MD001`), dash unordered lists (`MD004`), a single H1 (`MD025`), no trailing heading punctuation (`MD026`), no bold lines as headings (`MD036`), trailing newlines (`MD047`), leading-and-trailing table pipes (`MD055`), consistent table column counts (`MD056`), and blank lines around tables (`MD058`).
Line length (`MD013`) stays disabled so one-sentence-per-line prose is never flagged.

Wire `rumdl` into `treefmt-nix` alongside `markdown-sentence-per-line`:

```nix
treefmt.settings.formatter.rumdl = {
  command = lib.getExe pkgs.rumdl;
  options = [
    "check"
    "--no-cache"
    "--config"
    "${./skills/markdown-hygiene/.rumdl.toml}"
  ];
  includes = [ "*.md" ];
};
```

For edit-time feedback in Claude Code (`Write`/`Edit`) and Antigravity (`write_file`/`edit_file`), wire [`hooks/hooks.json`](../hooks/hooks.json), which runs `scripts/rumdl_post_tool_use.py` via `python3 -I -S` on `*.md` files in non-blocking remind mode.

## Table cell conventions

Table pipe style (`MD055`), column counts (`MD056`), and surrounding blank lines (`MD058`) are enforced by `.rumdl.toml`.

- **Escape literal pipes:** write `\|` inside a table cell even inside a code span, because GFM splits rows on `|` before parsing inline code.
- **No blank cells:** write `—` or `N/A` so "no", "unknown", and "same as above" stay distinct.
- **Binary cells use `✅` and `❌`:** use them only when every cell in the column is genuinely yes or no; keep categorical and numeric values as plain text and right-align numbers with `---:`.
- **Qualifiers on a second line:** use `<br/>` under the main value (`✅<br/>Pro plan only`) rather than an inline dash (`✅ — Pro plan only`), so the leading symbol stays aligned.
- **Link the first column:** make each row's first cell a link to the item's canonical page, docs, or repository, not plain or bold text.

## Collapsed sections

`<details>` and `<summary>` are raw HTML blocks that Markdown passes through, and a blank line is what ends an HTML block so Markdown resumes parsing.

- **Blank line after `</summary>`:** without it, lists, tables, and code fences inside render as raw text.
- **Blank line after `</details>`:** without it, the following paragraph stays inside the HTML block.
- **HTML inside `<summary>`:** write `<b>` and `<code>` rather than `**bold**` or backticks, because the summary line stays in HTML mode.
- **Match surrounding indent:** place the tags at column 0, or at the item's text column inside a list item; add `open` to `<details open>` when it should start expanded.
- **Only where HTML folds:** use `<details>` on GitHub (issues, pull requests, comments, releases, wikis, rendered `.md` files), and omit it in terminals and commit messages where it shows as literal tags.

## Escaping reserved characters

Use a backslash (`\*`) for one or two literal marks in prose, and a code span or fence for identifiers, paths, commands, flags, or regexes.
Avoid escaping marks that are not interpreted in that position, since needless backslashes clutter the source.

- **Pipes in tables:** escape `|` as `\|` even inside code spans in table cells.
- **Backticks inside code spans:** wrap with a longer delimiter padded with spaces, such as ``` `` `x` `` ```, and use four backticks for a fence that encloses a three-backtick fence.
- **No escaping inside code:** a backslash inside a code span or fence renders literally.
- **Angle brackets and entities:** `<` followed by a letter, `/`, `!`, or `?` parses as an HTML tag and vanishes (`<config>` disappears; write `\<config\>` or `` `<config>` ``, while `a < b` is safe); escape literal entities such as `\&copy;`.
- **Line-start block triggers:** escape `#`, `-`, `+`, `*`, `>`, or `1\.` when a literal line starts with them, and avoid a bare `---` or `===` directly under a paragraph line (it becomes a setext heading).
- **Word-edge underscores and links:** `snake_case_name` is safe in CommonMark/GFM, while `_leading`, `trailing_`, `*`, and `~one~`/`~~two~~` format text; escape `\[draft\]` where brackets could match a reference link.
- **Spaces or parentheses in link destinations:** wrap any relative path or URL containing spaces or unbalanced parentheses in angle brackets (`[01 Token issuer](<01 Token issuer/_0-overview.md#desired-state>)`), because CommonMark refuses to parse unbracketed destinations containing spaces and `<...>` stays cleaner in diffs than `%20` escapes.

## Safe Mermaid diagrams

Use only diagram types widely supported across renderers: `flowchart TD` / `flowchart LR`, `sequenceDiagram`, `stateDiagram-v2`, `classDiagram`, `erDiagram`, and `xychart-beta`.
For timelines, schedules, or roadmaps, use a directed `flowchart LR` or a Markdown table instead of specialized timeline or gantt diagrams.

- **Quote labels with punctuation:** wrap any node label containing parentheses, brackets, colons, or quotes in double quotes: `id["Build step (optional)"]` rather than `id[Build step (optional)]`.
- **No HTML tags in labels:** avoid `<br/>`, `<b>`, or other raw HTML inside Mermaid labels, since renderers sanitize or break on them inconsistently.
- **Terminal outputs:** never emit raw Mermaid blocks where a terminal will not render them; see [`terminal-rendering.md`](terminal-rendering.md) for fallbacks.

## GitHub alert callouts

GitHub renders five blockquote callout types: `> [!NOTE]`, `> [!TIP]`, `> [!IMPORTANT]`, `> [!WARNING]`, and `> [!CAUTION]`.

- **Do not nest or stack consecutively:** separate two callouts with prose or a heading, and never put one callout inside another.
- **Keep each callout short:** one to three sentences directly under the marker line, with `>` on every line of the block.
