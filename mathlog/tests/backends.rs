// Régression : chaque exemple doit produire la même sortie avec
//   - l'interpréteur (bootstrap)
//   - le backend C natif (gcc)
//   - le backend JS (Node / navigateur)
// Si un backend diverge, ce test échoue — c'est le garde-fou des cibles multiples.
use std::path::Path;
use std::process::Command;

fn examples_dir() -> String {
    format!("{}/examples", env!("CARGO_MANIFEST_DIR"))
}

#[test]
fn all_examples_match_across_backends() {
    // corpus de parité : les 8 exemples cœur (les mini_* sont des fixtures
    // d'autocompilation, hors du corpus de parité multi-backends)
    let core = [
        "adhan",
        "arrays",
        "capabilities",
        "factorial",
        "first_app",
        "foreach",
        "for_loop",
        "hello",
        "structs",
        "enums",
    ];
    let mut checked = 0;
    for name in core {
        let path = format!("{}/{}.mlog", examples_dir(), name);
        let src = std::fs::read_to_string(&path).expect("read example");
        let expected = mathlog::run_source(&src)
            .unwrap_or_else(|e| panic!("{name}: interpreter: {e}"))
            .output;
        let mir = mathlog::mir_of_source(&src).expect("MIR");

        let c = mathlog::mir_backend::build_and_run_c(&mathlog::mir_backend::emit_c(&mir))
            .unwrap_or_else(|e| panic!("{name}: C backend: {e}"));
        assert_eq!(expected, c, "{name}: native C backend differs");

        let js = mathlog::mir_backend::build_and_run_js(&mathlog::mir_backend::emit_js(&mir))
            .unwrap_or_else(|e| panic!("{name}: JS backend: {e}"));
        assert_eq!(expected, js, "{name}: JS backend differs");

        // Les trois backends natifs supportent les types utilisateurs
        // (struct/enum) : corpus de parité complet.
        let rust = mathlog::mir_backend::build_and_run_rs(&mathlog::mir_backend::emit_rs(&mir))
            .unwrap_or_else(|e| panic!("{name}: Rust backend: {e}"));
        assert_eq!(expected, rust, "{name}: Rust backend differs");

        checked += 1;
    }
    assert_eq!(checked, 10, "expected the 10 parity examples");
}

#[test]
fn web_artifact_is_runnable_js() {
    let mir = mathlog::mir_of_source("fn main() -> i32 { print(6 * 7); return 0; }")
        .expect("MIR");
    let js = mathlog::mir_backend::emit_js(&mir);
    // le généré doit appeler main et exposer un module pour Node
    assert!(js.contains("function main"), "missing main in JS:\n{js}");
    assert!(js.contains("ml_main()"), "missing entry point");
    let out = mathlog::mir_backend::build_and_run_js(&js).expect("run JS artifact");
    assert_eq!(out, "42\n");
}

#[test]
fn web_index_html_refers_to_app_js() {
    let dir = std::env::temp_dir().join("mllog_web_check");
    let _ = std::fs::remove_dir_all(&dir);
    let status = Command::new(env!("CARGO_BIN_EXE_mlc"))
        .args([
            "build",
            &format!("{}/hello.mlog", examples_dir()),
            "--target",
            "js",
            "-o",
            dir.to_str().unwrap(),
        ])
        .status()
        .expect("run mlc build");
    assert!(status.success(), "mlc build --target js failed");
    let js = std::fs::read_to_string(dir.join("app.js")).expect("app.js");
    let html = std::fs::read_to_string(dir.join("index.html")).expect("index.html");
    assert!(js.contains("function main"));
    assert!(html.contains("<script src=\"app.js\">"));
    assert!(Path::new(&dir.join("app.js")).exists());
}

#[test]
fn web_target_produces_self_contained_page() {
    let dir = std::env::temp_dir().join("mllog_web_target");
    let _ = std::fs::remove_dir_all(&dir);
    let status = Command::new(env!("CARGO_BIN_EXE_mlc"))
        .args([
            "build",
            &format!("{}/hello.mlog", examples_dir()),
            "--target",
            "web",
            "-o",
            dir.to_str().unwrap(),
        ])
        .status()
        .expect("run mlc build --target web");
    assert!(status.success(), "mlc build --target web failed");
    let html = std::fs::read_to_string(dir.join("index.html")).expect("index.html");
    assert!(html.contains("<pre id=\"out\">"), "missing #out element");
    assert!(html.contains("function main"), "inline JS missing in index.html");
    let js = std::fs::read_to_string(dir.join("app.js")).expect("app.js");
    assert!(js.contains("function main"), "app.js missing entry point");

    // Vérification réelle dans un navigateur : la page auto-porteuse doit
    // afficher la sortie dans #out (file://, aucun serveur requis).
    let probe = Command::new("chromium")
        .args([
            "--headless",
            "--no-sandbox",
            "--disable-gpu",
            "--virtual-time-budget=5000",
            "--dump-dom",
            &format!("file://{}", dir.join("index.html").display()),
        ])
        .output();
    match probe {
        Ok(out) if out.status.success() => {
            let dom = String::from_utf8_lossy(&out.stdout);
            assert!(
                dom.contains("267.75"),
                "the web page did not render its output in #out:\n{dom}"
            );
        }
        Ok(_) => { /* navigateur absent/en échec ici : on ne vérifie pas */ }
        Err(_) => { /* pas de navigateur : on ne vérifie pas */ }
    }
}

#[test]
fn wasm_target_produces_self_contained_page() {
    // Le backend wasm embarque le module en base64 et le script en inline dans
    // index.html : la page fonctionne depuis file:// (pas de fetch/CORS).
    let installed = Command::new("rustup")
        .args(["target", "list", "--installed"])
        .output()
        .map(|o| String::from_utf8_lossy(&o.stdout).contains("wasm32-unknown-unknown"))
        .unwrap_or(false);
    if !installed {
        return; // cible wasm non installée : on ne vérifie pas
    }
    let dir = std::env::temp_dir().join("mllog_wasm_target");
    let _ = std::fs::remove_dir_all(&dir);
    let status = Command::new(env!("CARGO_BIN_EXE_mlc"))
        .args([
            "build",
            &format!("{}/hello.mlog", examples_dir()),
            "--target",
            "wasm",
            "-o",
            dir.to_str().unwrap(),
        ])
        .status()
        .expect("run mlc build --target wasm");
    assert!(status.success(), "mlc build --target wasm failed");
    let html = std::fs::read_to_string(dir.join("index.html")).expect("index.html");
    assert!(html.contains("<script type=\"module\">"), "module inline missing");
    assert!(html.contains("WebAssembly.instantiate"), "wasm loader missing");

    let probe = Command::new("chromium")
        .args([
            "--headless",
            "--no-sandbox",
            "--disable-gpu",
            "--virtual-time-budget=5000",
            "--dump-dom",
            &format!("file://{}", dir.join("index.html").display()),
        ])
        .output();
    match probe {
        Ok(out) if out.status.success() => {
            let dom = String::from_utf8_lossy(&out.stdout);
            assert!(
                dom.contains("267.75"),
                "the wasm page did not render its output in #out:\n{dom}"
            );
        }
        Ok(_) => { /* navigateur absent/en échec ici : on ne vérifie pas */ }
        Err(_) => { /* pas de navigateur : on ne vérifie pas */ }
    }
}

#[test]
fn audit_regressions_match_across_backends() {
    // points 1, 7, 8, 10 du rapport d'audit : même sortie partout
    let src = "fn main() -> i32 { \
        let y = 7.0 / 2.0; print(y); \
        print(floor(2.7)); print(ceil(2.1)); print(round(-2.5)); print(round(2.5)); \
        print(format_hm(-30.0)); print(format_hm(-0.001)); print(format_hm(90.0)); \
        let x = 2; let n = match x { 1 => 10, 2 => 20, _ => 0 }; print(n); \
        return 0; }";
    let expected = mathlog::run_source(src).expect("interpreter").output;
    assert_eq!(expected, "3.5\n2\n3\n-3\n3\n23:30\n23:59\n01:30\n20\n");
    let mir = mathlog::mir_of_source(src).expect("MIR");
    let c = mathlog::mir_backend::build_and_run_c(&mathlog::mir_backend::emit_c(&mir)).expect("C");
    assert_eq!(expected, c, "native C backend differs");
    let js = mathlog::mir_backend::build_and_run_js(&mathlog::mir_backend::emit_js(&mir)).expect("JS");
    assert_eq!(expected, js, "JS backend differs");
    let rust = mathlog::mir_backend::build_and_run_rs(&mathlog::mir_backend::emit_rs(&mir)).expect("Rust");
    assert_eq!(expected, rust, "Rust backend differs");
}

#[test]
fn short_circuit_phis_copy_from_every_predecessor() {
    // régression web/scicalc : `c == " " || c == "\t"` renvoyait toujours true
    // en JS car la copie de phi du dernier prédécesseur n'était pas émise.
    let numeric = "fn both(a: i64, b: i64) -> bool { return a > 0 && b > 0; } \
                   fn either(a: i64, b: i64) -> bool { return a > 0 || b > 0; } \
                   fn main() -> i32 { \
                     print(both(1, 1)); print(both(1, 0)); print(both(0, 1)); \
                     print(either(0, 0)); print(either(0, 1)); print(either(1, 0)); \
                     let mut i = 0; while i < 10 && i != 3 { i = i + 1; } print(i); \
                     return 0; }";
    let expected = mathlog::run_source(numeric).expect("interpreter").output;
    assert_eq!(expected, "true\nfalse\nfalse\nfalse\ntrue\ntrue\n3\n");
    let mir = mathlog::mir_of_source(numeric).expect("MIR");
    let js = mathlog::mir_backend::build_and_run_js(&mathlog::mir_backend::emit_js(&mir)).expect("JS");
    assert_eq!(expected, js, "JS backend differs");
    let c = mathlog::mir_backend::build_and_run_c(&mathlog::mir_backend::emit_c(&mir)).expect("C");
    assert_eq!(expected, c, "native C backend differs");
    let rust = mathlog::mir_backend::build_and_run_rs(&mathlog::mir_backend::emit_rs(&mir)).expect("Rust");
    assert_eq!(expected, rust, "Rust backend differs");

    // la cible web (JS) compare aussi des chaînes
    let strings = "fn is_space(c: string) -> bool { return c == \" \" || c == \"\\t\"; } \
                   fn main() -> i32 { \
                     print(is_space(\"\")); print(is_space(\" \")); print(is_space(\"\\t\")); print(is_space(\"x\")); \
                     return 0; }";
    let expected = mathlog::run_source(strings).expect("interpreter").output;
    assert_eq!(expected, "false\ntrue\ntrue\nfalse\n");
    let mir = mathlog::mir_of_source(strings).expect("MIR");
    let js = mathlog::mir_backend::build_and_run_js(&mathlog::mir_backend::emit_js(&mir)).expect("JS");
    assert_eq!(expected, js, "JS backend differs on strings");
}

#[test]
fn analyze_phis_handles_trailing_semicolon() {
    let blocks = vec![
        ("block0".to_string(), vec!["branch %0, block2, block1;".to_string()]),
        ("block1".to_string(), vec!["%2: bool = %c EQUAL \"x\";".to_string(), "jump block2;".to_string()]),
        (
            "block2".to_string(),
            vec!["%1: bool = phi [true @block0, %2 @block1];".to_string(), "return %1;".to_string()],
        ),
    ];
    let (map, _) = mathlog::mir_backend::analyze_phis(&blocks);
    assert_eq!(map.get("block0").map(|v| v.len()), Some(1));
    assert_eq!(map.get("block1").map(|v| v.len()), Some(1), "last predecessor lost: {map:?}");
    assert_eq!(map["block1"][0].2, "%2");
}
