use std::fs::File;
use std::io::{self, BufReader, Write};
use std::path::Path;

use agy_markdown_lint::transcript::{
    PostInvocationInput, PostInvocationOutput, evaluate_transcript, full_transcript_sibling,
    transcript_path_from_input,
};

fn main() {
    let output = run_hook().unwrap_or_else(PostInvocationOutput::empty);
    let json = serde_json::to_string(&output).unwrap_or_else(|_| "{}".to_string());
    let mut stdout = io::stdout().lock();
    let _ = writeln!(stdout, "{json}");
}

fn run_hook() -> Option<PostInvocationOutput> {
    let input: PostInvocationInput = serde_json::from_reader(io::stdin().lock()).ok()?;
    let path = transcript_path_from_input(&input)?;
    let file = open_transcript(Path::new(path))?;
    Some(evaluate_transcript(BufReader::new(file)))
}

fn open_transcript(path: &Path) -> Option<File> {
    if let Some(full_path) = full_transcript_sibling(path)
        && let Ok(file) = File::open(full_path)
    {
        return Some(file);
    }
    File::open(path).ok()
}
