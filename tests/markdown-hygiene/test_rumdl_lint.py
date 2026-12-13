"""Tests for markdown-hygiene's rumdl configuration and PostToolUse reminder hook.

Run them in the dev shell with `doc-skills test markdown-hygiene`; `nix flake check`
runs them as `checks.<system>.pytest`.
"""

from __future__ import annotations

import json
import subprocess
import sys
from pathlib import Path

import pytest
import rumdl_post_tool_use

REPO_ROOT = Path(__file__).resolve().parents[2]
SKILL_DIR = REPO_ROOT / "skills" / "markdown-hygiene"
RUMDL_CONFIG = SKILL_DIR / ".rumdl.toml"
HOOKS_JSON = SKILL_DIR / "hooks" / "hooks.json"
HOOK_SCRIPT = Path(rumdl_post_tool_use.__file__)
FIXTURES_DIR = REPO_ROOT / "tests" / "fixtures" / "rumdl"

ENABLED_RULES: tuple[str, ...] = (
    "MD001",
    "MD004",
    "MD025",
    "MD026",
    "MD036",
    "MD047",
    "MD055",
    "MD056",
    "MD058",
)


def run_rumdl(target: Path) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        [
            "rumdl",
            "check",
            "--no-cache",
            "--output-format",
            "json",
            "--config",
            str(RUMDL_CONFIG),
            str(target),
        ],
        capture_output=True,
        text=True,
        encoding="utf-8",
        check=False,
    )


def run_hook(payload: str) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        [sys.executable, "-I", "-S", str(HOOK_SCRIPT)],
        input=payload,
        capture_output=True,
        text=True,
        encoding="utf-8",
        check=False,
    )


@pytest.mark.parametrize("rule", ENABLED_RULES)
def test_rumdl_passing_fixture(rule: str) -> None:
    fixture = FIXTURES_DIR / f"{rule.lower()}_pass.md"
    assert fixture.is_file(), f"missing passing fixture {fixture}"
    result = run_rumdl(fixture)
    assert result.returncode == 0, f"{fixture.name} failed: {result.stdout} {result.stderr}"


@pytest.mark.parametrize("rule", ENABLED_RULES)
def test_rumdl_failing_fixture(rule: str) -> None:
    fixture = FIXTURES_DIR / f"{rule.lower()}_fail.md"
    assert fixture.is_file(), f"missing failing fixture {fixture}"
    result = run_rumdl(fixture)
    assert result.returncode != 0, f"{fixture.name} unexpectedly passed"
    diagnostics = json.loads(result.stdout)
    reported_rules = {entry["rule"] for entry in diagnostics}
    assert rule in reported_rules, f"expected {rule} in {reported_rules}"


def test_md013_is_disabled_for_long_sentences() -> None:
    fixture = FIXTURES_DIR / "md013_pass.md"
    assert fixture.is_file()
    result = run_rumdl(fixture)
    assert result.returncode == 0, f"{fixture.name} failed: {result.stdout} {result.stderr}"


def test_hooks_json_declares_dual_vocabulary_post_tool_use() -> None:
    data = json.loads(HOOKS_JSON.read_text(encoding="utf-8"))
    post_tool_use = data["hooks"]["PostToolUse"]
    assert len(post_tool_use) == 1
    entry = post_tool_use[0]
    assert entry["matcher"] == "Write|Edit|write_file|edit_file"
    handler = entry["hooks"][0]
    assert handler["type"] == "command"
    assert handler["command"].startswith("python3 -I -S ")
    script_rel = handler["command"].split()[-1]
    assert (HOOKS_JSON.parent / script_rel).resolve() == HOOK_SCRIPT.resolve()


@pytest.mark.parametrize(
    ("payload", "expected"),
    [
        pytest.param(
            {
                "hook_event_name": "PostToolUse",
                "tool_name": "Write",
                "tool_input": {"file_path": "/tmp/doc.md"},
            },
            rumdl_post_tool_use.HookRequest(
                harness="claude-code",
                tool_name="Write",
                file_path="/tmp/doc.md",
            ),
            id="claude-code Write",
        ),
        pytest.param(
            {
                "hook_event_name": "PostToolUse",
                "tool_name": "Edit",
                "tool_input": {"file_path": "/tmp/doc.md"},
            },
            rumdl_post_tool_use.HookRequest(
                harness="claude-code",
                tool_name="Edit",
                file_path="/tmp/doc.md",
            ),
            id="claude-code Edit",
        ),
        pytest.param(
            {
                "hookEventName": "PostToolUse",
                "toolCall": {
                    "name": "write_file",
                    "args": {"Path": "/tmp/doc.md"},
                },
            },
            rumdl_post_tool_use.HookRequest(
                harness="antigravity",
                tool_name="write_file",
                file_path="/tmp/doc.md",
            ),
            id="antigravity write_file",
        ),
        pytest.param(
            {
                "hookEventName": "PostToolUse",
                "toolCall": {
                    "name": "edit_file",
                    "args": {"Path": "/tmp/doc.md"},
                },
            },
            rumdl_post_tool_use.HookRequest(
                harness="antigravity",
                tool_name="edit_file",
                file_path="/tmp/doc.md",
            ),
            id="antigravity edit_file",
        ),
    ],
)
def test_parse_request(
    payload: dict[str, object],
    expected: rumdl_post_tool_use.HookRequest,
) -> None:
    assert rumdl_post_tool_use.parse_request(payload) == expected


@pytest.mark.parametrize(
    ("request_obj", "expected"),
    [
        pytest.param(
            rumdl_post_tool_use.HookRequest("claude-code", "Write", "README.md"),
            True,
            id="markdown Write",
        ),
        pytest.param(
            rumdl_post_tool_use.HookRequest("antigravity", "edit_file", "NOTES.MD"),
            True,
            id="uppercase markdown edit_file",
        ),
        pytest.param(
            rumdl_post_tool_use.HookRequest("claude-code", "Write", "flake.nix"),
            False,
            id="non-markdown file",
        ),
        pytest.param(
            rumdl_post_tool_use.HookRequest("antigravity", "run_command", "README.md"),
            False,
            id="unsupported tool",
        ),
    ],
)
def test_should_lint(request_obj: rumdl_post_tool_use.HookRequest, expected: bool) -> None:
    assert rumdl_post_tool_use.should_lint(request_obj) is expected


def test_build_response_formats_each_harness() -> None:
    assert rumdl_post_tool_use.build_response("claude-code", None) == {}
    assert rumdl_post_tool_use.build_response("antigravity", None) == {}
    assert rumdl_post_tool_use.build_response("claude-code", "fix me") == {
        "hookSpecificOutput": {
            "hookEventName": "PostToolUse",
            "additionalContext": "fix me",
        }
    }
    assert rumdl_post_tool_use.build_response("antigravity", "fix me") == {
        "overwriteResult": "fix me",
    }


def test_hook_cli_reminds_claude_code_on_failing_fixture() -> None:
    fixture = FIXTURES_DIR / "md026_fail.md"
    payload = json.dumps(
        {
            "hook_event_name": "PostToolUse",
            "tool_name": "Edit",
            "tool_input": {"file_path": str(fixture)},
        }
    )
    result = run_hook(payload)
    assert result.returncode == 0
    output = json.loads(result.stdout)
    context = output["hookSpecificOutput"]["additionalContext"]
    assert "MD026" in context
    assert str(fixture) in context


def test_hook_cli_reminds_antigravity_on_failing_fixture() -> None:
    fixture = FIXTURES_DIR / "md058_fail.md"
    payload = json.dumps(
        {
            "hookEventName": "PostToolUse",
            "toolCall": {
                "name": "write_file",
                "args": {"Path": str(fixture)},
            },
        }
    )
    result = run_hook(payload)
    assert result.returncode == 0
    output = json.loads(result.stdout)
    assert "MD058" in output["overwriteResult"]
    assert str(fixture) in output["overwriteResult"]


def test_hook_cli_returns_empty_json_on_passing_fixture() -> None:
    fixture = FIXTURES_DIR / "md001_pass.md"
    payload = json.dumps(
        {
            "hookEventName": "PostToolUse",
            "toolCall": {
                "name": "edit_file",
                "args": {"Path": str(fixture)},
            },
        }
    )
    result = run_hook(payload)
    assert result.returncode == 0
    assert json.loads(result.stdout) == {}


def test_hook_cli_ignores_non_markdown_and_invalid_json() -> None:
    non_md = json.dumps(
        {
            "hook_event_name": "PostToolUse",
            "tool_name": "Write",
            "tool_input": {"file_path": str(REPO_ROOT / "flake.nix")},
        }
    )
    assert json.loads(run_hook(non_md).stdout) == {}
    assert json.loads(run_hook("not-json").stdout) == {}
