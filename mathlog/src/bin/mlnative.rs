// Backend natif : MIR -> C/gcc. Délégué à mir_backend (même chemin que
// `mlc build --target c`) pour éviter deux émetteurs C divergents :
// l'ancien émetteur local produisait du C invalide (booléens non évalués,
// pas de prototype pour les builtins, pas de -lm).
use mathlog::mir_backend::{build_and_run_c, emit_c};

fn looks_like_mir(src: &str) -> bool {
    src.lines().any(|line| {
        let t = line.trim();
        t.starts_with("fn __module()")
            || (t.ends_with(':') && t.starts_with("block"))
            || (t.starts_with('%') && t.contains(" = "))
    })
}

fn render(path: Option<&str>) -> String {
    let Some(path) = path else {
        return mathlog::parse("fn main() -> i32 { return 6 * 7; }")
            .and_then(|program| mathlog::analyze_program(&program))
            .map(|analysis| analysis.mir.render())
            .unwrap_or_default();
    };
    match std::fs::read_to_string(path) {
        Ok(src) if looks_like_mir(&src) => src,
        _ => match mathlog::load_program(path) {
            Ok(program) => match mathlog::analyze_program(&program) {
                Ok(analysis) => analysis.mir.render(),
                Err(error) => {
                    eprintln!("error: {error}");
                    std::process::exit(1);
                }
            },
            Err(error) => {
                eprintln!("error: {error}");
                std::process::exit(1);
            }
        },
    }
}

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let show_c = args.iter().any(|a| a == "--c");
    let input_path = args.iter().skip(1).find(|a| !a.starts_with('-'));
    let mir = render(input_path.map(|s| s.as_str()));
    let c = emit_c(&mir);
    if show_c {
        print!("{c}");
        return;
    }
    match build_and_run_c(&c) {
        Ok(output) => print!("{output}"),
        Err(error) => eprintln!("build/run failed: {error}"),
    }
}