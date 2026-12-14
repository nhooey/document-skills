---
tier: standard
min-era: 2024
---

# Worked examples

Concrete examples for the rules in [`SKILL.md`](../SKILL.md), [`references/syntax.md`](../references/syntax.md), and [`references/terminal-rendering.md`](../references/terminal-rendering.md).

## Table cells

Binary column with `<br/>` qualifiers and linked first column:

```markdown
| Keyboard                                     | Wireless                 | Hot-swappable switches |
| -------------------------------------------- | ------------------------ | ---------------------- |
| [Glove80](https://www.moergo.com/)           | ✅<br/>Bluetooth via ZMK | ✅                     |
| [Moonlander](https://www.zsa.io/moonlander/) | ❌<br/>USB-C only        | ✅                     |
```

## Table row spacers in `agy` terminal replies

Insert a blank spacer row matching the column count between body rows in Antigravity CLI (`agy`) terminal replies only (not in Claude Code, tracked `.md` files, or GitHub comments):

```markdown
| Task   | Status | Notes                 |
| ------ | ------ | --------------------- |
| Format | Done   | Clean after `nix fmt` |
|        |        |                       |
| Check  | Done   | All checks passed     |
```

## Collapsed section

Blank lines after `</summary>` and `</details>` resume Markdown parsing:

```markdown
<details>
<summary>Already current (4)</summary>

- auth
- docs

</details>

The next paragraph.
```

## GitHub alert callout

```markdown
> [!WARNING]
> Rotating the key invalidates active sessions immediately.
```

## Separator lines between multi-line list items

Place indented U+2800 (`⠀`) directly below each multi-line item, with no blank line around it:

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

## Stacked header with underline

Two trailing spaces (`··`) force a hard line break without printing a literal `\` when viewed raw:

```text
**Waiting:**··
▔▔▔▔▔▔▔▔▔▔▔▔
```
