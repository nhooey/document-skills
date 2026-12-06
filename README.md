# document-skills

Agent skills for the mechanics of document formats, packaged as a Nix flake.

Each format has its own skill or prefix: Markdown as `markdown-hygiene`, and later PDF, DocX, and others under their own names.
These skills cover how a format works: its syntax, escaping, and how it renders where it is read.
What to say and how to structure it, in any format, is the job of the `writing-hygiene-` skills in writing-skills; each skill here names the writing skills it pairs with.

Each skill is a self-contained directory under [`skills/`](skills/) with a `SKILL.md` that an agent loads on demand.
Skills are built by [`agent-skills-nix`](https://github.com/nhooey/agent-skills-nix).

## Skills

| Skill                                                  | What it does                                                                                                                                                                                                                                                                                      |
| ------------------------------------------------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| [`markdown-hygiene`](skills/markdown-hygiene/SKILL.md) | Markdown syntax (one sentence per line and its check, table cells, `<details>` folding, escaping, safe Mermaid diagrams, GitHub callouts) and terminal rendering (width-fitted and box-drawn tables, glyph width checks, U+2800 separator lines, links, command markers, Mermaid text fallbacks). |

## Install

```bash
# Preview what installing every skill would change, without writing anything
nix run github:nhooey/document-skills#preview

# Install all skills into the agent's skill directory
nix run github:nhooey/document-skills#install
```

Package outputs:

- `agent-skills-nhooey-document-all` — the aggregate of every skill (also `default`)
- `agent-skill-nhooey-markdown-hygiene`
- `markdown-sentence-per-line` — the sentence-per-line check from `markdown-hygiene`, for a repository's treefmt or checks

## Development

```bash
nix develop      # enter the dev shell; run `menu` to list commands
fmt              # nixfmt over *.nix, prettier over *.md / *.yaml / *.yml
doc-skills test  # pytest tests: every test; name skills to run only theirs
bb test          # the Babashka tests, tests/*/*_test.clj
check            # nix flake check: the treefmt check and all the tests
```
