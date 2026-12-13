#!/usr/bin/env python3
"""Dual-vocabulary PostToolUse reminder hook for Markdown syntax via rumdl.

Supports both Claude Code (`Write`/`Edit` with `tool_input.file_path`) and
Antigravity (`write_file`/`edit_file` with `toolCall.args.Path`). Runs in
non-blocking remind mode on `*.md` files using Python stdlib only (`python3 -I -S`).
"""

from __future__ import annotations

import argparse
from collections.abc import Mapping, Sequence
from dataclasses import dataclass
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys

SUPPORTED_TOOLS: frozenset[str] = frozenset({"Write", "Edit", "write_file", "edit_file"})
HARNESS_ANTIGRAVITY = "antigravity"
HARNESS_CLAUDE_CODE = "claude-code"
DEFAULT_CONFIG_PATH: Path = Path(__file__).resolve().parent.parent / ".rumdl.toml"


@dataclass(frozen=True, slots=True)
class HookRequest:
    """Normalized PostToolUse hook request extracted from harness stdin JSON."""

    harness: str
    tool_name: str | None
    file_path: str | None


def _as_str(value: object) -> str | None:
    return value if isinstance(value, str) and value else None


def _as_mapping(value: object) -> Mapping[str, object]:
    return value if isinstance(value, Mapping) else {}


def parse_request(payload: Mapping[str, object]) -> HookRequest:
    """Parse either an Antigravity or Claude Code PostToolUse JSON payload."""
    is_antigravity = "toolCall" in payload or "hookEventName" in payload
    if is_antigravity:
        tool_call = _as_mapping(payload.get("toolCall"))
        args = _as_mapping(tool_call.get("args"))
        return HookRequest(
            harness=HARNESS_ANTIGRAVITY,
            tool_name=_as_str(tool_call.get("name")),
            file_path=_as_str(args.get("Path")) or _as_str(args.get("file_path")),
        )
    tool_input = _as_mapping(payload.get("tool_input"))
    return HookRequest(
        harness=HARNESS_CLAUDE_CODE,
        tool_name=_as_str(payload.get("tool_name")),
        file_path=_as_str(tool_input.get("file_path")) or _as_str(tool_input.get("Path")),
    )


def should_lint(request: HookRequest) -> bool:
    """Return True when the hook request targets a Markdown file via a supported tool."""
    if request.tool_name is not None and request.tool_name not in SUPPORTED_TOOLS:
        return False
    return request.file_path is not None and request.file_path.lower().endswith(".md")


def format_reminder(file_path: str, diagnostics: str) -> str:
    """Format a non-blocking reminder message from rumdl diagnostics."""
    return f"Markdown syntax reminder (rumdl) for {file_path}:\n{diagnostics.strip()}"


def build_response(harness: str, reminder: str | None) -> dict[str, object]:
    """Build the harness-specific PostToolUse stdout JSON payload."""
    if not reminder:
        return {}
    if harness == HARNESS_ANTIGRAVITY:
        return {"overwriteResult": reminder}
    return {
        "hookSpecificOutput": {
            "hookEventName": "PostToolUse",
            "additionalContext": reminder,
        }
    }


def _resolve_rumdl(explicit: str | None) -> str | None:
    candidate = explicit or os.environ.get("RUMDL_BIN")
    if candidate:
        return candidate
    return shutil.which("rumdl")


def _run_rumdl(file_path: Path, config_path: Path, rumdl_bin: str) -> str | None:
    try:
        completed = subprocess.run(
            [
                rumdl_bin,
                "check",
                "--no-cache",
                "--quiet",
                "--output-format",
                "concise",
                "--config",
                str(config_path),
                str(file_path),
            ],
            capture_output=True,
            text=True,
            encoding="utf-8",
            check=False,
        )
    except OSError:
        return None
    if completed.returncode == 0:
        return None
    output = (completed.stdout or completed.stderr).strip()
    return output or None


def _parse_args(argv: Sequence[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="PostToolUse reminder hook for Markdown syntax via rumdl."
    )
    parser.add_argument(
        "--config",
        type=Path,
        default=DEFAULT_CONFIG_PATH,
        help="Path to the rumdl configuration file.",
    )
    parser.add_argument(
        "--rumdl",
        default=None,
        help="Path to the rumdl executable (defaults to $RUMDL_BIN or PATH lookup).",
    )
    return parser.parse_args(argv)


def _read_stdin_json() -> Mapping[str, object] | None:
    raw = sys.stdin.read().strip()
    if not raw:
        return None
    try:
        parsed = json.loads(raw)
    except json.JSONDecodeError:
        return None
    return parsed if isinstance(parsed, Mapping) else None


def main(argv: Sequence[str] | None = None) -> int:
    """Read a PostToolUse payload from stdin and emit a reminder JSON object on stdout."""
    args = _parse_args(argv)
    payload = _read_stdin_json()
    if payload is None:
        print("{}")
        return 0

    request = parse_request(payload)
    if not should_lint(request) or request.file_path is None:
        print("{}")
        return 0

    target = Path(request.file_path)
    rumdl_bin = _resolve_rumdl(args.rumdl)
    if not target.is_file() or not args.config.is_file() or rumdl_bin is None:
        print("{}")
        return 0

    diagnostics = _run_rumdl(target, args.config, rumdl_bin)
    reminder = format_reminder(request.file_path, diagnostics) if diagnostics else None
    print(json.dumps(build_response(request.harness, reminder)))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
