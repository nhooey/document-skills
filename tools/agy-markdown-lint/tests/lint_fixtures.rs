use std::fs;
use std::path::{Path, PathBuf};

use agy_markdown_lint::lint::{Finding, Rule, lint_markdown};

fn fixtures_dir() -> PathBuf {
    Path::new(env!("CARGO_MANIFEST_DIR")).join("../../tests/fixtures/agy-markdown-lint")
}

fn read_fixture(rel: &str) -> String {
    let path = fixtures_dir().join(rel);
    fs::read_to_string(&path)
        .unwrap_or_else(|err| panic!("failed to read fixture {}: {err}", path.display()))
}

fn list_markdown_fixtures(subdir: &str) -> Vec<PathBuf> {
    let dir = fixtures_dir().join(subdir);
    let mut files: Vec<PathBuf> = fs::read_dir(&dir)
        .unwrap_or_else(|err| panic!("failed to list fixture dir {}: {err}", dir.display()))
        .map(|entry| entry.expect("dir entry").path())
        .filter(|path| path.extension().and_then(|ext| ext.to_str()) == Some("md"))
        .collect();
    files.sort();
    assert!(
        !files.is_empty(),
        "expected at least one .md fixture under {}",
        dir.display()
    );
    files
}

#[test]
fn clean_fixtures_produce_zero_findings() {
    for path in list_markdown_fixtures("clean") {
        let src = fs::read_to_string(&path)
            .unwrap_or_else(|err| panic!("failed to read {}: {err}", path.display()));
        let findings = lint_markdown(&src);
        assert_eq!(
            findings,
            Vec::new(),
            "clean fixture {} produced unexpected findings",
            path.display()
        );
    }
}

#[test]
fn code_fence_and_inline_code_fixtures_produce_zero_findings() {
    for path in list_markdown_fixtures("code-fences") {
        let src = fs::read_to_string(&path)
            .unwrap_or_else(|err| panic!("failed to read {}: {err}", path.display()));
        let findings = lint_markdown(&src);
        assert_eq!(
            findings,
            Vec::new(),
            "code-fence fixture {} produced unexpected findings",
            path.display()
        );
    }
}

#[test]
fn violation_unspaced_table_rows() {
    let findings = lint_markdown(&read_fixture("violations/unspaced-table-rows.md"));
    assert_eq!(
        findings,
        vec![
            Finding {
                rule: Rule::UnspacedTableRows,
                line: 4,
            },
            Finding {
                rule: Rule::UnspacedTableRows,
                line: 5,
            },
        ]
    );
}

#[test]
fn violation_html_br_in_table_cell() {
    let findings = lint_markdown(&read_fixture("violations/html-br-in-table-cell.md"));
    assert_eq!(
        findings,
        vec![
            Finding {
                rule: Rule::HtmlBreakInTableCell,
                line: 1,
            },
            Finding {
                rule: Rule::HtmlBreakInTableCell,
                line: 3,
            },
            Finding {
                rule: Rule::HtmlBreakInTableCell,
                line: 5,
            },
            Finding {
                rule: Rule::HtmlBreakInTableCell,
                line: 5,
            },
            Finding {
                rule: Rule::HtmlBreakInTableCell,
                line: 5,
            },
        ]
    );
}

#[test]
fn violation_heading_after_list() {
    let findings = lint_markdown(&read_fixture("violations/heading-after-list.md"));
    assert_eq!(
        findings,
        vec![
            Finding {
                rule: Rule::HeadingAfterListMissingSpacer,
                line: 4,
            },
            Finding {
                rule: Rule::HeadingAfterListMissingSpacer,
                line: 9,
            },
        ]
    );
}

#[test]
fn violation_multiline_list_missing_spacer() {
    let findings = lint_markdown(&read_fixture("violations/multiline-list-missing-spacer.md"));
    assert_eq!(
        findings,
        vec![
            Finding {
                rule: Rule::MissingListItemSpacer,
                line: 1,
            },
            Finding {
                rule: Rule::MissingListItemSpacer,
                line: 3,
            },
        ]
    );
}

#[test]
fn violation_multiline_list_bad_spacer() {
    let findings = lint_markdown(&read_fixture("violations/multiline-list-bad-spacer.md"));
    assert_eq!(
        findings,
        vec![
            Finding {
                rule: Rule::MissingListItemSpacer,
                line: 1,
            },
            Finding {
                rule: Rule::MissingListItemSpacer,
                line: 4,
            },
            Finding {
                rule: Rule::MissingListItemSpacer,
                line: 8,
            },
        ]
    );
}

#[test]
fn violation_all_four_rules_combined() {
    let findings = lint_markdown(&read_fixture("violations/all-four-rules.md"));
    assert_eq!(
        findings,
        vec![
            Finding {
                rule: Rule::HtmlBreakInTableCell,
                line: 3,
            },
            Finding {
                rule: Rule::UnspacedTableRows,
                line: 4,
            },
            Finding {
                rule: Rule::MissingListItemSpacer,
                line: 6,
            },
            Finding {
                rule: Rule::HeadingAfterListMissingSpacer,
                line: 10,
            },
        ]
    );
}
