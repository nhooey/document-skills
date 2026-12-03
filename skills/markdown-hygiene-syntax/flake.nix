{
  description = "markdown-hygiene-syntax: Agent skill — Markdown syntax for line breaks, table cells, collapsed sections, escaping reserved characters, safe Mermaid diagrams and GitHub alert callouts";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";
    agent-skill-flake.url = "github:nhooey/agent-skill-flake";
    agent-skill-flake.inputs.nixpkgs.follows = "nixpkgs";
  };

  outputs =
    { nixpkgs, agent-skill-flake, ... }:
    agent-skill-flake.lib.mkSkillFlake {
      inherit nixpkgs;
      source = import ../../source.nix;
      skillName = "markdown-hygiene-syntax";
      src = ./.;
    };
}
