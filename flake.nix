{
  description = "document-skills: Agent skills for the mechanics of document formats (Markdown now; later PDF, DocX), as a Nix flake";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";
    systems.url = "github:nix-systems/default";
    flake-parts = {
      url = "github:hercules-ci/flake-parts";
      inputs.nixpkgs-lib.follows = "nixpkgs";
    };
    # `agent-skills-nix` is the builder library, not a skill — it turns skill
    # directories into installable flakes and aggregates them via
    # `mkAllSkillsFlake`. It carries zero skill inputs, so keeping it here
    # does not drag the skill mesh into the root lock; project dev-shell
    # skills are declared in `.agents/skills.yaml`.
    agent-skills-nix = {
      url = "github:nhooey/agent-skills-nix";
      inputs = {
        nixpkgs.follows = "nixpkgs";
        flake-parts.follows = "flake-parts";
        systems.follows = "systems";
      };
    };
    # Unicode CLDR sentence-break suppressions (`common/segments/en.xml`),
    # compiled at build time alongside nixpkgs' `unicode-character-database`
    # into an EDN data file for `markdown-sentence-per-line`.
    unicode-cldr = {
      url = "github:unicode-org/cldr/release-49";
      flake = false;
    };
  };

  outputs =
    {
      nixpkgs,
      flake-parts,
      agent-skills-nix,
      ...
    }@inputs:
    let
      # The skills this repo outputs: every skill under ./skills built into
      # per-skill packages. Project dev-shell skills are declared in
      # `.agents/skills.yaml`.
      base = agent-skills-nix.lib.mkAllSkillsFlake {
        inherit nixpkgs;
        source = import ./source.nix;
        skillsDir = ./skills;
        packagePrefix = "agent-skill-";
        # Ship the reference pages a SKILL.md links beside it (examples.md,
        # commands.md, ...); by default only SKILL.md, references/ and
        # scripts/ are installed. Lower-case names only, so a skill's
        # README.md stays in the repo for people instead of being installed.
        extraFiles = [
          "[a-z]*.md"
          ".rumdl.toml"
        ];
        extraDirs = [
          "harness"
          "hooks"
          "model-tiers"
        ];
        # Name the aggregate by owner+topic (agent-skills-nhooey-document-all)
        # rather than the owner-wide `agent-skills-nhooey-all`. The owner-wide
        # key would collide across all repos this owner publishes under
        # agent-skills-nixpkgs / nur-packages' last-write-wins `//` merge; the
        # owner+topic name is resolvable and unique, mirroring git-skills's
        # `agent-skills-nhooey-git-all`. The aggregate carries the home-manager
        # `isFlakeSkillsEnv` passthru itself, so `default` is directly
        # installable.
        name = "agent-skills-nhooey-document-all";
      };
    in
    flake-parts.lib.mkFlake { inherit inputs; } {
      systems = import inputs.systems;
      imports = [
        inputs.flake-parts.flakeModules.partitions
      ];

      partitionedAttrs = {
        checks = "dev";
        devShells = "dev";
        formatter = "dev";
      };

      partitions.dev = {
        extraInputsFlake = ./dev;
        module = {
          imports = [ ./dev/flake-module.nix ];
        };
      };

      perSystem =
        {
          system,
          pkgs,
          lib,
          ...
        }:
        let
          # Compiled UCD SentenceBreakProperty.txt + CLDR common/segments/en.xml
          # data file, consumed at runtime by markdown-sentence-per-line.
          sentenceBreakData = pkgs.runCommand "sentence-break-data.edn" {
            nativeBuildInputs = [ pkgs.babashka-unwrapped ];
            compiler = ./scripts/compile_sentence_break_data.clj;
            ucdFile = "${pkgs.unicode-character-database}/share/unicode/auxiliary/SentenceBreakProperty.txt";
            cldrFile = "${inputs.unicode-cldr}/common/segments/en.xml";
          } (builtins.readFile ./scripts/build_sentence_break_data.sh);

          # The sentence-per-line check from markdown-hygiene,
          # run by Babashka with cmark-gfm, its Markdown parser, on its PATH. Other
          # repositories add it to their treefmt or checks, as that skill's references
          # show. scripts/build_sentence_per_line.sh builds it from these
          # attributes.
          sentencePerLine = pkgs.runCommand "markdown-sentence-per-line" {
            nativeBuildInputs = [ pkgs.makeWrapper ];
            sentencePerLineScript = ./skills/markdown-hygiene/scripts/sentence_per_line.clj;
            inherit sentenceBreakData;
            babashka = lib.getExe pkgs.babashka-unwrapped;
            parserPath = lib.makeBinPath [ pkgs.cmark-gfm ];
            meta.mainProgram = "markdown-sentence-per-line";
            passthru = {
              inherit sentenceBreakData;
            };
          } (builtins.readFile ./scripts/build_sentence_per_line.sh);

          # Parser-based Antigravity CLI PostInvocation Markdown compliance linter.
          agyMarkdownLintVersion = (lib.importTOML ./tools/agy-markdown-lint/Cargo.toml).package.version;
          agyMarkdownLint = pkgs.rustPlatform.buildRustPackage {
            pname = "agy-markdown-lint";
            version = agyMarkdownLintVersion;
            src = lib.fileset.toSource {
              root = ./.;
              fileset = lib.fileset.unions [
                ./tools/agy-markdown-lint/Cargo.toml
                ./tools/agy-markdown-lint/Cargo.lock
                ./tools/agy-markdown-lint/src
              ];
            };
            cargoRoot = "tools/agy-markdown-lint";
            buildAndTestSubdir = "tools/agy-markdown-lint";
            cargoLock.lockFile = ./tools/agy-markdown-lint/Cargo.lock;
            doCheck = false;
            meta = {
              description = "Parser-based Antigravity CLI PostInvocation Markdown compliance linter";
              license = lib.licenses.mit;
              mainProgram = "agy-markdown-lint";
            };
          };

          # Native Antigravity plugin `document-skills`: plugins/antigravity/
          # with its root PostInvocation hooks.json wired to the Nix-store
          # agy-markdown-lint binary. Exposes `passthru.antigravityPluginName`
          # and `passthru.version` for agent-plugins-nix's `mkAntigravityPluginDir`.
          antigravityPlugin =
            let
              manifest = lib.importJSON ./plugins/antigravity/plugin.json;
              hooksJson = pkgs.replaceVars ./plugins/antigravity/hooks.json {
                inherit agyMarkdownLint;
              };
            in
            pkgs.runCommand "antigravity-plugin-${manifest.name}-${manifest.version}" {
              nativeBuildInputs = [ pkgs.jq ];
              pluginJson = ./plugins/antigravity/plugin.json;
              inherit hooksJson;
              passthru = {
                antigravityPluginName = manifest.name;
                inherit (manifest) version;
              };
            } (builtins.readFile ./scripts/build_antigravity_plugin.sh);
        in
        {
          packages = base.packages.${system} // {
            agy-markdown-lint = agyMarkdownLint;
            antigravity-plugin = antigravityPlugin;
            markdown-sentence-per-line = sentencePerLine;
          };
        };
    };
}
