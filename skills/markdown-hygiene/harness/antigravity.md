# Antigravity CLI harness notes

Antigravity CLI (`agy`)-specific rendering workarounds for `markdown-hygiene`.
Load this file only when running inside `agy`; never apply these workarounds in other harnesses, tracked `.md` files, or GitHub issues, PRs, or comments.

## Terminal tables

`agy` renders GFM table body rows directly adjacent with no horizontal divider between them, making adjacent (especially multi-line wrapped) rows hard to separate visually.
Insert a blank spacer row (`| | | |` matching the table's column count) between body rows in `agy` terminal replies so each row has clean visual separation without breaking column auto-sizing, bold text, or clickable links.
Keep `—` or `N/A` rather than blank cells for missing values in real data rows.

```markdown
| Task   | Status | Notes                 |
| ------ | ------ | --------------------- |
| Format | Done   | Clean after `nix fmt` |
|        |        |                       |
| Check  | Done   | All checks passed     |
```

`agy` strips raw HTML `<br>` and `<br/>` tags inside table cells without inserting a newline or space, gluing adjacent text together.
Put one item per row, separate compact items with commas or semicolons, or use a nested list instead of `<br/>` in `agy` terminal tables, reserving `<br/>` for GitHub-rendered Markdown and tracked `.md` files.

## Heading and list spacing

`agy` collapses blank lines around Markdown headings (`###`), both after a preceding paragraph or list and before an immediately following list.
Separate headings from preceding lists or paragraphs with a `---` horizontal rule or a single `⠀` (U+2800 BRAILLE PATTERN BLANK) line in `agy` terminal replies.
Separate multi-line list items with an indented `⠀` line aligned to the item's text column directly below the item's last line, with no blank line around it.
