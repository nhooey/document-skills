{
  description = "markdown-hygiene-terminal-rendering: Agent skill — Markdown read in a terminal: tables fitted to its width, glyph width checks, the U+2800 separator line, hard line breaks, clickable links, commands for the reader to run and Mermaid terminal fallbacks";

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
      skillName = "markdown-hygiene-terminal-rendering";
      src = ./.;
    };
}
