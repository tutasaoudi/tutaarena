pub mod a1;
pub mod foundation;
pub mod ast;
pub mod error;
pub mod interpreter;
pub mod lexer;
pub mod mir;
pub mod mir_backend;
pub mod parser;
pub mod semantic;
pub mod span;
pub mod type_checker;
pub mod value;

pub use error::{MathlogError, Result};
pub use interpreter::Interpreter;
pub use parser::{parse, parse_expression_source};
pub use semantic::SemanticInfo;
pub use type_checker::{TypeInfo, ValueType};
pub use value::Value;

use ast::{Program, Stmt};
use std::collections::HashSet;
use std::fs;
use std::path::{Path, PathBuf};

/// Load a Mathlog file and recursively expand top-level `use "path";` imports.
/// Relative paths are resolved against the importing file's directory, and
/// already-loaded files are skipped to prevent duplicate definitions/cycles.
pub fn load_program(path: impl AsRef<Path>) -> Result<Program> {
    let mut visited = HashSet::new();
    load_program_inner(path.as_ref(), &mut visited)
}

fn load_program_inner(path: &Path, visited: &mut HashSet<PathBuf>) -> Result<Program> {
    let canonical = fs::canonicalize(path).map_err(|error| {
        MathlogError::new(format!("cannot read '{}': {error}", path.display()))
    })?;
    let source = fs::read_to_string(&canonical).map_err(|error| {
        MathlogError::new(format!("cannot read '{}': {error}", path.display()))
    })?;
    visited.insert(canonical.clone());
    let program = parse(&source)?;
    let base_dir = canonical.parent().unwrap_or_else(|| Path::new("."));
    let mut statements = Vec::new();
    for statement in program.statements {
        match statement {
            Stmt::Use { path: import_path, span } => {
                let target = base_dir.join(&import_path);
                let target_canonical = fs::canonicalize(&target).map_err(|error| {
                    MathlogError::at(
                        format!("cannot resolve use '{import_path}': {error}"),
                        span,
                    )
                })?;
                if visited.contains(&target_canonical) {
                    continue;
                }
                let imported = load_program_inner(&target_canonical, visited)?;
                statements.extend(imported.statements);
            }
            other => statements.push(other),
        }
    }
    Ok(Program {
        module: program.module,
        statements,
        span: program.span,
    })
}

#[derive(Clone, Debug)]
pub struct Analysis {
    pub semantic: SemanticInfo,
    pub types: TypeInfo,
    pub mir: mir::MirModule,
}

/// Run the complete bootstrap front end through MIR lowering.
pub fn analyze_program(program: &Program) -> Result<Analysis> {
    let semantic = semantic::analyze(program)?;
    let types = type_checker::check(program, &semantic)?;
    let mir = mir::lower(program, &types)?;
    Ok(Analysis {
        semantic,
        types,
        mir,
    })
}

#[derive(Clone, Debug, PartialEq)]
pub struct RunResult {
    pub value: Value,
    pub output: String,
}

/// Parse and execute a complete Mathlog source file.
pub fn run_source(source: &str) -> Result<RunResult> {
    let program = parse(source)?;
    run_program(&program)
}

/// Execute an already parsed program with a fresh interpreter.
pub fn run_program(program: &Program) -> Result<RunResult> {
    // Keep execution behind the same semantic and type-checking front end as
    // `mlc check`; the interpreter remains the bootstrap execution backend.
    let _analysis = analyze_program(program)?;
    // The tree-walking interpreter recurses on the host stack; run it on a
    // thread with a generous stack so that deep (but bounded, see
    // `interpreter::MAX_CALL_DEPTH`) recursion is reported as a Mathlog error
    // instead of overflowing the native stack.
    let program = program.clone();
    #[cfg(target_arch = "wasm32")]
    {
        // pas de threads sur wasm32 : exécution directe
        let mut interpreter = Interpreter::new();
        let value = interpreter.execute_program(&program)?;
        return Ok(RunResult {
            value,
            output: interpreter.take_output(),
        });
    }
    #[cfg(not(target_arch = "wasm32"))]
    {
        let handle = std::thread::Builder::new()
            .name("mathlog-interpreter".into())
            .stack_size(INTERPRETER_STACK_BYTES)
            .spawn(move || -> Result<RunResult> {
                let mut interpreter = Interpreter::new();
                let value = interpreter.execute_program(&program)?;
                Ok(RunResult {
                    value,
                    output: interpreter.take_output(),
                })
            })
            .map_err(|e| MathlogError::new(format!("cannot start interpreter thread: {e}")))?;
        return handle
            .join()
            .map_err(|_| MathlogError::new("interpreter thread panicked"))?;
    }
}

/// Stack reserved for the interpreter thread (virtual memory; only touched
/// pages are committed). Ignoré sur wasm32 (pas de thread).
#[cfg(not(target_arch = "wasm32"))]
const INTERPRETER_STACK_BYTES: usize = 512 * 1024 * 1024;

/// Render the MIR of a source file (front end only, no execution).
pub fn mir_of_source(source: &str) -> Result<String> {
    let program = parse(source)?;
    let analysis = analyze_program(&program)?;
    Ok(analysis.mir.render())
}

/// Evaluate one REPL input while preserving definitions in `interpreter`.
/// A trailing semicolon is added for expression/let shorthand when needed.
pub fn eval_repl_line(interpreter: &mut Interpreter, source: &str) -> Result<Value> {
    let trimmed = source.trim();
    if trimmed.is_empty() {
        return Ok(Value::Nil);
    }
    let mut input = source.to_string();
    if !trimmed.ends_with(';') && !trimmed.ends_with('}') {
        input.push(';');
    }
    let program = parse(&input)?;
    interpreter.execute_repl(&program)
}

/// Render a diagnostic with line and column information for CLI users.
pub fn format_diagnostic(source: &str, error: &MathlogError) -> String {
    let Some(span) = error.span else {
        return error.to_string();
    };
    let start = span.start.min(source.len());
    let line_start = source[..start].rfind('\n').map_or(0, |index| index + 1);
    let line_end = source[start..]
        .find('\n')
        .map_or(source.len(), |index| start + index);
    let line = source[..start].bytes().filter(|byte| *byte == b'\n').count() + 1;
    let column = source[line_start..start].chars().count() + 1;
    let source_line = &source[line_start..line_end];
    let line_label = format!("{:>width$}", line, width = line.to_string().len());
    let blank_gutter = " ".repeat(line_label.len());
    let caret_padding = " ".repeat(column.saturating_sub(1));
    format!(
        "error: {}\n  --> {}:{}\n{} |\n{} | {}\n{} | {}^",
        error.message,
        line,
        column,
        blank_gutter,
        line_label,
        source_line,
        blank_gutter,
        caret_padding
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn runs_a_complete_program() {
        let result = run_source(
            "fn main() -> i32 { let x: f64 = 25.5; let y: f64 = 10.5; print(x * y); return 0; }",
        )
        .unwrap();
        assert_eq!(result.output, "267.75\n");
        assert_eq!(result.value, Value::I32(0));
    }

    #[test]
    fn for_loop_runs_with_break_continue_and_nested() {
        let result = run_source(
            "fn main() -> i32 { let mut s: i32 = 0; for i in 0..5 { s = s + i; } print(s); \
             let mut t: i32 = 0; for j in 1..=5 { t = t + j; } print(t); \
             let mut e: i32 = 0; for k in 0..10 { if k % 2 == 1 { continue; } if k == 8 { break; } e = e + k; } print(e); \
             return 0; }",
        )
        .unwrap();
        assert_eq!(result.output, "10\n15\n12\n");
        assert_eq!(result.value, Value::I32(0));
    }

    #[test]
    fn for_loop_variable_is_immutable() {
        let program = parse(
            "fn main() -> i32 { for i in 0..3 { i = 99; } return 0; }",
        )
        .unwrap();
        assert!(analyze_program(&program).is_err());
        assert!(run_source("fn main() -> i32 { for i in 0..3 { i = 99; } return 0; }").is_err());
    }

    #[test]
    fn compound_assignment_works() {
        let result = run_source(
            "fn main() -> i32 { let mut x: i32 = 1; x += 2; x *= 3; x -= 4; x /= 2; x %= 3; print(x); return 0; }",
        )
        .unwrap();
        assert_eq!(result.output, "2\n");
        assert_eq!(result.value, Value::I32(0));
    }

    #[test]
    fn foreach_over_array_works() {
        let result = run_source(
            "fn main() -> i32 { let fruits = [\"a\", \"b\", \"c\"]; let mut n: i32 = 0; foreach f in fruits { n = n + 1; } print(n); \
             let mut evens: i32 = 0; foreach v in [1, 2, 3, 4, 5, 6] { if v % 2 == 1 { continue; } if v == 6 { break; } evens = evens + v; } print(evens); \
             let mut acc: i32 = 0; foreach x in [1, 2, 3, 4] { acc += x; } print(acc); return 0; }",
        )
        .unwrap();
        assert_eq!(result.output, "3\n6\n10\n");
        assert_eq!(result.value, Value::I32(0));
    }

    #[test]
    fn repl_preserves_bindings() {
        let mut interpreter = Interpreter::new();
        eval_repl_line(&mut interpreter, "let mut x = 2").unwrap();
        let value = eval_repl_line(&mut interpreter, "x = x + 3").unwrap();
        assert_eq!(value, Value::I32(5));
        assert_eq!(eval_repl_line(&mut interpreter, "x").unwrap(), Value::I32(5));
    }

    #[test]
    fn front_end_rejects_errors_before_execution() {
        let program = parse("let x: i32 = 1.0;").unwrap();
        assert!(analyze_program(&program).is_err());
        assert!(run_source("let x: i32 = 1.0;").is_err());
    }

    #[test]
    fn diagnostic_contains_line_and_column() {
        let source = "let x = ;\n";
        let error = parse(source).unwrap_err();
        let rendered = format_diagnostic(source, &error);
        assert!(rendered.contains("--> 1:9"), "{rendered}");
    }

    #[test]
    fn math_builtins_work() {
        let result = run_source(
            "fn main() -> i32 { \
                print(sin(0.0)); \
                print(cos(0.0)); \
                print(sqrt(16.0)); \
                print(pi()); \
                print(floor(3.7)); \
                print(ceil(3.2)); \
                print(round(3.5)); \
                print(abs(-4.0)); \
                print(format_hm(372.5)); \
                print(format_hm(-10.0)); \
                return 0; \
            }",
        )
        .unwrap();
        assert_eq!(
            result.output,
            "0\n1\n4\n3.141592653589793\n3\n4\n4\n4\n06:12\n23:50\n"
        );
        assert_eq!(result.value, Value::I32(0));
    }

    #[test]
    fn math_builtins_reject_wrong_arguments() {
        assert!(run_source("sin();").is_err());
        assert!(run_source("sin(1, 2);").is_err());
        assert!(run_source("floor(\"x\");").is_err());
        assert!(run_source("pi(1);").is_err());
        assert!(run_source("format_hm();").is_err());
    }

    #[test]
    fn adhan_matches_reference_times() {
        // Cairo, 2026-12-28, tz +2, MWL angles (Fajr 18, Isha 17), Asr standard.
        let source = include_str!("../examples/adhan.mlog");
        let result = run_source(source).unwrap();
        assert_eq!(
            result.output,
            "Fajr: 05:24\nDhuhr: 11:57\nAsr: 14:44\nMaghrib: 17:02\nIsha: 18:23\n"
        );
    }

    #[test]
    fn array_element_assignment_works() {
        let result = run_source(
            "fn main() -> i32 { let mut a = [10, 20, 30]; a[1] = 99; print(a[0]); print(a[1]); print(a[2]); return 0; }",
        )
        .unwrap();
        assert_eq!(result.output, "10\n99\n30\n");
        assert_eq!(result.value, Value::I32(0));
    }

    #[test]
    fn array_element_assignment_errors() {
        assert!(run_source("fn main() -> i32 { let a = [1, 2, 3]; a[0] = 9; return 0; }").is_err()); // immutable
        assert!(run_source("fn main() -> i32 { let mut a = [1, 2, 3]; a[5] = 9; return 0; }").is_err()); // out of bounds (runtime)
        assert!(run_source("fn main() -> i32 { let mut a = [1, 2, 3]; a[\"x\"] = 9; return 0; }").is_err()); // non-int index (type)
        assert!(run_source("fn main() -> i32 { let mut a = [1, 2, 3]; a[0] = 1.5; return 0; }").is_err()); // type mismatch
    }

    #[test]
    fn structs_and_enums_through_full_pipeline() {
        let source = r#"
            struct Point { x: i32, y: i32 }
            enum Color { Red, Green }
            enum Shape { Circle(f64), Square(i32) }
            fn scale(p: Point, k: i32) -> Point {
                let mut q = Point { x: p.x * k, y: p.y * k };
                q.x = q.x + 1;
                return q;
            }
            fn classify(c: Color) -> i32 {
                if c == Color.Red { return 1; }
                return 2;
            }
            fn main() -> i32 {
                let p = Point { x: 2, y: 3 };
                let q = scale(p, 10);
                let c = Color.Green;
                let s = Shape.Square(7);
                print(q.x);
                print(q.y);
                print(classify(c));
                print(s == Shape.Square(7));
                return 0;
            }
        "#;
        let result = run_source(source).unwrap();
        assert_eq!(result.value, Value::I32(0));
        assert_eq!(result.output, "21\n30\n2\ntrue\n");
    }

    #[test]
    fn rejects_struct_and_enum_type_errors() {
        // unknown field on a struct value
        assert!(run_source("struct P { x: i32 } fn main() -> i32 { let p = P { x: 1 }; return p.y; }").is_err());
        // enum variant arity mismatch
        assert!(run_source("enum E { A(i32) } fn main() -> i32 { let e = E.A(1, 2); return 0; }").is_err());
        // assigning to an immutable variable's field
        assert!(run_source("struct P { x: i32 } fn main() -> i32 { let p = P { x: 1 }; p.x = 2; return 0; }").is_err());
        // extra field in a struct literal
        assert!(run_source("struct P { x: i32 } fn main() -> i32 { let p = P { x: 1, y: 2 }; return 0; }").is_err());
        // missing field in a struct literal
        assert!(run_source("struct P { x: i32 } fn main() -> i32 { let p = P {}; return 0; }").is_err());
        // unknown type name in a declaration
        assert!(run_source("struct P { x: Nope } fn main() -> i32 { let p = P { x: 1 }; return 0; }").is_err());
    }

    #[test]
    fn string_builtins_work() {
        let source = r#"
            fn main() -> i32 {
                let s = "Mathlog";
                print(char_at(s, 0));
                print(str_slice(s, 0, 4));
                print(str_contains(s, "log"));
                print(str_contains(s, "xyz"));
                return 0;
            }
        "#;
        let result = run_source(source).unwrap();
        assert_eq!(result.value, Value::I32(0));
        assert_eq!(result.output, "M\nMath\ntrue\nfalse\n");
    }

    #[test]
    fn rejects_invalid_string_builtin_calls() {
        // out-of-bounds char_at
        assert!(run_source(r#"fn main() -> i32 { print(char_at("hi", 5)); return 0; }"#).is_err());
        // inverted slice range
        assert!(run_source(r#"fn main() -> i32 { print(str_slice("hello", 3, 1)); return 0; }"#).is_err());
        // negative index
        assert!(run_source(r#"fn main() -> i32 { print(char_at("hi", -1)); return 0; }"#).is_err());
        // wrong argument type for str_contains
        assert!(run_source(r#"fn main() -> i32 { print(str_contains("hi", 1)); return 0; }"#).is_err());
    }

    #[test]
    fn explicit_as_cast_works() {
        let source = r#"
            fn main() -> i32 {
                let n: i32 = 5;
                let f = n as f64;
                print(f + 0.5);
                let big: i64 = 42;
                let small = big as i32;
                print(small);
                return 0;
            }
        "#;
        let result = run_source(source).unwrap();
        assert_eq!(result.value, Value::I32(0));
        assert_eq!(result.output, "5.5\n42\n");
    }

    #[test]
    fn rejects_invalid_as_cast() {
        // string cannot be cast to i32
        assert!(run_source(r#"fn main() -> i32 { let x = "hi" as i32; return 0; }"#).is_err());
    }

    #[test]
    fn stdlib_core_functions_work() {
        let stdlib = include_str!("../stdlib/core.mlog");
        let source = format!(
            r#"{stdlib}
            fn main() -> i32 {{
                print(abs_i64(-7));
                print(min_i64(3, 9));
                print(max_i64(3, 9));
                print(clamp_i64(15, 0, 10));
                print(is_even(8));
                print(is_odd(7));
                print(pow_i64(2, 10));
                print(starts_with("Mathlog", "Math"));
                print(ends_with("Mathlog", "log"));
                return 0;
            }}
            "#
        );
        let result = run_source(&source).unwrap();
        assert_eq!(result.value, Value::I32(0));
        assert_eq!(
            result.output,
            "7\n3\n9\n10\ntrue\ntrue\n1024\ntrue\ntrue\n"
        );
    }

    #[test]
    fn use_import_loads_stdlib_core() {
        let program = load_program("examples/stdlib_demo.mlog").unwrap();
        let result = run_program(&program).unwrap();
        assert_eq!(result.value, Value::I32(0));
        assert_eq!(
            result.output,
            "42\n4\n10\n10\ntrue\n1024\ntrue\ntrue\n"
        );
    }

    #[test]
    fn mini_lexer_tokenizes_sample() {
        let program = load_program("examples/mini_lexer.mlog").unwrap();
        let result = run_program(&program).unwrap();
        assert_eq!(result.value, Value::I32(0));
        assert_eq!(
            result.output,
            "KW:let\nID:msg\nOP:=\nSTR:hi\nPUNCT:;\nKW:let\nID:x\nOP:=\nNUM:42\nOP:+\nNUM:10\nPUNCT:;\nTOTAL:12\n"
        );
    }

    #[test]
    fn stdlib_extended_math_works() {
        let stdlib = include_str!("../stdlib/core.mlog");
        let source = format!(
            r#"{stdlib}
            fn main() -> i32 {{
                print(sign_i64(-5));
                print(sign_i64(0));
                print(gcd_i64(54, 24));
                print(lcm_i64(4, 6));
                print(is_prime(17));
                print(is_prime(15));
                print(sum_range(1, 6));
                print(factorial_i64(6));
                return 0;
            }}
            "#
        );
        let result = run_source(&source).unwrap();
        assert_eq!(result.value, Value::I32(0));
        assert_eq!(
            result.output,
            "-1\n0\n6\n12\ntrue\nfalse\n15\n720\n"
        );
    }

    #[test]
    fn mini_parser_evaluates_expressions() {
        let program = load_program("examples/mini_parser.mlog").unwrap();
        let result = run_program(&program).unwrap();
        assert_eq!(result.value, Value::I32(0));
        assert_eq!(result.output, "14\n20\n95\n");
    }

    #[test]
    fn mini_eval_runs_statements() {
        let program = load_program("examples/mini_eval.mlog").unwrap();
        let result = run_program(&program).unwrap();
        assert_eq!(result.value, Value::I32(0));
        assert_eq!(
            result.output,
            "LET:x=14\nLET:y=33\nVAL:30\n"
        );
    }

    #[test]
    fn scicalc_engine_evaluates_demo() {
        let program = load_program("examples/scicalc.mlog").unwrap();
        let result = run_program(&program).unwrap();
        assert_eq!(result.value, Value::I32(0));
        let expected = "\
2 + 3 * 4 =
14
(1 + 2) * 3 =
9
10 / 4 =
2.5
2 ^ 10 =
1024
sqrt(16) + 5! =
124
exp(0) + ln(1) =
1
-2 ^ 2 =
-4
round(pi * 1000) =
3142
0.1 + 0.2 =
0.3
x =
15
y =
33
y - x =
18
2 + =>
syntax error
2 $ 3 =>
unexpected '$'
1 / 0 is error:
true
";
        assert_eq!(result.output, expected);
    }

    // ---- régressions du rapport d'audit (16 points) -------------------------

    fn out(src: &str) -> String {
        run_source(src).unwrap_or_else(|e| panic!("{e}\n{src}")).output
    }
    fn err(src: &str) -> String {
        match run_source(src) {
            Ok(r) => panic!("expected an error, got output {:?}", r.output),
            Err(e) => e.to_string(),
        }
    }

    #[test]
    fn audit_01_float_constants_keep_their_decimal_point_in_mir() {
        let mir = mir_of_source("fn main() -> i32 { let y = 7.0 / 2.0; print(y); return 0; }").unwrap();
        assert!(mir.contains("7.0 DIVIDE 2.0"), "{mir}");
        assert!(mir::render_f64(1e20).contains('.'), "{}", mir::render_f64(1e20));
        assert_eq!(mir::render_f64(0.5), "0.5");
        let c = mir_backend::emit_c(&mir);
        assert!(c.contains("7.0") && c.contains("2.0"), "{c}");
    }

    #[test]
    fn audit_02_for_loop_variable_has_the_checked_integer_type() {
        // i32 bounds -> i32 counter -> i32 overflow is reported (as the type checker promised)
        let e = err("fn main() -> i32 { for i in 0..4 { print(i * 1000000000); } return 0; }");
        assert!(e.contains("overflow"), "{e}");
        // i64 bounds -> i64 counter -> 3 * 10^9 is fine
        assert_eq!(
            out("fn main() -> i32 { let n: i64 = 4; for i in 0..n { print(i * 1000000000); } return 0; }"),
            "0\n1000000000\n2000000000\n3000000000\n"
        );
    }

    #[test]
    fn audit_03_parenthesized_conditions_are_plain_grouping() {
        let src = "fn main() -> i32 { let a = 10; let b = 5; \
                   if (a % b) == 0 { print(1); } else { print(0); } \
                   if (a < 20) && (a == 10) { print(2); } \
                   while (a % b) != 0 { print(99); } \
                   return 0; }";
        assert_eq!(out(src), "1\n2\n");
    }

    #[test]
    fn audit_04_user_function_shadowing_a_builtin_is_rejected() {
        let e = err("fn abs(x: i64) -> i64 { return x * 10; } fn main() -> i32 { print(abs(5)); return 0; }");
        assert!(e.contains("shadows a builtin"), "{e}");
    }

    #[test]
    fn audit_05_infinite_recursion_is_a_language_error() {
        let e = err("fn f(n: i64) -> i64 { return f(n + 1); } fn main() -> i32 { print(f(0)); return 0; }");
        assert!(e.contains("call depth"), "{e}");
    }

    #[test]
    fn audit_06_nan_results_are_domain_errors() {
        let e = err("fn main() -> i32 { print(sqrt(-1.0)); return 0; }");
        assert!(e.contains("domain error"), "{e}");
        let e = err("fn main() -> i32 { print(asin(2.0)); return 0; }");
        assert!(e.contains("domain error"), "{e}");
        assert_eq!(out("fn main() -> i32 { print(sqrt(16.0)); return 0; }"), "4\n");
    }

    #[test]
    fn audit_07_floor_ceil_round_never_saturate() {
        let e = err("fn main() -> i32 { print(floor(1e300)); return 0; }");
        assert!(e.contains("does not fit in i64"), "{e}");
        assert_eq!(
            out("fn main() -> i32 { print(floor(2.7)); print(ceil(2.1)); print(round(-2.5)); print(round(2.5)); return 0; }"),
            "2\n3\n-3\n3\n"
        );
    }

    #[test]
    fn audit_08_format_hm_wraps_negative_and_tiny_values() {
        assert_eq!(
            out("fn main() -> i32 { print(format_hm(-30.0)); print(format_hm(-0.001)); print(format_hm(90.0)); print(format_hm(1440.0)); return 0; }"),
            "23:30\n23:59\n01:30\n00:00\n"
        );
    }

    #[test]
    fn audit_10_match_supports_literal_patterns() {
        let src = "fn main() -> i32 { let x = 2; \
                   let n = match x { 1 => 10, 2 => 20, _ => 0 }; print(n); \
                   let s = match \"b\" { \"a\" => 1, \"b\" => 2, _ => 3 }; print(s); \
                   let f = match true { true => 1, false => 0 }; print(f); \
                   let m = match -1 { -1 => 7, _ => 8 }; print(m); \
                   return 0; }";
        assert_eq!(out(src), "20\n2\n1\n7\n");
        let e = err("fn main() -> i32 { let x = 1; let n = match x { \"a\" => 1, _ => 0 }; print(n); return 0; }");
        assert!(e.contains("literal pattern does not match"), "{e}");
        let e = err("fn main() -> i32 { let x = 1; let n = match x { 1 => 1 }; print(n); return 0; }");
        assert!(e.contains("exhaustive"), "{e}");
    }

    #[test]
    fn audit_11_match_statement_does_not_require_a_semicolon() {
        let src = "fn main() -> i32 { let x = 1; match x { 1 => print(1), _ => print(0) } print(2); return 0; }";
        assert_eq!(out(src), "1\n2\n");
    }

    #[test]
    fn audit_12_most_negative_i64_literal() {
        assert_eq!(
            out("fn main() -> i32 { let m = -9223372036854775808; print(m); let k = -5; print(k); return 0; }"),
            "-9223372036854775808\n-5\n"
        );
        assert!(run_source("fn main() -> i32 { let m = 9223372036854775808; print(m); return 0; }").is_err());
    }

    #[test]
    fn audit_13_explicit_cast_f64_to_integer_truncates() {
        assert_eq!(
            out("fn main() -> i32 { let a = 2.9 as i32; print(a); let b = -2.9 as i64; print(b); return 0; }"),
            "2\n-2\n"
        );
        // implicit conversions stay rejected
        assert!(run_source("fn main() -> i32 { let a: i32 = 2.9; print(a); return 0; }").is_err());
        let e = err("fn main() -> i32 { let a = 1e300 as i64; print(a); return 0; }");
        assert!(e.contains("cannot be converted"), "{e}");
    }

    #[test]
    fn audit_14_compound_assignment_on_elements_and_fields() {
        assert_eq!(
            out("fn main() -> i32 { let mut a = [1, 2]; a[0] += 5; a[1] *= 3; print(a[0]); print(a[1]); return 0; }"),
            "6\n6\n"
        );
    }

    #[test]
    fn audit_17_enum_match_must_cover_every_variant_not_just_every_arm() {
        // Regression: exhaustiveness used to compare the *number* of arms with
        // the number of variants, so two arms for the same variant passed the
        // check and the program died at run time with "no match arm matched".
        let duplicate = "enum Color { Red, Green }\n\
                         fn main() -> i32 { let c = Color.Red; \
                         let n = match c { Color.Red => 1, Color.Red => 2 }; print(n); return 0; }";
        let error = err(duplicate);
        assert!(error.contains("not exhaustive"), "{error}");
        assert!(error.contains("Green"), "the missing variant must be named: {error}");

        // A complete match still type-checks and runs.
        let complete = "enum Color { Red, Green }\n\
                        fn main() -> i32 { let c = Color.Green; \
                        let n = match c { Color.Red => 1, Color.Green => 2 }; print(n); return 0; }";
        assert_eq!(out(complete), "2\n");
    }

    #[test]
    fn audit_16_for_loop_up_to_i64_max_terminates() {
        let src = "fn main() -> i32 { let hi: i64 = 9223372036854775807; let lo: i64 = 9223372036854775805; \
                   let mut n = 0; for i in lo..=hi { n = n + 1; } print(n); return 0; }";
        assert_eq!(out(src), "3\n");
    }

    #[test]
    fn backends_translate_greater_equal_and_string_builtins() {
        let source = "fn ge(a: i64, b: i64) -> bool { return a >= b; }\n\
                      fn main() -> i32 { print(ge(2, 1)); print(char_at(\"hey\", 1)); return 0; }";
        let mir = mir_of_source(source).unwrap();
        for js in [mir_backend::emit_js(&mir), mir_backend::emit_c(&mir), mir_backend::emit_rs(&mir)] {
            assert!(js.contains(">="), "missing >= in:\n{js}");
            assert!(!js.contains("GREATEREQUAL"), "untranslated op in:\n{js}");
            assert!(js.contains("char_at("), "missing char_at in:\n{js}");
        }
    }

    #[test]
    fn backends_materialise_phi_after_operand_is_computed() {
        // `a || b` lowers to a phi; the incoming value from the right-hand
        // block must be copied *after* `c == "b"` is evaluated, not at the
        // start of that block (which read an undefined / stale temp).
        let source = "fn f(c: string) -> bool { return c == \"a\" || c == \"b\"; }\n\
                      fn main() -> i32 { print(f(\"b\")); return 0; }";
        let mir = mir_of_source(source).unwrap();
        for code in [mir_backend::emit_js(&mir), mir_backend::emit_c(&mir), mir_backend::emit_rs(&mir)] {
            let lines: Vec<&str> = code.lines().collect();
            let (idx, line) = lines
                .iter()
                .enumerate()
                .find(|(_, l)| l.contains("\"b\"") && l.contains("=="))
                .unwrap_or_else(|| panic!("no comparison with \"b\" in:\n{code}"));
            // name of the temp receiving the comparison
            let lhs = line.split('=').next().unwrap();
            let name = lhs.split_whitespace().last().unwrap().trim_end_matches(':');
            let copy = format!("= {name};");
            let before = lines[..idx].iter().any(|l| l.contains(&copy));
            let after = lines[idx + 1..].iter().any(|l| l.contains(&copy));
            assert!(!before, "phi copy of {name} emitted before it is computed:\n{code}");
            assert!(after, "phi copy of {name} missing after its computation:\n{code}");
        }
    }

    #[test]
    fn scicalc_lowers_to_mir_for_web_backend() {
        // the web page is produced by the JS backend from this MIR
        let source = std::fs::read_to_string("examples/scicalc.mlog").unwrap();
        let mir = mir_of_source(&source).unwrap();
        assert!(mir.contains("fn calc("), "calc must be exported: {mir}");
        assert!(mir.contains("fn calc_check("));
        assert!(mir.contains("fn env_set("));
    }
}
