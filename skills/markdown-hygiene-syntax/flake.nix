{
  description = "markdown-hygiene-syntax: Agent skill — Markdown syntax for line breaks, table cells, collapsed sections, escaping reserved characters, safe Mermaid diagrams and GitHub alert callouts";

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
      skillName = "markdown-hygiene-syntax";
      src = ./.;
    };
}
