use html5gum::{Token, Tokenizer};
use pulldown_cmark::{Event, Options, Parser, Tag, TagEnd};

const BRAILLE_BLANK: char = '\u{2800}';
const BRAILLE_BLANK_STR: &str = "\u{2800}";

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum Rule {
    UnspacedTableRows,
    HtmlBreakInTableCell,
    HeadingAfterListMissingSpacer,
    MissingListItemSpacer,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct RuleMetadata {
    pub rule: Rule,
    pub id: &'static str,
    pub guidance: &'static str,
}

pub const RULE_TABLE: &[RuleMetadata] = &[
    RuleMetadata {
        rule: Rule::UnspacedTableRows,
        id: "unspaced-table-rows",
        guidance: "GFM table body rows lack a blank spacer row (`| | ... |` matching the column count).",
    },
    RuleMetadata {
        rule: Rule::HtmlBreakInTableCell,
        id: "html-break-in-table-cell",
        guidance: "Table cell contains raw HTML `<br>` (split across rows, separate with punctuation, or use a nested list).",
    },
    RuleMetadata {
        rule: Rule::HeadingAfterListMissingSpacer,
        id: "heading-after-list-missing-spacer",
        guidance: "Heading directly follows a list without an intervening `---` rule or `⠀` (U+2800) spacer line.",
    },
    RuleMetadata {
        rule: Rule::MissingListItemSpacer,
        id: "missing-list-item-spacer",
        guidance: "Multi-line list item followed by a sibling lacks a trailing indented `⠀` (U+2800) line directly under its text.",
    },
];

impl Rule {
    pub fn metadata(self) -> &'static RuleMetadata {
        RULE_TABLE
            .iter()
            .find(|entry| entry.rule == self)
            .expect("every Rule variant is listed in RULE_TABLE")
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Finding {
    pub rule: Rule,
    pub line: usize,
}

#[derive(Debug, Default)]
struct TableState {
    prev_row_non_blank: bool,
    current_row: Option<RowState>,
    in_cell: bool,
}

#[derive(Debug)]
struct RowState {
    start_offset: usize,
    has_content: bool,
}

#[derive(Debug)]
struct ListState {
    start_offset: usize,
    blockquote_depth: usize,
    prev_item_line_start: Option<usize>,
    current_item_line_start: Option<usize>,
}

struct LineIndex {
    starts: Vec<usize>,
}

impl LineIndex {
    fn new(src: &str) -> Self {
        let starts = std::iter::once(0)
            .chain(src.match_indices('\n').map(|(idx, _)| idx + 1))
            .collect();
        Self { starts }
    }

    fn line_number(&self, offset: usize) -> usize {
        self.starts.partition_point(|&start| start <= offset).max(1)
    }

    fn line_start_offset(&self, offset: usize) -> usize {
        let line_idx = self.line_number(offset) - 1;
        self.starts[line_idx]
    }
}

#[derive(Debug, Default)]
struct LintState {
    container_depth: usize,
    blockquote_depth: usize,
    prev_top_level_unspaced_list: bool,
    table: Option<TableState>,
    list_stack: Vec<ListState>,
    findings: Vec<Finding>,
}

/// Lint a Markdown document for missed Antigravity CLI terminal rendering workarounds.
pub fn lint_markdown(src: &str) -> Vec<Finding> {
    let options =
        Options::ENABLE_TABLES | Options::ENABLE_STRIKETHROUGH | Options::ENABLE_TASKLISTS;
    let line_index = LineIndex::new(src);
    let state = Parser::new_ext(src, options).into_offset_iter().fold(
        LintState::default(),
        |mut state, (event, range)| {
            apply_event(&mut state, src, &line_index, event, range);
            state
        },
    );
    state.findings
}

/// Render a concise non-blocking advisory message from structured findings.
/// Returns `None` when `findings` is empty.
pub fn format_advisory(findings: &[Finding], harness_loaded: bool) -> Option<String> {
    if findings.is_empty() {
        return None;
    }

    let mut lines = vec![
        "Antigravity Markdown rendering issues in your previous reply (apply on your next terminal reply; do not reprint):".to_string(),
    ];

    for meta in RULE_TABLE {
        let rule_lines: Vec<usize> = findings
            .iter()
            .filter(|finding| finding.rule == meta.rule)
            .map(|finding| finding.line)
            .collect();
        if rule_lines.is_empty() {
            continue;
        }
        let loc = format_line_numbers(&rule_lines);
        lines.push(format!("- `{}` ({loc}): {}", meta.id, meta.guidance));
    }

    if !harness_loaded {
        lines.push(
            "Read `markdown-hygiene/harness/antigravity.md` with `read_file` to load the Antigravity CLI rendering rules."
                .to_string(),
        );
    }

    Some(lines.join("\n"))
}

fn format_line_numbers(lines: &[usize]) -> String {
    let mut unique: Vec<usize> = lines.to_vec();
    unique.sort_unstable();
    unique.dedup();
    match unique.as_slice() {
        [single] => format!("line {single}"),
        many => {
            let joined = many
                .iter()
                .map(usize::to_string)
                .collect::<Vec<_>>()
                .join(", ");
            format!("lines {joined}")
        }
    }
}

fn apply_event(
    state: &mut LintState,
    src: &str,
    line_index: &LineIndex,
    event: Event<'_>,
    range: std::ops::Range<usize>,
) {
    match event {
        Event::Start(Tag::List(_)) => {
            if state.container_depth == 0 {
                state.prev_top_level_unspaced_list = false;
            }
            state.list_stack.push(ListState {
                start_offset: range.start,
                blockquote_depth: state.blockquote_depth,
                prev_item_line_start: None,
                current_item_line_start: None,
            });
            state.container_depth += 1;
        }
        Event::End(TagEnd::List(_)) => {
            state.container_depth = state.container_depth.saturating_sub(1);
            if let Some(list) = state.list_stack.pop()
                && state.container_depth == 0
            {
                let list_slice = src.get(list.start_offset..range.end).unwrap_or("");
                state.prev_top_level_unspaced_list = !slice_ends_with_braille_spacer(list_slice);
            }
        }
        Event::Start(Tag::Item) => {
            state.container_depth += 1;
            let item_line_start = line_index.line_start_offset(range.start);
            if let Some(list) = state.list_stack.last_mut() {
                if let Some(prev_start) = list.prev_item_line_start
                    && is_missing_list_item_spacer(
                        src,
                        prev_start,
                        item_line_start,
                        list.blockquote_depth,
                    )
                {
                    state.findings.push(Finding {
                        rule: Rule::MissingListItemSpacer,
                        line: line_index.line_number(prev_start),
                    });
                }
                list.current_item_line_start = Some(item_line_start);
            }
        }
        Event::End(TagEnd::Item) => {
            state.container_depth = state.container_depth.saturating_sub(1);
            if let Some(list) = state.list_stack.last_mut() {
                list.prev_item_line_start = list.current_item_line_start.take();
            }
        }
        Event::Start(Tag::Heading { .. }) => {
            if state.container_depth == 0 {
                if state.prev_top_level_unspaced_list {
                    state.findings.push(Finding {
                        rule: Rule::HeadingAfterListMissingSpacer,
                        line: line_index.line_number(range.start),
                    });
                }
                state.prev_top_level_unspaced_list = false;
            }
        }
        Event::Rule => {
            if state.container_depth == 0 {
                state.prev_top_level_unspaced_list = false;
            }
        }
        Event::Start(Tag::Paragraph)
        | Event::Start(Tag::CodeBlock(_))
        | Event::Start(Tag::HtmlBlock)
        | Event::Start(Tag::MetadataBlock(_)) => {
            if state.container_depth == 0 {
                state.prev_top_level_unspaced_list = false;
            }
        }
        Event::Start(Tag::BlockQuote(_)) => {
            if state.container_depth == 0 {
                state.prev_top_level_unspaced_list = false;
            }
            state.container_depth += 1;
            state.blockquote_depth += 1;
        }
        Event::End(TagEnd::BlockQuote(_)) => {
            state.container_depth = state.container_depth.saturating_sub(1);
            state.blockquote_depth = state.blockquote_depth.saturating_sub(1);
        }
        Event::Start(Tag::FootnoteDefinition(_)) => {
            if state.container_depth == 0 {
                state.prev_top_level_unspaced_list = false;
            }
            state.container_depth += 1;
        }
        Event::End(TagEnd::FootnoteDefinition) => {
            state.container_depth = state.container_depth.saturating_sub(1);
        }
        Event::Start(Tag::Table(_)) => {
            if state.container_depth == 0 {
                state.prev_top_level_unspaced_list = false;
            }
            state.container_depth += 1;
            state.table = Some(TableState::default());
        }
        Event::End(TagEnd::Table) => {
            state.container_depth = state.container_depth.saturating_sub(1);
            state.table = None;
        }
        Event::Start(Tag::TableRow) => {
            if let Some(table) = state.table.as_mut() {
                table.current_row = Some(RowState {
                    start_offset: range.start,
                    has_content: false,
                });
            }
        }
        Event::End(TagEnd::TableRow) => {
            if let Some(table) = state.table.as_mut()
                && let Some(row) = table.current_row.take()
            {
                if row.has_content {
                    if table.prev_row_non_blank {
                        state.findings.push(Finding {
                            rule: Rule::UnspacedTableRows,
                            line: line_index.line_number(row.start_offset),
                        });
                    }
                    table.prev_row_non_blank = true;
                } else {
                    table.prev_row_non_blank = false;
                }
            }
        }
        Event::Start(Tag::TableCell) => {
            if let Some(table) = state.table.as_mut() {
                table.in_cell = true;
            }
        }
        Event::End(TagEnd::TableCell) => {
            if let Some(table) = state.table.as_mut() {
                table.in_cell = false;
            }
        }
        Event::Text(text) => {
            if let Some(table) = state.table.as_mut()
                && table.in_cell
                && !is_blank_table_text(&text)
                && let Some(row) = table.current_row.as_mut()
            {
                row.has_content = true;
            }
        }
        Event::Code(_)
        | Event::TaskListMarker(_)
        | Event::FootnoteReference(_)
        | Event::Start(Tag::Image { .. })
        | Event::Start(Tag::Link { .. }) => {
            if let Some(table) = state.table.as_mut()
                && table.in_cell
                && let Some(row) = table.current_row.as_mut()
            {
                row.has_content = true;
            }
        }
        Event::InlineHtml(html) | Event::Html(html) => {
            if let Some(table) = state.table.as_mut()
                && table.in_cell
            {
                if !html.trim().is_empty()
                    && let Some(row) = table.current_row.as_mut()
                {
                    row.has_content = true;
                }
                let br_count = count_html_br_start_tags(&html);
                for _ in 0..br_count {
                    state.findings.push(Finding {
                        rule: Rule::HtmlBreakInTableCell,
                        line: line_index.line_number(range.start),
                    });
                }
            }
        }
        _ => {}
    }
}

fn is_blank_table_text(text: &str) -> bool {
    text.chars()
        .all(|ch| ch.is_whitespace() || ch == BRAILLE_BLANK)
}

fn count_html_br_start_tags(html: &str) -> usize {
    Tokenizer::new(html)
        .filter_map(Result::ok)
        .filter(|token| matches!(token, Token::StartTag(tag) if tag.name.0.as_slice() == b"br"))
        .count()
}

fn slice_ends_with_braille_spacer(slice: &str) -> bool {
    slice
        .lines()
        .rev()
        .map(|line| line.trim_end_matches('\r'))
        .find(|line| !line.trim().is_empty())
        .is_some_and(|last| last.trim() == BRAILLE_BLANK_STR)
}

fn is_missing_list_item_spacer(
    src: &str,
    prev_line_start: usize,
    next_line_start: usize,
    blockquote_depth: usize,
) -> bool {
    let Some(raw_slice) = src.get(prev_line_start..next_line_start) else {
        return false;
    };
    let trimmed_slice = raw_slice.strip_suffix('\n').unwrap_or(raw_slice);
    let lines: Vec<&str> = trimmed_slice
        .split('\n')
        .map(|line| strip_blockquote_prefixes(line.trim_end_matches('\r'), blockquote_depth))
        .collect();

    let Some(first_line) = lines.first() else {
        return false;
    };

    let content_line_count = lines
        .iter()
        .filter(|line| is_real_content_line(line))
        .count();
    if content_line_count < 2 {
        return false;
    }

    let min_indent = list_item_min_indent(first_line);
    let has_valid_spacer = lines.len() >= 2
        && is_indented_braille_spacer(lines[lines.len() - 1], min_indent)
        && is_real_content_line(lines[lines.len() - 2]);

    !has_valid_spacer
}

fn strip_blockquote_prefixes(mut line: &str, depth: usize) -> &str {
    for _ in 0..depth {
        let trimmed = line.trim_start_matches(' ');
        if let Some(rest) = trimmed.strip_prefix('>') {
            line = rest.strip_prefix(' ').unwrap_or(rest);
        } else {
            break;
        }
    }
    line
}

fn is_real_content_line(line: &str) -> bool {
    let trimmed = line.trim();
    !trimmed.is_empty() && trimmed != BRAILLE_BLANK_STR
}

fn is_indented_braille_spacer(line: &str, min_indent: usize) -> bool {
    let (indent_cols, rest) = split_leading_indent(line);
    indent_cols >= min_indent && rest.trim_end_matches([' ', '\t']) == BRAILLE_BLANK_STR
}

fn split_leading_indent(line: &str) -> (usize, &str) {
    let bytes = line.as_bytes();
    let mut idx = 0;
    let mut cols = 0;
    while idx < bytes.len() {
        match bytes[idx] {
            b' ' => {
                cols += 1;
                idx += 1;
            }
            b'\t' => {
                cols += 4 - (cols % 4);
                idx += 1;
            }
            _ => break,
        }
    }
    (cols, &line[idx..])
}

fn list_item_min_indent(line: &str) -> usize {
    let (col, rest) = split_leading_indent(line);
    let bytes = rest.as_bytes();
    let marker_len = match bytes.first() {
        Some(b'-' | b'*' | b'+') => 1,
        Some(b'0'..=b'9') => {
            let digits = bytes.iter().take_while(|b| b.is_ascii_digit()).count();
            if matches!(bytes.get(digits), Some(b'.' | b')')) {
                digits + 1
            } else {
                0
            }
        }
        _ => 0,
    };
    col + marker_len + 1
}
