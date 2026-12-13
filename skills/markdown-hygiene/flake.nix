{
  description = "markdown-hygiene: Agent skill — Markdown syntax (one sentence per line and its check, table cells, collapsed sections, escaping, safe Mermaid diagrams, GitHub callouts) and terminal rendering (width-fitted and box-drawn tables, glyph width checks, U+2800 gaps, hard breaks, clickable links, command markers, Mermaid fallbacks)";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";
    agent-skills-nix = {
      url = "github:nhooey/agent-skills-nix";
      inputs.nixpkgs.follows = "nixpkgs";
    };
  };

  outputs =
    { nixpkgs, agent-skills-nix, ... }:
    agent-skills-nix.lib.mkSkillFlake {
      inherit nixpkgs;
      source = import ../../source.nix;
      skillName = "markdown-hygiene";
      src = ./.;
      extraFiles = [ ".rumdl.toml" ];
      extraDirs = [
        "harness"
        "hooks"
        "model-tiers"
      ];
    };
}
