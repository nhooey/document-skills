# document-skills

Agent skills for the mechanics of document formats, packaged as a Nix flake.

Each format has its own skills and its own prefix: Markdown as `markdown-hygiene-`, and later PDF, DocX, and others under their own prefixes.
These skills cover how a format works: its syntax, escaping, and how it renders where it is read.
What to say and how to structure it, in any format, is the job of the `writing-hygiene-` skills in writing-skills; each skill here names the writing skills it pairs with.

Each skill is a self-contained directory under [`skills/`](skills/) with a `SKILL.md` that an agent loads on demand.
Skills are built by [`agent-skill-flake`](https://github.com/nhooey/agent-skill-flake).

## Skills

| Skill                                                                                        | What it does                                                                                                                           |
| -------------------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------- |
| [`markdown-hygiene-syntax`](skills/markdown-hygiene-syntax/SKILL.md)                         | One sentence per line and its check, table cell conventions, `<details>` folding, escaping, safe Mermaid diagrams, GitHub callouts.    |
| [`markdown-hygiene-terminal-rendering`](skills/markdown-hygiene-terminal-rendering/SKILL.md) | Markdown read in a terminal: width-fitted tables, glyph width checks, U+2800 separator lines, links, commands, Mermaid text fallbacks. |

## Install

```bash
# Preview what installing every skill would change, without writing anything
nix run github:nhooey/document-skills#preview

# Install all skills into the agent's skill directory
nix run github:nhooey/document-skills#install
```

Package outputs:

- `agent-skills-nhooey-document-all` — the aggregate of every skill (also `default`)
- `agent-skill-nhooey-markdown-hygiene-syntax`
- `agent-skill-nhooey-markdown-hygiene-terminal-rendering`
- `markdown-sentence-per-line` — the sentence-per-line check from `markdown-hygiene-syntax`, for a repository's treefmt or checks

## Development

```bash
nix develop      # enter the dev shell; run `menu` to list commands
fmt              # nixfmt over *.nix, prettier over *.md / *.yaml / *.yml
doc-skills test  # pytest tests: every test; name skills to run only theirs
bb test          # the Babashka tests, tests/*/*_test.clj
check            # nix flake check: the treefmt check and all the tests
```
