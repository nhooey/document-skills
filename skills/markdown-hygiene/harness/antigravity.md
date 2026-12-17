# Antigravity CLI harness notes

Antigravity CLI (`agy`)-specific conventions for `markdown-hygiene`.

## Terminal tables

`agy` renders GFM table body rows directly adjacent with no horizontal divider between them, making adjacent (especially multi-line wrapped) rows hard to separate visually.
Insert a blank spacer row (`| | | |` matching the table's column count) between body rows in `agy` terminal replies so each row has clean visual separation without breaking column auto-sizing, bold text, or clickable links.
This rule applies **only** to `agy` terminal replies — never add blank spacer rows to tracked `.md` files, GitHub PRs, issues, or comments (which render HTML table borders and row striping), or as substitutes for missing values in real data rows (which still use `—` or `N/A`).

`agy` strips raw HTML `<br>` and `<br/>` tags inside table cells without inserting a newline or space, gluing adjacent text together.
Put one item per row, separate compact items with commas or semicolons, or use a nested list instead of `<br/>` in `agy` terminal tables, reserving `<br/>` for GitHub-rendered Markdown and tracked `.md` files.

## List-to-heading spacing

`agy` collapses the blank line between a bulleted or numbered list's last item and an immediately following heading (such as `###`), causing the heading to crowd against the list.
Put a single `⠀` (U+2800 BRAILLE PATTERN BLANK) line or a `---` horizontal rule before a heading that immediately follows a list in `agy` terminal replies.
