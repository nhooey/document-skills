use std::io::BufRead;
use std::path::{Path, PathBuf};

use serde::{Deserialize, Serialize};
use serde_json::Value;

use crate::lint::{format_advisory, lint_markdown};

const ANTIGRAVITY_HARNESS_SUFFIX: &str = "markdown-hygiene/harness/antigravity.md";
const POST_INVOCATION_EVENT: &str = "PostInvocation";
const PLANNER_RESPONSE_TYPE: &str = "PLANNER_RESPONSE";
const CHECKPOINT_TYPE: &str = "CHECKPOINT";
const READ_FILE_TOOL: &str = "read_file";
const COMPACT_TRANSCRIPT_FILE: &str = "transcript.jsonl";
const FULL_TRANSCRIPT_FILE: &str = "transcript_full.jsonl";
const CONTENT_FIELD: &str = "content";

#[derive(Debug, Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PostInvocationInput {
    pub hook_event_name: Option<String>,
    pub transcript_path: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct PostInvocationOutput {
    #[serde(skip_serializing_if = "Vec::is_empty")]
    pub inject_steps: Vec<InjectStep>,
}

impl PostInvocationOutput {
    pub fn empty() -> Self {
        Self {
            inject_steps: Vec::new(),
        }
    }

    pub fn advisory(message: String) -> Self {
        Self {
            inject_steps: vec![InjectStep {
                system_message: SystemMessageBody {
                    system_message: message,
                },
            }],
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct InjectStep {
    pub system_message: SystemMessageBody,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct SystemMessageBody {
    pub system_message: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum TranscriptInspection {
    Skip,
    Reply {
        content: String,
        harness_loaded: bool,
    },
}

#[derive(Debug, Deserialize)]
struct TranscriptStep {
    #[serde(rename = "type")]
    step_type: Option<String>,
    content: Option<String>,
    #[serde(default)]
    truncated_fields: Vec<String>,
    #[serde(default)]
    tool_calls: Vec<ToolCallEntry>,
}

#[derive(Debug, Deserialize)]
struct ToolCallEntry {
    name: Option<String>,
    args: Option<Value>,
}

#[derive(Debug)]
struct LastStep {
    step_type: Option<String>,
    content: Option<String>,
    content_truncated: bool,
}

/// Return the sibling `transcript_full.jsonl` path when `path` targets `transcript.jsonl`.
pub fn full_transcript_sibling(path: &Path) -> Option<PathBuf> {
    (path.file_name().and_then(|name| name.to_str()) == Some(COMPACT_TRANSCRIPT_FILE))
        .then(|| path.with_file_name(FULL_TRANSCRIPT_FILE))
}

/// Extract the transcript path from a `PostInvocation` stdin payload if it should be inspected.
pub fn transcript_path_from_input(input: &PostInvocationInput) -> Option<&str> {
    if let Some(event) = input.hook_event_name.as_deref()
        && event != POST_INVOCATION_EVENT
    {
        return None;
    }
    input
        .transcript_path
        .as_deref()
        .map(str::trim)
        .filter(|path| !path.is_empty())
}

/// Stream a JSONL transcript and return the final `PLANNER_RESPONSE` text plus whether
/// `markdown-hygiene/harness/antigravity.md` was read via `read_file` since the latest `CHECKPOINT`.
pub fn inspect_transcript<R: BufRead>(mut reader: R) -> TranscriptInspection {
    let mut line = String::new();
    let mut harness_loaded = false;
    let mut last_step: Option<LastStep> = None;

    loop {
        line.clear();
        match reader.read_line(&mut line) {
            Ok(0) => break,
            Ok(_) => {}
            Err(_) => return TranscriptInspection::Skip,
        }

        let trimmed = line.trim();
        if trimmed.is_empty() {
            continue;
        }

        match serde_json::from_str::<TranscriptStep>(trimmed) {
            Ok(step) => {
                if step.step_type.as_deref() == Some(CHECKPOINT_TYPE) {
                    harness_loaded = false;
                }
                if step.tool_calls.iter().any(reads_antigravity_harness) {
                    harness_loaded = true;
                }
                let content_truncated = step
                    .truncated_fields
                    .iter()
                    .any(|field| field == CONTENT_FIELD);
                last_step = Some(LastStep {
                    step_type: step.step_type,
                    content: step.content,
                    content_truncated,
                });
            }
            Err(_) => {
                // Fail open if the final line is corrupt or partially written.
                last_step = None;
            }
        }
    }

    match last_step {
        Some(LastStep {
            step_type: Some(step_type),
            content: Some(content),
            content_truncated: false,
        }) if step_type == PLANNER_RESPONSE_TYPE && !content.trim().is_empty() => {
            TranscriptInspection::Reply {
                content,
                harness_loaded,
            }
        }
        _ => TranscriptInspection::Skip,
    }
}

/// Pure evaluation from a streamed transcript to the `PostInvocation` JSON response.
pub fn evaluate_transcript<R: BufRead>(reader: R) -> PostInvocationOutput {
    match inspect_transcript(reader) {
        TranscriptInspection::Skip => PostInvocationOutput::empty(),
        TranscriptInspection::Reply {
            content,
            harness_loaded,
        } => {
            let findings = lint_markdown(&content);
            match format_advisory(&findings, harness_loaded) {
                Some(message) => PostInvocationOutput::advisory(message),
                None => PostInvocationOutput::empty(),
            }
        }
    }
}

fn reads_antigravity_harness(call: &ToolCallEntry) -> bool {
    if call.name.as_deref() != Some(READ_FILE_TOOL) {
        return false;
    }
    let Some(args) = call.args.as_ref().and_then(Value::as_object) else {
        return false;
    };
    let Some(raw_path) = args
        .get("Path")
        .or_else(|| args.get("path"))
        .and_then(Value::as_str)
    else {
        return false;
    };
    let decoded = unwrap_json_string(raw_path);
    is_antigravity_harness_path(&decoded)
}

fn unwrap_json_string(raw: &str) -> String {
    serde_json::from_str::<String>(raw).unwrap_or_else(|_| raw.to_string())
}

fn is_antigravity_harness_path(path: &str) -> bool {
    let trimmed = path.trim();
    trimmed == ANTIGRAVITY_HARNESS_SUFFIX
        || trimmed
            .strip_suffix(ANTIGRAVITY_HARNESS_SUFFIX)
            .is_some_and(|prefix| prefix.ends_with('/') || prefix.ends_with('\\'))
}
