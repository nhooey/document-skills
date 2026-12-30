use std::fs;
use std::io::Write;
use std::path::{Path, PathBuf};
use std::process::{Command, Stdio};

use serde_json::{Value, json};

fn transcripts_dir() -> PathBuf {
    Path::new(env!("CARGO_MANIFEST_DIR")).join("../../tests/fixtures/agy-markdown-lint/transcripts")
}

fn bin_path() -> &'static str {
    env!("CARGO_BIN_EXE_agy-markdown-lint")
}

fn run_cli_raw(stdin_bytes: &[u8]) -> (i32, Value) {
    let mut child = Command::new(bin_path())
        .stdin(Stdio::piped())
        .stdout(Stdio::piped())
        .stderr(Stdio::piped())
        .spawn()
        .expect("spawn agy-markdown-lint");

    child
        .stdin
        .as_mut()
        .expect("stdin pipe")
        .write_all(stdin_bytes)
        .expect("write stdin");

    let output = child.wait_with_output().expect("wait for child");
    assert!(
        output.stderr.is_empty(),
        "unexpected stderr: {}",
        String::from_utf8_lossy(&output.stderr)
    );
    let code = output.status.code().expect("exit code");
    let stdout = String::from_utf8(output.stdout).expect("utf-8 stdout");
    let parsed: Value = serde_json::from_str(stdout.trim())
        .unwrap_or_else(|err| panic!("invalid JSON stdout ({stdout:?}): {err}"));
    (code, parsed)
}

fn run_with_template(template_file: &str, transcript_file: &str) -> (i32, Value) {
    let template_path = transcripts_dir().join(template_file);
    let transcript_path = transcripts_dir().join(transcript_file);
    let raw_template = fs::read_to_string(&template_path).expect("read stdin template");
    let mut payload: Value = serde_json::from_str(&raw_template).expect("parse stdin template");
    payload["transcriptPath"] = Value::String(transcript_path.to_string_lossy().into_owned());
    let serialized = serde_json::to_vec(&payload).expect("serialize stdin payload");
    run_cli_raw(&serialized)
}

fn extract_system_message(output: &Value) -> &str {
    assert!(
        output.get("terminationBehavior").is_none(),
        "PostInvocation hook must omit terminationBehavior, got: {output}"
    );
    let obj = output.as_object().expect("output object");
    assert_eq!(
        obj.keys().collect::<Vec<_>>(),
        vec!["injectSteps"],
        "strict protojson output must only contain injectSteps: {output}"
    );
    let steps = output["injectSteps"].as_array().expect("injectSteps array");
    assert_eq!(steps.len(), 1, "expected exactly one injected step");
    steps[0]["systemMessage"]["systemMessage"]
        .as_str()
        .expect("nested systemMessage.systemMessage string")
}

#[test]
fn clean_reply_returns_empty_json() {
    let (code, output) = run_with_template("post-invocation-stdin.json", "clean-reply.jsonl");
    assert_eq!(code, 0);
    assert_eq!(output, json!({}));
}

#[test]
fn violation_without_harness_read_injects_nudge_and_load_instruction() {
    let (code, output) =
        run_with_template("post-invocation-stdin.json", "violation-no-harness.jsonl");
    assert_eq!(code, 0);
    let message = extract_system_message(&output);
    assert!(
        message.contains("unspaced-table-rows"),
        "message: {message}"
    );
    assert!(
        message.contains("html-break-in-table-cell"),
        "message: {message}"
    );
    assert!(
        message.contains("markdown-hygiene/harness/antigravity.md"),
        "expected reload instruction when harness file was not read: {message}"
    );
}

#[test]
fn violation_with_harness_read_omits_load_instruction() {
    for transcript in [
        "violation-harness-loaded.jsonl",
        "violation-harness-loaded-plain-path.jsonl",
    ] {
        let (code, output) = run_with_template("post-invocation-stdin.json", transcript);
        assert_eq!(code, 0);
        let message = extract_system_message(&output);
        assert!(
            message.contains("unspaced-table-rows"),
            "{transcript}: {message}"
        );
        assert!(
            !message.contains("markdown-hygiene/harness/antigravity.md"),
            "{transcript}: should omit load instruction once harness file was read: {message}"
        );
    }
}

#[test]
fn violation_after_checkpoint_appends_load_instruction_again() {
    let (code, output) = run_with_template(
        "post-invocation-stdin.json",
        "violation-after-checkpoint.jsonl",
    );
    assert_eq!(code, 0);
    let message = extract_system_message(&output);
    assert!(
        message.contains("heading-after-list-missing-spacer"),
        "message: {message}"
    );
    assert!(
        message.contains("markdown-hygiene/harness/antigravity.md"),
        "expected reload instruction after CHECKPOINT eviction: {message}"
    );
}

#[test]
fn violation_reloaded_after_checkpoint_omits_load_instruction() {
    let (code, output) = run_with_template(
        "post-invocation-stdin.json",
        "violation-reloaded-after-checkpoint.jsonl",
    );
    assert_eq!(code, 0);
    let message = extract_system_message(&output);
    assert!(
        message.contains("heading-after-list-missing-spacer"),
        "message: {message}"
    );
    assert!(
        !message.contains("markdown-hygiene/harness/antigravity.md"),
        "should omit reload instruction once re-read after CHECKPOINT: {message}"
    );
}

#[test]
fn violation_after_reading_unrelated_markdown_hygiene_files_still_prompts_antigravity_md() {
    let (code, output) = run_with_template(
        "post-invocation-stdin.json",
        "violation-other-files-read.jsonl",
    );
    assert_eq!(code, 0);
    let message = extract_system_message(&output);
    assert!(
        message.contains("unspaced-table-rows"),
        "message: {message}"
    );
    assert!(
        message.contains("markdown-hygiene/harness/antigravity.md"),
        "reading SKILL.md or claude-code.md must not suppress antigravity.md load instruction: {message}"
    );
}

#[test]
fn non_reply_and_corrupt_transcripts_fail_open_with_empty_json() {
    for transcript in [
        "tool-only-planner-response.jsonl",
        "final-step-not-planner.jsonl",
        "whitespace-only-content.jsonl",
        "corrupt-trailing-line.jsonl",
        "truncated-content.jsonl",
    ] {
        let (code, output) = run_with_template("post-invocation-stdin.json", transcript);
        assert_eq!(code, 0, "{transcript}");
        assert_eq!(output, json!({}), "{transcript}");
    }
}

#[test]
fn compact_transcript_path_prefers_sibling_full_transcript() {
    let (code, output) = run_with_template(
        "post-invocation-stdin.json",
        "sibling-preference/transcript.jsonl",
    );
    assert_eq!(code, 0);
    let message = extract_system_message(&output);
    assert!(
        message.contains("unspaced-table-rows"),
        "expected full sibling transcript to be linted: {message}"
    );
}

#[test]
fn missing_transcript_wrong_event_and_invalid_stdin_fail_open() {
    let missing_stdin = fs::read(transcripts_dir().join("post-invocation-missing-transcript.json"))
        .expect("read missing-transcript fixture");
    let (code, output) = run_cli_raw(&missing_stdin);
    assert_eq!(code, 0);
    assert_eq!(output, json!({}));

    let (code, output) = run_with_template(
        "post-invocation-wrong-event.json",
        "violation-no-harness.jsonl",
    );
    assert_eq!(code, 0);
    assert_eq!(output, json!({}));

    let invalid_stdin =
        fs::read(transcripts_dir().join("invalid-stdin.txt")).expect("read invalid-stdin fixture");
    let (code, output) = run_cli_raw(&invalid_stdin);
    assert_eq!(code, 0);
    assert_eq!(output, json!({}));
}
