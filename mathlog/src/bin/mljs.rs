// Cible web : MIR -> JavaScript (+ HTML) -> Node ou navigateur.
//
//   mljs run  <file.mlog|file.mir>        compile + exécute sous Node
//   mljs build <file.mlog> -o <dir>        écrit app.js + index.html (navigateur)
use mathlog::mir_backend::{build_and_run_js, emit_js, run_js_mir};
use mathlog::format_diagnostic;
use std::fs;
use std::path::Path;

fn usage() -> ! {
    eprintln!(
        "Usage:\n  mljs run  <file.mlog|file.mir>        MIR/JS via Node\n  mljs build <file.mlog|file.mir> -o <dir>  génère app.js + index.html"
    );
    std::process::exit(2);
}

fn main() {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let cmd = args.first().cloned().unwrap_or_default();
    match cmd.as_str() {
        "run" => {
            let path = args.get(1).cloned().unwrap_or_default();
            let src = fs::read_to_string(&path).unwrap_or_else(|e| {
                eprintln!("error: cannot read '{path}': {e}");
                std::process::exit(1);
            });
            if src.contains("block0:") {
                match run_js_mir(&src) {
                    Ok(out) => print!("{out}"),
                    Err(e) => eprintln!("{e}"),
                }
            } else {
                let mir = mir_from_path(&path, &src);
                match build_and_run_js(&emit_js(&mir)) {
                    Ok(out) => print!("{out}"),
                    Err(e) => eprintln!("{e}"),
                }
            }
        }
        "build" => {
            let path = args.get(1).cloned().unwrap_or_default();
            let outdir = args
                .windows(2)
                .find(|w| w[0] == "-o")
                .map(|w| w[1].clone())
                .unwrap_or_else(|| format!("{}-web", trim_ext(&path)));
            let src = fs::read_to_string(&path).unwrap_or_else(|e| {
                eprintln!("error: cannot read '{path}': {e}");
                std::process::exit(1);
            });
            let mir = if src.contains("block0:") {
                src
            } else {
                mir_from_path(&path, &src)
            };
            let js = emit_js(&mir);
            fs::create_dir_all(&outdir).ok();
            fs::write(Path::new(&outdir).join("app.js"), js).expect("write app.js");
            let html = format!(
                "<!doctype html>\n<meta charset=\"utf-8\">\n<title>Mathlog — {name}</title>\n\
                 <style>body{{font-family:system-ui;margin:2rem}}pre{{background:#111;color:#eee;\n\
                 padding:1rem;border-radius:8px;min-height:12rem;white-space:pre-wrap}}</style>\n\
                 <h1>Mathlog</h1>\n<pre id=\"out\"></pre>\n<script src=\"app.js\"></script>\n",
                name = trim_ext(&path)
            );
            fs::write(Path::new(&outdir).join("index.html"), html).expect("write index.html");
            println!("écrit : {outdir}/app.js et {outdir}/index.html");
            println!("(navigateur : ouvrir index.html — ou `mljs run {path}` pour Node)");
        }
        _ => usage(),
    }
}

fn trim_ext(p: &str) -> String {
    let stem = Path::new(p).file_stem().and_then(|s| s.to_str()).unwrap_or("app");
    stem.to_string()
}

/// MIR of a `.mlog` file, expanding `use "path";` imports. Compilation errors
/// are fatal: an empty artifact must never be written silently.
fn mir_from_path(path: &str, src: &str) -> String {
    let result = mathlog::load_program(path)
        .and_then(|program| mathlog::analyze_program(&program))
        .map(|analysis| analysis.mir.render());
    match result {
        Ok(mir) => mir,
        Err(e) => {
            eprintln!("{}", format_diagnostic(src, &e));
            std::process::exit(1);
        }
    }
}