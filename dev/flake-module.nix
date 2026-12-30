{
  inputs,
  self,
  ...
}:
{
  imports = [
    inputs.devshell.flakeModule
    inputs.treefmt-nix.flakeModule
  ];

  perSystem =
    {
      system,
      pkgs,
      lib,
      ...
    }:
    let
      # The Python the Python tests run on. Only maintainers run the
      # tests, so they may use libraries; the skills' own Python scripts
      # stay standard library, which agent-skills-nix's `skill-layout`
      # check enforces.
      testPython = pkgs.python3.withPackages (ps: [ ps.pytest ]);

      # `doc-skills test` runs each language's tool on tests/, and
      # `doc-skills test SKILL...` on tests/SKILL..., from $PRJ_ROOT (set
      # by the dev shell), else the current directory. A named skill must
      # have a folder under tests/, and each language's tool runs only on
      # the named folders holding that language's tests; a named folder
      # holding none fails, as does a tool that runs no test. Each
      # language's tool runs with the same command here as in that
      # language's check below: pytest as `python3 -I -B -m pytest`, on
      # testPython.
      docSkills = pkgs.writeShellApplication {
        name = "doc-skills";
        runtimeInputs = [
          testPython
          pkgs.findutils
          pkgs.rumdl
        ];
        text = builtins.readFile ../scripts/doc-skills.sh;
      };

      sentencePerLine = self.packages.${system}.markdown-sentence-per-line;
      sentenceBreakData = sentencePerLine.passthru.sentenceBreakData;
      agyMarkdownLintVersion = (lib.importTOML ../tools/agy-markdown-lint/Cargo.toml).package.version;
    in
    {
      # One check per language, each running that language's tool on its
      # tests under tests/, as the dev shell's command for it does.
      #
      # pytest: its source is pytest.ini, tests/ and each skill's
      # SKILL.md and scripts/, for tests of the skills to read. An edit
      # to a reference page doesn't rerun it.
      checks.pytest =
        let
          skillDirs = lib.attrNames (
            lib.filterAttrs (_: type: type == "directory") (builtins.readDir ../skills)
          );
          src = lib.fileset.toSource {
            root = ../.;
            fileset = lib.fileset.unions (
              [
                ../pytest.ini
                ../tests
              ]
              ++ lib.concatMap (name: [
                (lib.fileset.maybeMissing (../skills + "/${name}/.rumdl.toml"))
                (lib.fileset.maybeMissing (../skills + "/${name}/SKILL.md"))
                (lib.fileset.maybeMissing (../skills + "/${name}/harness"))
                (lib.fileset.maybeMissing (../skills + "/${name}/hooks"))
                (lib.fileset.maybeMissing (../skills + "/${name}/scripts"))
              ]) skillDirs
            );
          };
        in
        pkgs.runCommand "pytest" {
          inherit src;
          nativeBuildInputs = [
            testPython
            pkgs.rumdl
          ];
        } (builtins.readFile ../scripts/pytest-check.sh);

      # bb-test: `bb test`, the `test` task in bb.edn, on bb.edn and the
      # Clojure files under skills/, tests/, and scripts/. The sentence-per-line
      # tests parse with cmark-gfm, and their end-to-end cases run the
      # packaged program.
      checks.bb-test = pkgs.runCommand "bb-test" {
        src = lib.fileset.toSource {
          root = ../.;
          fileset = lib.fileset.unions [
            ../bb.edn
            (lib.fileset.fileFilter (file: file.hasExt "clj") ../skills)
            (lib.fileset.fileFilter (file: file.hasExt "clj") ../tests)
            (lib.fileset.fileFilter (file: file.hasExt "clj") ../scripts)
          ];
        };
        nativeBuildInputs = [
          pkgs.babashka-unwrapped
          pkgs.cmark-gfm
        ];
        SENTENCE_BREAK_DATA = sentenceBreakData;
        SENTENCE_PER_LINE = lib.getExe sentencePerLine;
      } (builtins.readFile ../scripts/bb-test-check.sh);

      # agy-markdown-lint: Rust unit IR tests, CLI integration tests over
      # standalone fixtures, and clippy (`-D warnings`).
      checks.agy-markdown-lint = pkgs.rustPlatform.buildRustPackage {
        pname = "agy-markdown-lint-check";
        version = agyMarkdownLintVersion;
        buildType = "debug";
        src = lib.fileset.toSource {
          root = ../.;
          fileset = lib.fileset.unions [
            ../tools/agy-markdown-lint/Cargo.toml
            ../tools/agy-markdown-lint/Cargo.lock
            ../tools/agy-markdown-lint/src
            ../tools/agy-markdown-lint/tests
            ../tests/fixtures/agy-markdown-lint
          ];
        };
        cargoRoot = "tools/agy-markdown-lint";
        buildAndTestSubdir = "tools/agy-markdown-lint";
        cargoLock.lockFile = ../tools/agy-markdown-lint/Cargo.lock;
        doCheck = true;
        nativeCheckInputs = [ pkgs.clippy ];
        CARGO_TARGET = pkgs.stdenv.hostPlatform.rust.rustcTargetSpec;
        postCheck = builtins.readFile ../scripts/check_agy_markdown_lint_clippy.sh;
        installPhase = ''
          touch "$out"
        '';
      };

      # antigravity-plugin: manifest, passthru metadata, root hooks.json
      # store-path verification, symlink-free layout, and smoke execution
      # against clean and violating transcript fixtures.
      checks.antigravity-plugin =
        let
          agyPlugin = self.packages.${system}.antigravity-plugin;
          agyLint = self.packages.${system}.agy-markdown-lint;
        in
        assert lib.assertMsg (
          agyPlugin.antigravityPluginName == "document-skills"
        ) "antigravity-plugin antigravityPluginName mismatch: ${agyPlugin.antigravityPluginName}";
        assert lib.assertMsg (
          agyPlugin.version == agyMarkdownLintVersion
        ) "antigravity-plugin version mismatch: ${agyPlugin.version} != ${agyMarkdownLintVersion}";
        pkgs.runCommand "antigravity-plugin-check" {
          nativeBuildInputs = [
            pkgs.findutils
            pkgs.jq
          ];
          PLUGIN_ROOT = agyPlugin;
          EXPECTED_BIN = lib.getExe agyLint;
          EXPECTED_VERSION = agyPlugin.version;
          FIXTURES_DIR = lib.fileset.toSource {
            root = ../.;
            fileset = ../tests/fixtures/agy-markdown-lint/transcripts;
          };
        } (builtins.readFile ../scripts/check_antigravity_plugin.sh);

      devshells.default = {
        devshell = {
          name = "document-skills";
          motd = ''
            {bold}{14}🚀 Entering document-skills dev shell{reset}
            Run {bold}menu{reset} to list available commands.
          '';
        };

        # The test Python, for pytest's own options (`python3 -m pytest -k
        # NAME tests`) beyond what `doc-skills test` takes, cmark-gfm for
        # `bb test`, and the Rust toolchain for `tools/agy-markdown-lint`.
        # Keep `agy-markdown-lint` itself out of the dev shell closure so
        # `direnv` never rebuilds the crate on Rust edits.
        packages = [
          testPython
          pkgs.cargo
          pkgs.clippy
          pkgs.cmark-gfm
          pkgs.rumdl
          pkgs.rustc
          pkgs.rustfmt
        ];

        env = [
          {
            name = "SENTENCE_BREAK_DATA";
            value = sentenceBreakData;
          }
        ];

        commands = [
          # ci
          {
            category = "ci";
            name = "check";
            command = "nix flake check";
            help = "Run all flake checks (treefmt, pytest, bb-test, agy-markdown-lint, antigravity-plugin)";
          }

          # dev
          {
            category = "dev";
            name = "bb";
            package = pkgs.babashka-unwrapped;
            help = "Run the Babashka tests: bb test";
          }
          {
            category = "dev";
            name = "doc-skills";
            package = docSkills;
            help = "Run the Python tests: doc-skills test [SKILL...]";
          }
          {
            category = "dev";
            name = "fmt";
            command = "nix fmt";
            help = "Format Nix, Rust, Shell, Markdown, and YAML files";
          }
          {
            category = "dev";
            name = "markdown-sentence-per-line";
            package = sentencePerLine;
            help = "Flag Markdown lines that end mid-sentence (markdown-sentence-per-line --help)";
          }

          # maintenance
          {
            category = "maintenance";
            name = "update-flake";
            command = "nix flake update";
            help = "Update flake.lock inputs";
          }
        ];
      };

      # `nix fmt` runs nixfmt over `.nix`, rustfmt over `.rs`, shfmt over `.sh`,
      # yamlfmt over `.yaml` / `.yml`, and `markdown-sentence-per-line` plus
      # `rumdl` over `.md`; the module also surfaces a `checks.${system}.treefmt`
      # so `nix flake check` fails on any unformatted file.
      treefmt = {
        projectRootFile = "flake.nix";
        programs = {
          nixfmt.enable = true;
          rustfmt.enable = true;
          shfmt.enable = true;
          yamlfmt.enable = true;
        };
        settings.global.excludes = [
          "tests/fixtures/**"
        ];
        settings.formatter.markdown-sentence-per-line = {
          command = lib.getExe sentencePerLine;
          includes = [ "*.md" ];
        };
        settings.formatter.rumdl = {
          command = lib.getExe pkgs.rumdl;
          options = [
            "check"
            "--no-cache"
            "--config"
            "${../skills/markdown-hygiene/.rumdl.toml}"
          ];
          includes = [ "*.md" ];
        };
      };
    };
}
