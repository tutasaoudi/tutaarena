//! The MGZ Guard core, executed as a Mathlog program.
//!
//! `apps/mgzip_core.mlog` holds the pure logic of the Android app. This test
//! pins its output so a change in the interpreter, the type checker or the
//! module itself cannot silently alter what the app does.

use mathlog::{load_program, run_program};

const EXPECTED: &str = "\
.._secret_report.pdf
file
file
report (2).pdf
README (3)
0 B
1023 B
1.5 KB
1.0 MB
4.9 GB
0
1
2
3
4
good
true
false
3
2
3
5
";

#[test]
fn mgzip_core_demo_output_is_stable() {
    let program = load_program("apps/mgzip_core.mlog").expect("apps/mgzip_core.mlog must load");
    let result = run_program(&program).expect("apps/mgzip_core.mlog must run");
    assert_eq!(
        result.output, EXPECTED,
        "the MGZ core behaviour changed; either fix the regression or update the module + this fixture"
    );
}

#[test]
fn mgzip_core_agrees_with_the_kotlin_reference_rules() {
    // Independent Rust transcription of the Kotlin helpers in
    // android/.../core/MgzPacker.kt (sanitize/unique) — a second opinion on the
    // names the Mathlog module produces.
    fn sanitize(raw: &str) -> String {
        let cleaned: String = raw
            .chars()
            .map(|ch| if ch == '/' || ch == '\\' { '_' } else { ch })
            .collect();
        let trimmed = cleaned.trim_matches(' ');
        if trimmed.is_empty() || trimmed == "." || trimmed == ".." {
            "file".to_string()
        } else {
            trimmed.to_string()
        }
    }

    assert_eq!(sanitize("../secret/report.pdf"), ".._secret_report.pdf");
    assert_eq!(sanitize("   "), "file");
    assert_eq!(sanitize(".."), "file");
    assert_eq!(sanitize(" report .txt "), "report .txt");

    let program = load_program("apps/mgzip_core.mlog").unwrap();
    let result = run_program(&program).unwrap();
    let first_lines: Vec<&str> = result.output.lines().take(3).collect();
    assert_eq!(
        first_lines,
        vec![".._secret_report.pdf", "file", "file"],
        "Mathlog and the Kotlin rule must agree"
    );
}
