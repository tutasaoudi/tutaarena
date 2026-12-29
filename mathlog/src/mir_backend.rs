// Backend partagé MIR -> cible (C natif / JS web).
//
// Le MIR est stable (SSA + blocs + phi). On émet une seule fois le squelette de
// contrôle (blocs, jump, branch, return, phi) et on délègue à chaque backend
// uniquement la syntaxe : types, déclarations, expressions, print, tableaux.
// Ajouter une cible (wasm / Java / C#) = implémenter le trait `Backend`.

use std::collections::{HashMap, HashSet};

pub struct Func {
    pub name: String,
    pub ret: String,
    pub void: bool, // vraie si l'en-tête MIR n'a pas de `-> type` (fonction ne renvoyant rien)
    pub params: Vec<(String, String)>, // (nom, type)
    pub body: String,
}

fn parse_params(s: &str) -> Vec<(String, String)> {
    if s.trim().is_empty() {
        return Vec::new();
    }
    s.split(',')
        .filter(|p| !p.trim().is_empty())
        .map(|p| {
            let p = p.trim();
            match p.split_once(':') {
                Some((n, t)) => (
                    n.trim().trim_start_matches('$').to_string(),
                    t.trim().to_string(),
                ),
                None => (p.trim().trim_start_matches('$').to_string(), "i32".to_string()),
            }
        })
        .collect()
}

/// Découpe le MIR en fonctions (on ignore le synthétique `__module`).
pub fn parse_functions(mir: &str) -> Vec<Func> {
    let mut funcs: Vec<Func> = Vec::new();
    let mut cur: Option<Func> = None;
    for line in mir.lines() {
        let t = line.trim();
        if let Some(rest) = t.strip_prefix("fn ") {
            if let Some(f) = cur.take() {
                funcs.push(f);
            }
            let (head, _) = match rest.split_once('{') {
                Some((h, b)) => (h.trim(), b),
                None => (rest, ""),
            };
            let (name, inside) = head.split_once('(').unwrap_or((head, ""));
            let end = inside.find(')').unwrap_or(inside.len());
            let params_str = &inside[..end];
            let ret_part = inside[end + 1..].trim();
            let void = !ret_part.starts_with("->");
            let ret = ret_part.strip_prefix("->").unwrap_or(ret_part).trim();
            let ret = if ret.is_empty() { "i32".to_string() } else { ret.to_string() };
            cur = Some(Func {
                name: name.trim().to_string(),
                ret,
                void,
                params: parse_params(params_str),
                body: String::new(),
            });
        } else if let Some(f) = cur.as_mut() {
            f.body.push_str(line);
            f.body.push('\n');
        }
    }
    if let Some(mut f) = cur.take() {
        f.body = f.body.trim_end().trim_end_matches('}').to_string();
        funcs.push(f);
    }
    funcs
}

/// Découpe le corps d'une fonction en blocs `blockN:`.
pub fn split_blocks(body: &str) -> Vec<(String, Vec<String>)> {
    let mut blocks: Vec<(String, Vec<String>)> = Vec::new();
    let mut cur: Option<(String, Vec<String>)> = None;
    for raw in body.lines() {
        let line = raw.trim();
        if line.is_empty() {
            continue;
        }
        if let Some(lbl) = line.strip_suffix(':') {
            if lbl.starts_with("block") {
                if let Some(c) = cur.take() {
                    blocks.push(c);
                }
                cur = Some((lbl.to_string(), Vec::new()));
                continue;
            }
        }
        match cur.as_mut() {
            Some((_, lines)) => lines.push(line.to_string()),
            None => cur = Some(("block0".to_string(), vec![line.to_string()])),
        }
    }
    if let Some(c) = cur {
        blocks.push(c);
    }
    blocks
}

/// Phi : `%2: bool = phi [false @block0, %4 @block1];`
/// Chaque prédécesseur affecte la valeur avant son saut : sémantique correcte
/// (l'ancien hack "prendre la dernière valeur" lisait une variable non initialisée).
pub fn analyze_phis(
    blocks: &[(String, Vec<String>)],
) -> (HashMap<String, Vec<(String, String, String)>>, HashSet<String>) {
    let mut map: HashMap<String, Vec<(String, String, String)>> = HashMap::new();
    let mut temps: HashSet<String> = HashSet::new();
    for (_bname, lines) in blocks {
        for line in lines {
            let rest = match line.strip_prefix('%') {
                Some(r) => r,
                None => continue,
            };
            let eq = match rest.find('=') {
                Some(e) => e,
                None => continue,
            };
            let lhs = rest[..eq].trim();
            let expr = rest[eq + 1..].trim();
            let (name, ty) = match lhs.split_once(':') {
                Some((n, t)) => (n.trim().to_string(), t.trim().to_string()),
                None => (lhs.to_string(), "f64".to_string()),
            };
            // la ligne se termine par `];` : retirer le `;` AVANT le `]`, sinon
            // le dernier prédécesseur devient `block1];` et sa copie de phi
            // n'est jamais émise (variable lue non initialisée -> `a || b`
            // faux, boucles infinies dans le JS généré).
            let phi = match expr.strip_prefix("phi [") {
                Some(p) => p.trim().trim_end_matches(';').trim().trim_end_matches(']').trim(),
                None => continue,
            };
            temps.insert(name.clone());
            for entry in phi.split(',') {
                let entry = entry.trim();
                if let Some((v, blk)) = entry.split_once('@') {
                    map.entry(blk.trim().to_string())
                        .or_default()
                        .push((name.clone(), ty.clone(), v.trim().to_string()));
                }
            }
        }
    }
    (map, temps)
}

/// Découpe une ligne MIR en (nom, type, expression, est_mut).
fn parse_mir_assign(line: &str) -> Option<(String, String, String, bool)> {
    if let Some(rest) = line.strip_prefix('%') {
        let rest = rest.trim_end_matches(';').trim();
        let (lhs, expr) = rest.split_once('=').unwrap_or((rest, ""));
        let lhs = lhs.trim();
        let (name, ty) = match lhs.split_once(':') {
            Some((n, t)) => (n.trim().to_string(), t.trim().to_string()),
            // Pas d'annotation : un `convert X to T` produit bien un T
            // (sinon le temps serait typé f64 à tort et les cibles typées
            // C#/Rust émettraient une conversion f64 -> i64 inutile/erreur).
            None => {
                let ty = expr
                    .trim()
                    .strip_prefix("convert ")
                    .and_then(|r| r.split(" to ").nth(1))
                    .map(|s| s.trim().to_string());
                (lhs.to_string(), ty.unwrap_or_else(|| "f64".to_string()))
            }
        };
        return Some((name, ty, expr.trim().to_string(), false));
    }
    if let Some(rest) = line.strip_prefix("let ") {
        let rest = rest.trim_end_matches(';').trim();
        let is_mut = rest.starts_with("mut ");
        let rest = rest.trim_start_matches("mut ").trim();
        let (lhs, expr) = rest.split_once('=').unwrap_or((rest, "0"));
        let lhs = lhs.trim();
        let (name, ty) = match lhs.split_once(':') {
            Some((n, t)) => (
                n.trim().trim_start_matches('$').to_string(),
                t.trim().to_string(),
            ),
            None => (
                lhs.trim().trim_start_matches('$').to_string(),
                // même règle que pour les temps : `convert X to T` -> T
                expr.trim()
                    .strip_prefix("convert ")
                    .and_then(|r| r.split(" to ").nth(1))
                    .map(|s| s.trim().to_string())
                    .unwrap_or_else(|| "f64".to_string()),
            ),
        };
        return Some((name, ty, expr.trim().to_string(), is_mut));
    }
    None
}

/// Éléments d'un littéral de tableau : `array<i32> [1, 2, 3]` -> ["1","2","3"]
pub fn parse_array_elems(expr: &str) -> Option<Vec<String>> {
    let bracket = expr.find('[')?;
    let close = expr.rfind(']')?;
    let elems = &expr[bracket + 1..close];
    // découpe sensible aux virgules : à l'intérieur d'une chaîne ou de
    // références (ex. "a, b") une virgule ne sépare pas les éléments
    let mut out: Vec<String> = Vec::new();
    let mut cur = String::new();
    let mut quote: Option<char> = None;
    let mut depth = 0i32;
    let mut chars = elems.chars();
    while let Some(c) = chars.next() {
        match quote {
            Some(q) => {
                cur.push(c);
                if c == '\\' {
                    if let Some(next) = chars.next() {
                        cur.push(next);
                    }
                } else if c == q {
                    quote = None;
                }
            }
            None => match c {
                '"' => {
                    quote = Some('"');
                    cur.push(c);
                }
                '(' | '[' | '{' => {
                    depth += 1;
                    cur.push(c);
                }
                ')' | ']' | '}' => {
                    depth -= 1;
                    cur.push(c);
                }
                ',' if depth == 0 => {
                    out.push(cur.trim().to_string());
                    cur.clear();
                }
                _ => cur.push(c),
            },
        }
    }
    if !cur.trim().is_empty() {
        out.push(cur.trim().to_string());
    }
    Some(out)
}

/// Découpe les arguments d'un appel sur les virgules de premier niveau.
pub fn split_args(args: &str) -> Vec<String> {
    let mut out: Vec<String> = Vec::new();
    let mut depth = 0i32;
    let mut quote: Option<char> = None;
    let mut cur = String::new();
    for c in args.chars() {
        match quote {
            Some(q) => {
                cur.push(c);
                if c == '\\' {
                    // l'échappement suivant est copié tel quel
                    continue;
                }
                if c == q {
                    quote = None;
                }
                continue;
            }
            None => {}
        }
        match c {
            '"' => {
                quote = Some('"');
                cur.push(c);
            }
            '(' | '[' | '{' => {
                depth += 1;
                cur.push(c);
            }
            ')' | ']' | '}' => {
                depth -= 1;
                cur.push(c);
            }
            ',' if depth == 0 => {
                out.push(cur.trim().to_string());
                cur.clear();
            }
            _ => cur.push(c),
        }
    }
    if !cur.trim().is_empty() {
        out.push(cur.trim().to_string());
    }
    out
}

// ---------------------------------------------------------------------------
// Backend : seule la syntaxe change, la structure est commune
// ---------------------------------------------------------------------------

/// Une définition de type utilisateur telle que vue dans le texte MIR.
#[derive(Clone, Debug, Default)]
pub struct TypeDef {
    pub name: String,
    pub fields: Vec<(String, String)>,
    pub variants: Vec<(String, Vec<String>)>,
    pub is_enum: bool,
}

/// Extrait les définitions `struct T { f: ty, ... }` / `enum E { V(ty), W }`
/// enregistrées dans l'en-tête MIR (utiles aux cibles pour connaître l'ABI).
pub fn parse_type_defs(mir: &str) -> Vec<TypeDef> {
    let mut out = Vec::new();
    for line in mir.lines() {
        let t = line.trim();
        if let Some(rest) = t.strip_prefix("struct ") {
            let Some(open) = rest.find('{') else { continue };
            let name = rest[..open].trim().to_string();
            let body = rest[open + 1..].trim_end_matches('}').trim();
            let fields = if body.trim().is_empty() {
                Vec::new()
            } else {
                split_top_level(body, ',')
                    .iter()
                    .filter_map(|f| {
                        let (n, ty) = f.split_once(':')?;
                        Some((n.trim().to_string(), ty.trim().to_string()))
                    })
                    .collect()
            };
            out.push(TypeDef {
                name,
                fields,
                variants: Vec::new(),
                is_enum: false,
            });
        } else if let Some(rest) = t.strip_prefix("enum ") {
            let Some(open) = rest.find('{') else { continue };
            let name = rest[..open].trim().to_string();
            let body = rest[open + 1..].trim_end_matches('}').trim();
            let mut variants = Vec::new();
            if !body.trim().is_empty() {
                for v in split_top_level(body, ',') {
                    let v = v.trim();
                    if v.is_empty() {
                        continue;
                    }
                    if let Some(open) = v.find('(') {
                        let payload = v[open + 1..]
                            .rsplit_once(')')
                            .map(|(p, _)| split_top_level(p.trim(), ','))
                            .unwrap_or_default();
                        let payload: Vec<String> = payload
                            .iter()
                            .map(|p| p.trim().to_string())
                            .filter(|p| !p.is_empty())
                            .collect();
                        variants.push((v[..open].trim().to_string(), payload));
                    } else {
                        variants.push((v.to_string(), Vec::new()));
                    }
                }
            }
            out.push(TypeDef {
                name,
                fields: Vec::new(),
                variants,
                is_enum: true,
            });
        }
    }
    out
}

/// Sépare sur `sep` hors parenthèses/accolades.
fn split_top_level(s: &str, sep: char) -> Vec<String> {
    let mut out = Vec::new();
    let mut depth = 0i32;
    let mut current = String::new();
    for c in s.chars() {
        match c {
            '(' | '{' | '[' => depth += 1,
            ')' | '}' | ']' => depth -= 1,
            _ if c == sep && depth == 0 => {
                out.push(current.trim().to_string());
                current.clear();
                continue;
            }
            _ => {}
        }
        current.push(c);
    }
    if !current.trim().is_empty() {
        out.push(current.trim().to_string());
    }
    out
}

/// `struct Point` / `enum Point` -> `Point`.
fn bare_type(t: &str) -> &str {
    t.trim()
        .strip_prefix("struct ")
        .or_else(|| t.trim().strip_prefix("enum "))
        .unwrap_or(t.trim())
}

/// `struct Point { x: 3, y: 4 }` -> (`Point`, [("x", "3"), ...]).
fn parse_struct_lit(expr: &str) -> Option<(String, Vec<(String, String)>)> {
    let rest = expr.trim().strip_prefix("struct ")?;
    let open = rest.find('{')?;
    let type_name = rest[..open].trim().to_string();
    let body = rest[open + 1..].strip_suffix('}')?.trim();
    let fields = split_top_level(body, ',')
        .iter()
        .filter_map(|pair| {
            let (f, v) = pair.split_once(':')?;
            Some((f.trim().to_string(), v.trim().to_string()))
        })
        .collect();
    Some((type_name, fields))
}

/// `enum Shape.Circle (2.0, 3.0)` -> (`Shape`, `Circle`, ["2.0", "3.0"]).
fn parse_enum_construct(expr: &str) -> Option<(String, String, Vec<String>)> {
    let rest = expr.trim().strip_prefix("enum ")?;
    let (head, payload) = match rest.find('(') {
        Some(i) => (&rest[..i], Some(&rest[i + 1..rest.rfind(')')?])),
        None => (rest, None),
    };
    let (enum_name, variant) = head.rsplit_once('.')?;
    let payload = payload
        .map(|p| split_top_level(p.trim(), ','))
        .unwrap_or_default();
    Some((
        enum_name.trim().to_string(),
        variant.trim().to_string(),
        payload,
    ))
}

/// `field $p, x` -> (`$p`, `x`).
fn parse_field_access(expr: &str) -> Option<(String, String)> {
    let rest = expr.trim().strip_prefix("field ")?;
    let (target, field) = rest.split_once(", ")?;
    Some((target.trim().to_string(), field.trim().to_string()))
}

pub trait Backend {
    fn name(&self) -> &'static str;
    /// Includes / helpers (une fois par programme).
    fn prelude(&self) -> String;
    /// Signature de fonction + `{`.
    fn fn_head(&self, f: &Func) -> String;
    /// Ce qui précède le premier label (var block, while/switch, déclaratifs...).
    fn fn_open(&self, f: &Func, body: &str) -> String;
    /// Fin de fonction.
    fn fn_close(&self) -> String;
    fn label(&self, block: &str) -> String;
    fn jump(&self, block: &str) -> String;
    fn branch(&self, cond: &str, a: &str, b: &str) -> String;
    fn return_stmt(&self, expr: &str) -> String;
    fn decl(&self, ty: &str, name: &str, init: &str) -> String;
    /// Affectation. `ty` = type MIR de la variable (utile aux cibles typées :
    /// une cible peut devoir cast ou convertir l'expression).
    fn assign(&self, _ty: &str, name: &str, expr: &str) -> String {
        format!("  {} = {};\n", name, expr)
    }
    /// Appel à une fonction utilisateur : la cible peut ajuster les arguments
    /// (ex. convertir un littéral de chaîne vers le type paramètre). None = appel direct.
    fn call_user(&self, _name: &str, _args: &str, _vars: &HashMap<String, String>) -> Option<String> {
        None
    }
    /// Type d'un atome (temporaire, variable, littéral) — utile aux cibles
    /// typées pour promouvoir les opérations mixtes (entier/flottant). None = inconnu.
    fn atom_ty(&self, _atom: &str, _vars: &HashMap<String, String>) -> Option<String> {
        None
    }
    /// Opération binaire avec promotion de types. None = émission par défaut.
    fn binop(
        &self,
        _op: &str,
        _l: &str,
        _r: &str,
        _l_ty: Option<&str>,
        _r_ty: Option<&str>,
    ) -> Option<String> {
        None
    }
    /// `return <expr>;` dans une fonction de type `ty`.
    fn return_typed(&self, _ty: &str, expr: &str) -> String {
        format!("  return {};\n", expr)
    }
    /// `return` tenant compte du caractère void de la fonction (Rust : `return;`)
    /// — défaut : comportement historique de return_typed (C/JS).
    fn return_in(&self, ty: &str, _void: bool, expr: &str) -> String {
        self.return_typed(ty, expr)
    }
    /// `return;` sans valeur (fonction void). `void` = la fonction ne renvoie rien :
    /// Rust émet `return;` ; C/JS ignorent (comportement historique).
    fn return_void(&self, _ret: &str, _void: bool) -> String {
        String::new()
    }
    /// Fin de fonction : fermeture + valeur de retour implicite (utile aux cibles
    /// dont le corps est une expression / une machine à états). Défaut = fn_close().
    fn fn_close_typed(&self, _ret: &str, _void: bool) -> String {
        self.fn_close()
    }
    fn ident(&self, name: &str) -> String;
    fn atom(&self, atom: &str, vars: &HashMap<String, String>) -> String;
    fn is_str(&self, atom: &str, vars: &HashMap<String, String>) -> bool;
    fn concat(&self, l: &str, r: &str) -> String;
    /// None = fonction utilisateur -> appel direct.
    fn call(&self, name: &str, args: &str, vars: &HashMap<String, String>) -> Option<String>;
    fn index(&self, arr: &str, idx: &str, ty: &str) -> String;
    fn convert(&self, expr: &str, to: &str, vars: &HashMap<String, String>) -> String;
    fn negate(&self, x: &str) -> String;
    fn array_literal(&self, ty: &str, name: &str, elems: &[String]) -> Option<String>;
    fn copy_array(&self, ty: &str, name: &str, src: &str) -> Option<String>;
    /// JS pré-déclare toutes les variables (dispatch par switch), C non.
    fn predeclares(&self) -> bool {
        false
    }
    fn print_stmt(&self, arg: &str, vars: &HashMap<String, String>) -> String;

    /// `print_raw(x)` : affiche sans newline. None = cible non supportée
    /// (le backend peut le traiter comme un appel ordinaire).
    fn print_raw_stmt(&self, _arg: &str, _vars: &HashMap<String, String>) -> Option<String> {
        None
    }

    /// Déclarations des types utilisateurs (struct/enum) pour cette cible.
    fn type_decls(&self, _defs: &[TypeDef]) -> String {
        String::new()
    }
    /// `struct Point { x: e1, y: e2 }` -> expression d'initialisation.
    fn struct_lit(&self, _type_name: &str, _fields: &[(String, String)]) -> Option<String> {
        None
    }
    /// Accès à un champ sur une opérande déjà traduite.
    fn field_access(&self, _target: &str, _field: &str) -> Option<String> {
        None
    }
    /// Énoncé `target.field = value;` (chaîne complète, indentation incluse).
    fn field_assign_stmt(&self, _target: &str, _field: &str, _value: &str) -> Option<String> {
        None
    }
    /// Énoncé `arr[idx] = value;` (affectation d'élément de tableau).
    fn index_assign_stmt(&self, _arr: &str, _idx: &str, _val: &str) -> Option<String> {
        None
    }
    /// Construction `Enum.Variant(payload...)` -> expression de valeur.
    fn enum_construct(
        &self,
        _defs: &[TypeDef],
        _enum_name: &str,
        _variant: &str,
        _payload: &[String],
        _ty: &str,
    ) -> Option<String> {
        None
    }
    /// `test %r = enum_match(%s, E.V) -> [%t1, ...];` -> énoncés déclarant
    /// le résultat et les payloads (si la cible sait le faire).
    fn enum_test(&self, _defs: &[TypeDef], _line: &str) -> Option<String> {
        None
    }
    /// Déclaration d'un temp de résultat de phi (non prédéclaré par la cible).
    fn phi_decl(&self, _ty: &str, _name: &str) -> Option<String> {
        None
    }
}

// ---------------------------------------------------------------------------
// C / natif (gcc)
// ---------------------------------------------------------------------------

fn c_type(t: &str) -> String {
    let t = t.trim();
    if let Some(inner) = t.strip_prefix("struct ") {
        return inner.trim().to_string();
    }
    if let Some(inner) = t.strip_prefix("enum ") {
        return inner.trim().to_string();
    }
    match t {
        "string" | "&string" => "const char*".to_string(),
        "f32" | "f64" | "float" | "double" | "f" => "double".to_string(),
        "i8" | "i16" | "i32" | "i64" | "usize" | "isize" | "u8" | "u16" | "u32" | "u64" | "i"
        | "u" => "long long".to_string(),
        "bool" => "_Bool".to_string(),
        _ if t.starts_with("array<") => "const char*".to_string(),
        _ => "double".to_string(),
    }
}

fn c_ret(t: &str) -> String {
    let t = t.trim();
    if let Some(inner) = t.strip_prefix("struct ").or_else(|| t.strip_prefix("enum ")) {
        return inner.trim().to_string();
    }
    match t {
        "f64" | "f32" => "double".to_string(),
        "bool" => "_Bool".to_string(),
        "string" => "const char*".to_string(),
        _ => "long long".to_string(),
    }
}

fn c_cast(to: &str) -> &'static str {
    match to.trim() {
        "f32" | "f64" | "float" | "double" | "f" => "(double)",
        "i8" | "i16" | "i32" | "i64" | "usize" | "isize" | "u8" | "u16" | "u32" | "u64" | "i"
        | "u" => "(long long)",
        "bool" => "(bool)",
        _ => "(double)",
    }
}

fn is_string_type(t: &str) -> bool {
    let t = t.trim();
    t == "string" || t.starts_with("array<string") || t == "&string"
}

fn is_bool_type(atom: &str, vars: &HashMap<String, String>) -> bool {
    let key = atom.trim().trim_start_matches('%').trim_start_matches('$').trim();
    vars.get(key).map(|t| t.trim() == "bool").unwrap_or(false)
}

fn find_op(expr: &str, op: &str) -> Option<usize> {
    let mut start = 0;
    while let Some(idx) = expr[start..].find(op) {
        let i = start + idx;
        let before = expr[..i].chars().next_back().unwrap_or(' ');
        let after = expr[i + op.len()..].chars().next();
        let ok_before = !(before.is_alphanumeric() || before == '_');
        let ok_after = match after {
            None => true,
            Some(c) => !(c.is_alphanumeric() || c == '_'),
        };
        if ok_before && ok_after {
            return Some(i);
        }
        start = i + 1;
    }
    None
}

/// Opérateurs MIR, du plus long au plus court (NOTEQUAL ne doit pas être
/// coupé en NOT + EQUAL).
const OPS: &[(&str, &str)] = &[
    ("MULTIPLY", "*"),
    ("DIVIDE", "/"),
    ("REMAINDER", "%"),
    ("SUBTRACT", "-"),
    ("ADD", "+"),
    ("LESSEQUAL", "<="),
    ("GREATEREQUAL", ">="),
    ("LESS", "<"),
    ("GREATER", ">"),
    ("NOTEQUAL", "!="),
    ("EQUAL", "=="),
    ("MINUS", "-"),
    ("PLUS", "+"),
];

pub struct CBackend;

impl Backend for CBackend {
    fn name(&self) -> &'static str {
        "c"
    }

    fn prelude(&self) -> String {
        "#include <stdio.h>\n#include <stdlib.h>\n#include <string.h>\n#include <stdbool.h>\n#include <math.h>\n\n\
         static char* ml_concat(const char* a, const char* b) {\n\
         \x20   size_t la = strlen(a), lb = strlen(b);\n\
         \x20   char* r = (char*)malloc(la + lb + 1);\n\
         \x20   if (!r) return NULL;\n\
         \x20   memcpy(r, a, la); memcpy(r + la, b, lb + 1);\n\
         \x20   return r;\n\
         \x20 }\n\n\
         static void print(double v) { if (fabs(v) < 1e15 && v == floor(v)) printf(\"%lld\\n\", (long long)v); else printf(\"%g\\n\", v); }\n\n\
         /* NaN = erreur de domaine (comme l'interpréteur) */\n\
         static double ml_dom(double v, const char* fn) {\n\
         \x20   if (isnan(v)) { fprintf(stderr, \"error: '%s' is undefined (domain error)\\n\", fn); exit(1); }\n\
         \x20   return v;\n\
         \x20 }\n\
         /* floor/ceil/round renvoient un i64 : jamais de saturation silencieuse */\n\
         static long long ml_to_i64(double r, const char* fn) {\n\
         \x20   if (!(r >= -9223372036854775808.0 && r < 9223372036854775808.0)) { fprintf(stderr, \"error: '%s' result does not fit in i64\\n\", fn); exit(1); }\n\
         \x20   return (long long)r;\n\
         \x20 }\n\
         /* format_hm: minutes entières (floor) depuis minuit, modulo euclidien -> \"HH:MM\" */\n\
         static const char* format_hm(double minutes) {\n\
         \x20   long long m = ml_to_i64(floor(minutes), \"format_hm\") % 1440;\n\
         \x20   if (m < 0) m += 1440;\n\
         \x20   long long h = m / 60, mi = m % 60;\n\
         \x20   char* b = (char*)malloc(16);\n\
         \x20   if (!b) return \"\";\n\
         \x20   snprintf(b, 16, \"%02lld:%02lld\", h, mi);\n\
         \x20   return b;\n\
         \x20 }\n\n\
         /* builtins de chaînes : char_at / str_slice / str_contains */\n\
         static const char* char_at(const char* s, long long i) {\n\
         \x20   long long n = (long long)strlen(s);\n\
         \x20   if (i < 0 || i >= n) return \"\";\n\
         \x20   char* b = (char*)malloc(2);\n\
         \x20   if (!b) return \"\";\n\
         \x20   b[0] = s[i]; b[1] = 0;\n\
         \x20   return b;\n\
         \x20 }\n\
         static const char* str_slice(const char* s, long long a, long long b) {\n\
         \x20   long long n = (long long)strlen(s);\n\
         \x20   if (a < 0) a = 0;\n\
         \x20   if (b > n) b = n;\n\
         \x20   if (b <= a) return \"\";\n\
         \x20   char* r = (char*)malloc((size_t)(b - a) + 1);\n\
         \x20   if (!r) return \"\";\n\
         \x20   memcpy(r, s + a, (size_t)(b - a)); r[b - a] = 0;\n\
         \x20   return r;\n\
         \x20 }\n\
         static bool str_contains(const char* h, const char* n) { return strstr(h, n) != NULL; }\n\n"
            .to_string()
    }

    fn fn_head(&self, f: &Func) -> String {
        let params: Vec<String> = f
            .params
            .iter()
            .map(|(n, t)| format!("{} {}", c_type(t), n))
            .collect();
        format!("{} {}({}) {{\n", c_ret(&f.ret), f.name, params.join(", "))
    }

    fn fn_open(&self, _f: &Func, _body: &str) -> String {
        String::new()
    }

    fn fn_close(&self) -> String {
        "  return 0;\n}\n\n".to_string()
    }

    fn label(&self, block: &str) -> String {
        format!("{}:\n", block)
    }

    fn jump(&self, block: &str) -> String {
        format!("  goto {};\n", block)
    }

    fn branch(&self, cond: &str, a: &str, b: &str) -> String {
        format!("  if ({}) goto {}; else goto {};\n", cond, a, b)
    }

    fn return_stmt(&self, expr: &str) -> String {
        format!("  return {};\n", expr)
    }

    fn ident(&self, name: &str) -> String {
        if name.chars().all(|c| c.is_ascii_digit()) {
            format!("t{}", name)
        } else {
            name.to_string()
        }
    }

    fn decl(&self, ty: &str, name: &str, init: &str) -> String {
        let n = self.ident(name);
        if is_string_type(ty) {
            format!("  const char* {} = {};\n", n, init)
        } else {
            format!("  {} {} = {};\n", c_type(ty), n, init)
        }
    }

    fn assign(&self, _ty: &str, name: &str, expr: &str) -> String {
        format!("  {} = {};\n", self.ident(name), expr)
    }

    fn atom(&self, atom: &str, vars: &HashMap<String, String>) -> String {
        let atom = atom.trim();
        if let Some(num) = atom.strip_prefix('%') {
            let key = num.trim();
            if let Some(t) = vars.get(key) {
                if is_string_type(t) {
                    return self.ident(key);
                }
            }
            return self.ident(key);
        }
        if let Some(var) = atom.strip_prefix('$') {
            return var.trim().to_string();
        }
        match atom {
            "inf" => "INFINITY".to_string(),
            "-inf" => "(-INFINITY)".to_string(),
            "NaN" => "NAN".to_string(),
            _ => atom.to_string(),
        }
    }

    fn is_str(&self, atom: &str, vars: &HashMap<String, String>) -> bool {
        let a = atom.trim();
        if a.starts_with('"') && a.ends_with('"') {
            return true;
        }
        let key = a.trim_start_matches('%').trim_start_matches('$').trim();
        vars.get(key).map(|t| is_string_type(t)).unwrap_or(false)
    }

    fn concat(&self, l: &str, r: &str) -> String {
        format!("ml_concat({}, {})", l, r)
    }

    fn call(&self, name: &str, args: &str, _vars: &HashMap<String, String>) -> Option<String> {
        match name {
            "len" => {
                let a = self.atom(args.trim(), _vars);
                Some(format!("(long long)(sizeof({}) / sizeof(({})[0]))", a, a))
            }
            "pi" => Some("M_PI".to_string()),
            "format_hm" => Some(format!("format_hm({})", args.trim())),
            "sqrt" | "asin" | "acos" => Some(format!("ml_dom({}({}), \"{}\")", name, args.trim(), name)),
            "floor" | "ceil" | "round" => {
                Some(format!("ml_to_i64({}({}), \"{}\")", name, args.trim(), name))
            }
            "abs" => Some(format!("fabs({})", args.trim())),
            _ => None,
        }
    }

    fn index(&self, arr: &str, idx: &str, ty: &str) -> String {
        if ty.contains("string") {
            format!("{}[{}]", arr, idx)
        } else {
            format!("(double){}[{}]", arr, idx)
        }
    }

    fn convert(&self, expr: &str, to: &str, _vars: &HashMap<String, String>) -> String {
        format!("{}{}", c_cast(to), expr)
    }

    fn negate(&self, x: &str) -> String {
        format!("-{}", x)
    }

    fn array_literal(&self, ty: &str, name: &str, elems: &[String]) -> Option<String> {
        let is_str = ty.contains("string");
        let decl = if is_str { "const char*" } else { "long long" };
        Some(format!(
            "  {} {}[] = {{ {} }};\n",
            decl,
            self.ident(name),
            elems.join(", ")
        ))
    }

    fn copy_array(&self, _ty: &str, name: &str, src: &str) -> Option<String> {
        Some(format!(
            "  memcpy({}, {}, sizeof {});\n",
            self.ident(name),
            self.ident(src),
            self.ident(name)
        ))
    }

    fn print_stmt(&self, arg: &str, vars: &HashMap<String, String>) -> String {
        let a = translate_expr(arg, vars, self);
        if self.is_str(arg, vars) {
            format!("  printf(\"%s\\n\", {});\n", a)
        } else if is_bool_type(arg, vars) {
            format!("  printf(\"%s\\n\", ({}) ? \"true\" : \"false\");\n", a)
        } else {
            format!("  print({});\n", a)
        }
    }

    fn type_decls(&self, defs: &[TypeDef]) -> String {
        let mut out = String::new();
        for def in defs {
            if !def.is_enum {
                let fields: Vec<String> = def
                    .fields
                    .iter()
                    .map(|(n, t)| format!("{} {};", c_type(t), n))
                    .collect();
                out.push_str(&format!(
                    "typedef struct {} {{ {} }} {};\n",
                    def.name,
                    fields.join(" "),
                    def.name
                ));
            } else {
                let mut members: Vec<String> = Vec::new();
                for (vi, (_variant, payload)) in def.variants.iter().enumerate() {
                    for (pi, p) in payload.iter().enumerate() {
                        members.push(format!("{} v{}_{};", c_type(p), vi, pi));
                    }
                }
                if members.is_empty() {
                    members.push("long long v0_;".to_string());
                }
                // Structure imbriquée plutôt que union : plusieurs variantes
                // peuvent être initialisées simultanément (initialiseurs
                // designés C) et l'ABI reste simple.
                out.push_str(&format!(
                    "typedef struct {} {{ long long tag; struct {{ {} }} u; }} {};\n",
                    def.name,
                    members.join(" "),
                    def.name
                ));
            }
        }
        out
    }

    fn struct_lit(&self, type_name: &str, fields: &[(String, String)]) -> Option<String> {
        let inits: Vec<String> = fields
            .iter()
            .map(|(f, v)| format!(".{} = {}", f, v))
            .collect();
        Some(format!("({}){{ {} }}", type_name, inits.join(", ")))
    }

    fn field_access(&self, target: &str, field: &str) -> Option<String> {
        Some(format!("{}.{}", target, field))
    }

    fn field_assign_stmt(&self, target: &str, field: &str, value: &str) -> Option<String> {
        let empty: HashMap<String, String> = HashMap::new();
        let t = self.atom(target, &empty);
        Some(format!("  {}.{} = {};\n", t, field, value))
    }

    fn index_assign_stmt(&self, arr: &str, idx: &str, val: &str) -> Option<String> {
        Some(format!("  {}[{}] = {};\n", arr, idx, val))
    }

    fn enum_construct(
        &self,
        defs: &[TypeDef],
        enum_name: &str,
        variant: &str,
        payload: &[String],
        ty: &str,
    ) -> Option<String> {
        let def = defs.iter().find(|d| d.name == enum_name && d.is_enum)?;
        let vi = def.variants.iter().position(|(v, _)| v == variant)?;
        let vp = def.variants[vi].1.clone();
        let mut init = format!(".tag = {}", vi);
        for (pi, value) in payload.iter().enumerate() {
            init.push_str(&format!(", .u.v{}_{} = {}", vi, pi, value));
        }
        let _ = vp;
        Some(format!("({}){{ {} }}", bare_type(ty), init))
    }

    fn phi_decl(&self, ty: &str, name: &str) -> Option<String> {
        let n = self.ident(name);
        let t = c_type(ty);
        if ty.contains("struct") || ty.contains("enum") || ty.trim_start().starts_with("array<") {
            Some(format!("  {} {};\n", t, n))
        } else if is_string_type(ty) {
            Some(format!("  const char* {} = 0;\n", n))
        } else {
            Some(format!("  {} {} = 0;\n", t, n))
        }
    }

    fn enum_test(&self, defs: &[TypeDef], line: &str) -> Option<String> {
        let line = line.trim().trim_end_matches(';');
        let rest = line.strip_prefix("test ")?;
        let (lhs, rhs) = rest.split_once(" = enum_match(")?;
        let result = lhs.trim();
        let close = rhs.rfind(") -> [")?;
        let args = &rhs[..close];
        let temps: Vec<String> = rhs[close + 6..]
            .trim_end_matches(']')
            .split(',')
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .collect();
        let (scrutinee, rest2) = args.split_once(", ")?;
        let (enum_name, variant) = rest2.rsplit_once('.')?;
        let enum_name = enum_name.trim();
        let variant = variant.trim();
        let def = defs.iter().find(|d| d.name == enum_name && d.is_enum)?;
        let vi = def.variants.iter().position(|(v, _)| v == variant)?;
        let vp = def.variants[vi].1.clone();
        let empty: HashMap<String, String> = HashMap::new();
        let scrutinee_c = self.atom(scrutinee.trim(), &empty);
        let result_c = self.ident(result.trim_start_matches('%').trim_start_matches('$'));
        let et_name = format!("__ml_et_{}", result_c);
        let mut out = String::new();
        out.push_str(&format!(
            "  {} {} = {};\n",
            c_type(&format!("enum {}", enum_name)),
            et_name,
            scrutinee_c
        ));
        for (pi, p) in vp.iter().enumerate() {
            let t = temps.get(pi).cloned().unwrap_or_default();
            let cname = self.ident(t.trim_start_matches('%').trim_start_matches('$'));
            out.push_str(&format!("  {} {};\n", c_type(p), cname));
        }
        out.push_str(&format!(
            "  bool {} = ({} .tag == {});\n",
            result_c, et_name, vi
        ));
        for (pi, _p) in vp.iter().enumerate() {
            let t = temps.get(pi).cloned().unwrap_or_default();
            let cname = self.ident(t.trim_start_matches('%').trim_start_matches('$'));
            out.push_str(&format!(
                "  if ({} .tag == {}) {{ {} = {} .u.v{}_{}; }}\n",
                et_name, vi, cname, et_name, vi, pi
            ));
        }
        let _ = vp;
        Some(out)
    }
}

// ---------------------------------------------------------------------------
// JS / navigateur + Node
// ---------------------------------------------------------------------------

pub struct JsBackend;

const JS_PRELUDE: &str = r#"function ml_g(v) {
  if (typeof v === "string") return v;
  if (typeof v === "boolean") return v ? "true" : "false";
  if (!isFinite(v)) return String(v);
  if (Object.is(v, -0)) v = 0;
  /* entiers : notation décimale simple (comme l'interpréteur et le backend C) */
  if (Number.isInteger(v) && Math.abs(v) < 1e15) return String(v);
  var abs = Math.abs(v);
  if (abs !== 0 && (abs >= 1e6 || abs < 1e-4)) {
    var exp = Math.floor(Math.log10(abs));
    var mant = Number((v / Math.pow(10, exp)).toFixed(5));
    if (mant >= 10) { mant = mant / 10; exp++; }
    var s = mant + "e" + (exp >= 0 ? "+" : "-") + String(Math.abs(exp)).padStart(2, "0");
    return s.replace(/\.0+e/, "e");
  }
  var r = Number(v.toPrecision(6)).toString();
  if (r.indexOf(".") >= 0) r = r.replace(/0+$/, "").replace(/\.$/, "");
  return r;
}
function ml_out(s) {
  if (typeof process !== "undefined" && process.stdout) { process.stdout.write(s + "\n"); }
  else { var el = document.getElementById("out"); if (el) { el.textContent += s + "\n"; } else { console.log(s); } }
}
function ml_print(v) {
  if (typeof v === "boolean") { ml_out(v ? "true" : "false"); return; }
  ml_out(typeof v === "string" ? v : ml_g(v));
}
/* builtins mathématiques (le backend C s'appuie sur math.h) */
var cos = Math.cos, sin = Math.sin, tan = Math.tan, atan = Math.atan, atan2 = Math.atan2,
    pow = Math.pow, abs = Math.abs, exp = Math.exp, log = Math.log, log2 = Math.log2,
    log10 = Math.log10, min = Math.min, max = Math.max;
/* NaN = erreur de domaine ; floor/ceil/round renvoient un i64 borné (comme l'interpréteur) */
function ml_dom(v, fn) { if (v !== v) throw new Error("'" + fn + "' is undefined (domain error)"); return v; }
function ml_to_i64(r, fn) {
  if (!(r >= -9223372036854775808 && r < 9223372036854775808)) throw new Error("'" + fn + "' result does not fit in i64");
  return r;
}
function sqrt(x) { return ml_dom(Math.sqrt(x), "sqrt"); }
function asin(x) { return ml_dom(Math.asin(x), "asin"); }
function acos(x) { return ml_dom(Math.acos(x), "acos"); }
function floor(x) { return ml_to_i64(Math.floor(x), "floor"); }
function ceil(x) { return ml_to_i64(Math.ceil(x), "ceil"); }
/* arrondi « half away from zero » comme Rust/C, pas Math.round (half up) */
function round(x) { return ml_to_i64(x < 0 ? -Math.round(-x) : Math.round(x), "round"); }
function fmod(a, b) { return a % b; }
function ml_concat(a, b) { return String(a) + String(b); }
function format_hm(minutes) {
  var m = ml_to_i64(Math.floor(minutes), "format_hm") % 1440;
  if (m < 0) m += 1440;
  var h = Math.floor(m / 60), mi = m % 60;
  function p2(n) { return (n < 10 ? "0" : "") + n; }
  return p2(h) + ":" + p2(mi);
}
/* builtins de chaînes (char_at / str_slice / str_contains — comme l'interpréteur) */
function char_at(s, i) {
  s = String(s); i = Math.trunc(i);
  if (i < 0 || i >= s.length) return "";
  return s.charAt(i);
}
function str_slice(s, a, b) {
  s = String(s); a = Math.max(0, Math.trunc(a)); b = Math.min(s.length, Math.trunc(b));
  if (b < a) return "";
  return s.substring(a, b);
}
function str_contains(h, n) { return String(h).indexOf(String(n)) >= 0; }
"#;

impl Backend for JsBackend {
    fn name(&self) -> &'static str {
        "js"
    }

    fn predeclares(&self) -> bool {
        true
    }

    fn prelude(&self) -> String {
        JS_PRELUDE.to_string()
    }

    fn fn_head(&self, f: &Func) -> String {
        let params: Vec<String> = f.params.iter().map(|(n, _)| n.clone()).collect();
        format!("function {}({}) {{\n", f.name, params.join(", "))
    }

    fn fn_open(&self, f: &Func, body: &str) -> String {
        let mut names: Vec<String> = Vec::new();
        let mut seen: HashSet<String> = HashSet::new();
        for (n, _) in &f.params {
            seen.insert(n.clone()); // les paramètres sont déjà définis par la signature
        }
        for line in body.lines() {
            let line = line.trim();
            if let Some(rest) = line.strip_prefix('%') {
                if let Some(eq) = rest.find('=') {
                    let lhs = rest[..eq].trim();
                    let n = lhs.split(':').next().unwrap_or("").trim().to_string();
                    let id = self.ident(&n);
                    if seen.insert(id.clone()) {
                        names.push(id);
                    }
                }
            } else if let Some(rest) = line.strip_prefix("let ") {
                let rest2 = rest.trim_start_matches("mut ").trim();
                let lhs = rest2.split_once('=').map(|(l, _)| l).unwrap_or(rest2);
                let n = lhs
                    .split(':')
                    .next()
                    .unwrap_or("")
                    .trim()
                    .trim_start_matches('$')
                    .to_string();
                let id = self.ident(&n);
                if seen.insert(id.clone()) {
                    names.push(id);
                }
            } else if let Some(rest) = line.strip_prefix('$') {
                let lhs = rest.split_once('=').map(|(l, _)| l).unwrap_or(rest);
                let n = lhs.trim().trim_start_matches('$').to_string();
                let id = self.ident(&n);
                if seen.insert(id.clone()) {
                    names.push(id);
                }
            }
        }
        let mut s = String::new();
        s.push_str("  var block = 0;\n");
        if !names.is_empty() {
            s.push_str(&format!("  var {} = undefined;\n", names.join(", ")));
        }
        s.push_str("  while (true) {\n    switch (block) {\n");
        s
    }

    fn fn_close(&self) -> String {
        "      default: return 0;\n    }\n  }\n}\n".to_string()
    }

    fn label(&self, block: &str) -> String {
        let n = block.strip_prefix("block").unwrap_or(block);
        format!("      case {}:", n)
    }

    fn jump(&self, block: &str) -> String {
        let n = block.strip_prefix("block").unwrap_or(block);
        format!("      block = {}; continue;\n", n)
    }

    fn branch(&self, cond: &str, a: &str, b: &str) -> String {
        let an = a.strip_prefix("block").unwrap_or(a);
        let bn = b.strip_prefix("block").unwrap_or(b);
        format!("      block = ({}) ? {} : {}; continue;\n", cond, an, bn)
    }

    fn return_stmt(&self, expr: &str) -> String {
        format!("      return {};\n", expr)
    }

    fn ident(&self, name: &str) -> String {
        if name.chars().all(|c| c.is_ascii_digit()) {
            format!("t{}", name)
        } else {
            name.to_string()
        }
    }

    fn decl(&self, _ty: &str, name: &str, init: &str) -> String {
        format!("  var {} = {};\n", self.ident(name), init)
    }

    fn assign(&self, _ty: &str, name: &str, expr: &str) -> String {
        format!("  {} = {};\n", self.ident(name), expr)
    }

    fn atom(&self, atom: &str, _vars: &HashMap<String, String>) -> String {
        let atom = atom.trim();
        if let Some(num) = atom.strip_prefix('%') {
            return self.ident(num.trim());
        }
        if let Some(var) = atom.strip_prefix('$') {
            return var.trim().to_string();
        }
        match atom {
            "inf" => "Infinity".to_string(),
            "-inf" => "(-Infinity)".to_string(),
            _ => atom.to_string(),
        }
    }

    fn is_str(&self, atom: &str, _vars: &HashMap<String, String>) -> bool {
        let a = atom.trim();
        a.starts_with('"') && a.ends_with('"')
    }

    fn concat(&self, l: &str, r: &str) -> String {
        format!("ml_concat({}, {})", l, r)
    }

    fn call(&self, name: &str, args: &str, _vars: &HashMap<String, String>) -> Option<String> {
        match name {
            "len" => Some(format!("{}.length", args.trim())),
            "pi" => Some("Math.PI".to_string()),
            "format_hm" => Some(format!("format_hm({})", args.trim())),
            _ => None,
        }
    }

    fn index(&self, arr: &str, idx: &str, _ty: &str) -> String {
        format!("{}[{}]", arr, idx)
    }

    fn convert(&self, expr: &str, to: &str, _vars: &HashMap<String, String>) -> String {
        match to.trim() {
            "bool" => format!("!!{}", expr),
            "f64" | "f32" | "float" | "double" | "f" => expr.to_string(),
            "i8" | "i16" | "i32" | "i64" | "usize" | "isize" | "u8" | "u16" | "u32" | "u64"
            | "i" | "u" => format!("Math.trunc({})", expr),
            _ => expr.to_string(),
        }
    }

    fn negate(&self, x: &str) -> String {
        format!("-{}", x)
    }

    fn array_literal(&self, _ty: &str, name: &str, elems: &[String]) -> Option<String> {
        Some(format!(
            "  var {} = [{}];\n",
            self.ident(name),
            elems.join(", ")
        ))
    }

    fn copy_array(&self, _ty: &str, name: &str, src: &str) -> Option<String> {
        Some(format!("  {} = {};\n", self.ident(name), self.ident(src)))
    }

    fn print_stmt(&self, arg: &str, vars: &HashMap<String, String>) -> String {
        let a = translate_expr(arg, vars, self);
        format!("  ml_print({});\n", a)
    }

    fn type_decls(&self, _defs: &[TypeDef]) -> String {
        String::new()
    }

    fn struct_lit(&self, _type_name: &str, fields: &[(String, String)]) -> Option<String> {
        let body = fields
            .iter()
            .map(|(f, v)| format!("{}: {}", f, v))
            .collect::<Vec<_>>()
            .join(", ");
        Some(format!("({{ {} }})", body))
    }

    fn field_access(&self, target: &str, field: &str) -> Option<String> {
        Some(format!("{}.{}", target, field))
    }

    fn field_assign_stmt(&self, target: &str, field: &str, value: &str) -> Option<String> {
        let empty: HashMap<String, String> = HashMap::new();
        let t = self.atom(target, &empty);
        Some(format!("  {}.{} = {};\n", t, field, value))
    }

    fn index_assign_stmt(&self, arr: &str, idx: &str, val: &str) -> Option<String> {
        Some(format!("  {}[{}] = {};\n", arr, idx, val))
    }

    fn enum_construct(
        &self,
        _defs: &[TypeDef],
        _enum_name: &str,
        variant: &str,
        payload: &[String],
        _ty: &str,
    ) -> Option<String> {
        Some(format!(
            "({{ __tag: \"{}\", __payload: [{}] }})",
            variant,
            payload.join(", ")
        ))
    }

    fn enum_test(&self, defs: &[TypeDef], line: &str) -> Option<String> {
        let line = line.trim().trim_end_matches(';');
        let rest = line.strip_prefix("test ")?;
        let (lhs, rhs) = rest.split_once(" = enum_match(")?;
        let result = lhs.trim();
        let close = rhs.rfind(") -> [")?;
        let args = &rhs[..close];
        let temps: Vec<String> = rhs[close + 6..]
            .trim_end_matches(']')
            .split(',')
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .collect();
        let (scrutinee, rest2) = args.split_once(", ")?;
        let (enum_name, variant) = rest2.rsplit_once('.')?;
        let enum_name = enum_name.trim();
        let variant = variant.trim();
        let def = defs.iter().find(|d| d.name == enum_name && d.is_enum)?;
        let (vi, vp) = def.variants.iter().find(|(v, _)| v == variant)?;
        let empty: HashMap<String, String> = HashMap::new();
        let scrutinee_js = self.atom(scrutinee.trim(), &empty);
        let result_js = self.ident(result.trim_start_matches('%').trim_start_matches('$'));
        let et_name = format!("__ml_et_{}", result_js);
        let mut out = String::new();
        out.push_str(&format!("  var {} = {};\n", et_name, scrutinee_js));
        for (pi, _p) in vp.iter().enumerate() {
            let t = temps.get(pi).cloned().unwrap_or_default();
            let cname = self.ident(t.trim_start_matches('%').trim_start_matches('$'));
            out.push_str(&format!("  var {};\n", cname));
        }
        out.push_str(&format!(
            "  {} = ({} .__tag === \"{}\");\n",
            result_js, et_name, variant
        ));
        for (pi, _p) in vp.iter().enumerate() {
            let t = temps.get(pi).cloned().unwrap_or_default();
            let cname = self.ident(t.trim_start_matches('%').trim_start_matches('$'));
            out.push_str(&format!(
                "  if ({} .__tag === \"{}\") {{ {} = {} .__payload[{}]; }}\n",
                et_name, variant, cname, et_name, pi
            ));
        }
        let _ = vi;
        Some(out)
    }
}

// ---------------------------------------------------------------------------
// Rust / natif (rustc) — binaire unique, Linux et compatible Windows/macOS
// avec le même toolchain. Aucune dépendance externe.
// ---------------------------------------------------------------------------

pub struct RsBackend {
    arm_open: std::cell::Cell<bool>,
    /// signatures des fonctions utilisateur : nom -> types des paramètres
    sigs: HashMap<String, Vec<String>>,
    /// définitions de types (struct/enum) du MIR courant : Rust exige une
    /// valeur initiale pour chaque variable, il n'y a pas de "zéro" générique.
    defs: Vec<TypeDef>,
}

impl RsBackend {
    pub fn new() -> Self {
        RsBackend {
            arm_open: std::cell::Cell::new(false),
            sigs: HashMap::new(),
            defs: Vec::new(),
        }
    }

    pub fn set_defs(&mut self, defs: &[TypeDef]) {
        self.defs = defs.to_vec();
    }

    fn find_def(&self, name: &str) -> Option<&TypeDef> {
        self.defs.iter().find(|d| d.name == name)
    }

    /// Enregistre les signatures (nom -> paramètres) pour la coercition
    /// des arguments aux appels (entier <-> flottant, chaîne).
    pub fn set_sigs(&mut self, mir: &str) {
        let mut map: HashMap<String, Vec<String>> = HashMap::new();
        for line in mir.lines() {
            let t = line.trim();
            if !t.starts_with("fn ") {
                continue;
            }
            let rest = t[3..].trim();
            let name = rest.split('(').next().unwrap_or("").trim().to_string();
            let Some(paren) = rest.find('(') else { continue };
            let inside = &rest[paren + 1..];
            let inside = inside.split(')').next().unwrap_or("");
            let params: Vec<String> = if inside.trim().is_empty() {
                vec![]
            } else {
                inside
                    .split(',')
                    .map(|p| {
                        p.split_once(':')
                            .map(|(_, ty)| ty.trim().to_string())
                            .unwrap_or_else(|| "i64".to_string())
                    })
                    .collect()
            };
            map.insert(name, params);
        }
        self.sigs = map;
    }
}

fn rs_type(t: &str) -> &'static str {
    let t = t.trim();
    if t == "string" || t == "&string" {
        return "String";
    }
    match t {
        "f32" | "f64" | "float" | "double" | "f" => "f64",
        "bool" => "bool",
        _ if t.starts_with("array<") => {
            let inner = &t[t.find('<').unwrap() + 1..t.rfind('>').unwrap()];
            if inner.trim() == "string" {
                "Vec<String>"
            } else {
                "Vec<i64>"
            }
        }
        _ => "i64",
    }
}

/// Type Rust d'un champ MIR (string -> String, array<T> -> Vec<...>,
/// struct/enum X -> X). Un nom nu (sans le préfixe `struct `/`enum `) qui
/// correspond à un type utilisateur connu est aussi déplié : sinon il serait
/// mal mappé sur `i64` (bug : `inner: Inner` devenait `i64` et le code non
/// compilable — E0308).
fn rs_field_type(t: &str, defs: &[TypeDef]) -> String {
    let t = t.trim();
    if t.starts_with("array<") {
        let inner = &t[t.find('<').unwrap() + 1..t.rfind('>').unwrap()];
        return format!("Vec<{}>", rs_field_type(inner, defs));
    }
    let bare = bare_type(t);
    match bare {
        "string" => "String".to_string(),
        "bool" => "bool".to_string(),
        "f32" | "f64" | "float" | "double" | "f" => "f64".to_string(),
        _ if t.starts_with("struct ") || t.starts_with("enum ") => bare.to_string(),
        _ if defs.iter().any(|d| d.name == bare) => bare.to_string(),
        _ => "i64".to_string(),
    }
}

/// Un type est `Copy` en Rust si tous ses champs/charges le sont (pas de String,
/// pas de tableau) : utile pour les affectations MIR qui copient une valeur.
fn rs_is_copyable(t: &str, defs: &[TypeDef]) -> bool {
    let t = t.trim();
    match t {
        "i64" | "f64" | "bool" | "i32" | "i16" | "i8" | "u64" | "u32" | "u16" | "u8" => true,
        "string" | "&string" => false,
        _ if t.starts_with("array<") => false,
        _ => {
            if let Some(inner) = t.strip_prefix("struct ").or_else(|| t.strip_prefix("enum ")) {
                let name = inner.trim();
                let Some(def) = defs.iter().find(|d| d.name == name) else {
                    return false;
                };
                if def.is_enum {
                    def.variants
                        .iter()
                        .all(|(_, p)| p.iter().all(|pt| rs_is_copyable(pt, defs)))
                } else {
                    def.fields.iter().all(|(_, ft)| rs_is_copyable(ft, defs))
                }
            } else {
                false
            }
        }
    }
}

/// Type Rust d'un type MIR, en dépliant `struct X` / `enum X` -> `X`.
fn rs_type_s(t: &str) -> String {
    let t = t.trim();
    if let Some(inner) = t.strip_prefix("struct ").or_else(|| t.strip_prefix("enum ")) {
        return inner.trim().to_string();
    }
    rs_type(t).to_string()
}

fn rs_is_user(t: &str) -> bool {
    let t = t.trim();
    t.starts_with("struct ") || t.starts_with("enum ")
}

/// Valeur initiale d'un type (Rust exige une valeur à la déclaration).
fn rs_default_value(b: &RsBackend, ty: &str) -> String {
    let t = ty.trim();
    if let Some(def) = b.find_def(bare_type(t)) {
        if def.is_enum {
            let (v, p) = &def.variants[0];
            if p.is_empty() {
                return format!("{}::{}", def.name, v);
            }
            let args: Vec<String> = p.iter().map(|pt| rs_default_value(b, pt)).collect();
            return format!("{}::{}({})", def.name, v, args.join(", "));
        }
        let fields: Vec<String> = def
            .fields
            .iter()
            .map(|(f, ft)| format!("{}: {}", f, rs_default_value(b, ft)))
            .collect();
        return format!("{} {{ {} }}", def.name, fields.join(", "));
    }
    let rt = rs_type_s(t);
    match rt.as_str() {
        "String" => "String::new()".to_string(),
        "bool" => "false".to_string(),
        _ if rt.starts_with("Vec<") => "Vec::new()".to_string(),
        "f64" => "0.0".to_string(),
        _ => "0".to_string(),
    }
}

/// Temps produits par les lignes `test N = enum_match(...) -> [t1, ...]` :
/// le résultat est un booléen, les payloads ont les types des charges utiles.
fn collect_test_temps(body: &str, defs: &[TypeDef]) -> Vec<(String, String)> {
    let mut out: Vec<(String, String)> = Vec::new();
    for line in body.lines() {
        let t = line.trim();
        let Some(rest) = t.strip_prefix("test ") else { continue };
        let Some((lhs, rhs)) = rest.split_once(" = enum_match(") else { continue };
        let result = lhs.trim();
        let Some(close) = rhs.rfind(") -> [") else { continue };
        let args = &rhs[..close];
        let Some((_scr, tail)) = args.split_once(", ") else { continue };
        let Some((enum_name, variant)) = tail.rsplit_once('.') else { continue };
        let def = match defs.iter().find(|d| d.name == enum_name.trim() && d.is_enum) {
            Some(d) => d,
            None => continue,
        };
        let vp = match def.variants.iter().find(|(v, _)| v == variant.trim()) {
            Some((_, p)) => p,
            None => continue,
        };
        let temps: Vec<String> = rhs[close + 6..]
            .trim_end_matches(']')
            .split(',')
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .collect();
        out.push((result.trim_start_matches('%').trim_start_matches('$').to_string(), "bool".to_string()));
        for (pi, tmp) in temps.iter().enumerate() {
            let ty = vp.get(pi).cloned().unwrap_or_else(|| "i64".to_string());
            out.push((tmp.trim_start_matches('%').trim_start_matches('$').to_string(), ty));
        }
    }
    out
}

fn rs_is_float(t: &str) -> bool {
    matches!(t.trim(), "f32" | "f64" | "float" | "double" | "f")
}

fn rs_is_string(t: &str) -> bool {
    let t = t.trim();
    t == "string" || t == "&string" || t.starts_with("array<string")
}

fn rs_is_bool(t: &str) -> bool {
    t.trim() == "bool"
}

fn rs_is_array(t: &str) -> bool {
    t.trim().starts_with("array<")
}

const RS_KEYWORDS: &[&str] = &[
    "as", "break", "const", "continue", "crate", "dyn", "else", "enum", "extern", "false",
    "fn", "for", "if", "impl", "in", "let", "loop", "match", "mod", "move", "mut", "pub",
    "ref", "return", "self", "Self", "static", "struct", "super", "trait", "true", "type",
    "unsafe", "use", "where", "while", "async", "await", "abstract", "become", "box", "do",
    "final", "macro", "override", "priv", "typeof", "unsized", "virtual", "yield", "try",
];

/// Identifiant Rust : préfixe `t` pour les noms numériques (temps MIR %0) et
/// `r` pour les mots-clés.
fn rs_ident(name: &str) -> String {
    if name.chars().all(|c| c.is_ascii_digit()) {
        return format!("t{name}");
    }
    if RS_KEYWORDS.contains(&name) {
        return format!("r{name}");
    }
    name.to_string()
}

/// Type d'une expression MIR non annotée (inférence locale).
fn infer_type(expr: &str, types: &HashMap<String, String>) -> String {
    let e = expr.trim();
    if let Some(rest) = e.strip_prefix("convert ") {
        if let Some(pos) = rest.find(" to ") {
            return rest[pos + 4..].trim().to_string();
        }
    }
    if let Some(inner) = e.strip_prefix("NEGATE(") {
        if let Some(inner) = inner.strip_suffix(')') {
            return infer_type(inner, types);
        }
    }
    // atome : préfixe de temporaire/variable (%0, $x) ou littéral/nom
    let (prefix, rest) = if let Some(r) = e.trim().strip_prefix('%') {
        ("%", r.trim())
    } else if let Some(r) = e.trim().strip_prefix('$') {
        ("$", r.trim())
    } else {
        ("", e.trim())
    };
    if !prefix.is_empty() && !rest.chars().any(|c| "+-*/%<>=!( )".contains(c)) {
        if let Some(t) = types.get(rest) {
            return t.clone();
        }
        return if rest.contains('.') { "f64".to_string() } else { "i64".to_string() };
    }
    let is_atom = !e.chars().any(|c| "+-*/<>=!( )".contains(c));
    if is_atom {
        let key = e.trim_start_matches('%').trim_start_matches('$').trim();
        if key == "pi" {
            return "f64".to_string();
        }
        if let Some(t) = types.get(key) {
            return t.clone();
        }
        return if e.contains('.') { "f64".to_string() } else { "i64".to_string() };
    }
    if let Some(idx) = e.strip_prefix("index ") {
        let parts: Vec<&str> = idx.splitn(2, ',').collect();
        if parts.len() == 2 {
            let arr = parts[0].trim();
            let key = arr.trim_start_matches('%').trim_start_matches('$').trim();
            if let Some(t) = types.get(key) {
                if let Some(inner) = t.trim().strip_prefix("array<") {
                    if let Some(close) = inner.rfind('>') {
                        return inner[..close].trim().to_string();
                    }
                }
            }
        }
        return "i64".to_string();
    }
    if let Some(call) = e.strip_prefix("call ") {
        let fname = call.split('(').next().unwrap_or("").trim();
        return match fname {
            "len" => "i64".to_string(),
            "format_hm" => "string".to_string(),
            "pi" => "f64".to_string(),
            _ => "i64".to_string(),
        };
    }
    for op in [
        "LESSEQUAL", "GREATEREQUAL", "NOTEQUAL", "EQUAL", "LESS", "GREATER",
    ] {
        if let Some(i) = find_op(e, op) {
            let before = e[..i].chars().next_back().unwrap_or(' ');
            let after = e[i + op.len()..].chars().next();
            let ok_b = !(before.is_alphanumeric() || before == '_');
            let ok_a = after.map(|c| !(c.is_alphanumeric() || c == '_')).unwrap_or(true);
            if ok_b && ok_a {
                return "bool".to_string();
            }
        }
    }
    for (op, _) in OPS {
        if let Some(i) = find_op(e, op) {
            let l = infer_type(e[..i].trim(), types);
            let r = infer_type(e[i + op.len()..].trim(), types);
            if rs_is_float(&l) || rs_is_float(&r) {
                return "f64".to_string();
            }
            if l == "bool" || r == "bool" {
                return "bool".to_string();
            }
            return "i64".to_string();
        }
    }
    if e.contains('.') {
        return "f64".to_string();
    }
    "i64".to_string()
}

/// Collecte nom -> type (dans l'ordre d'apparition) et les variables mutables,
/// y compris les affectations sans annotation (`%1 = convert 0 to i64;`).
fn rs_collect(f: &Func) -> (Vec<(String, String)>, HashSet<String>) {
    let mut order: Vec<String> = Vec::new();
    let mut types: HashMap<String, String> = HashMap::new();
    let mut mutable: HashSet<String> = HashSet::new();
    for (n, t) in &f.params {
        if !types.contains_key(n) {
            order.push(n.clone());
        }
        types.insert(n.clone(), t.clone());
    }
    for raw in f.body.lines() {
        let line = raw.trim();
        if line.is_empty() {
            continue;
        }
        let (lhs, expr, _typed, is_let) = if let Some(rest) = line.strip_prefix("let ") {
            let r = rest.trim_start_matches("mut ").trim();
            let (lhs, expr) = r.split_once('=').unwrap_or((r, "0"));
            (lhs, expr, true, true)
        } else if let Some(rest) = line.strip_prefix('$') {
            let rest = rest.trim_end_matches(';').trim();
            let (lhs, expr) = rest.split_once('=').unwrap_or((rest, "0"));
            (lhs, expr, false, false)
        } else if let Some(rest) = line.strip_prefix('%') {
            let rest = rest.trim_end_matches(';').trim();
            let (lhs, expr) = rest.split_once('=').unwrap_or((rest, "0"));
            (lhs, expr, false, false)
        } else {
            continue;
        };
        let raw = lhs.trim();
        let (n, t, typed) = if let Some((n, t)) = raw.split_once(':') {
            (
                n.trim().trim_start_matches('$').to_string(),
                t.trim().to_string(),
                true,
            )
        } else {
            (
                raw.trim_start_matches('$').to_string(),
                infer_type(expr.trim(), &types),
                false,
            )
        };
        if !types.contains_key(&n) {
            order.push(n.clone());
            types.insert(n.clone(), t);
        } else if typed {
            // redéclaration typée : le type explicite fait foi
            types.insert(n.clone(), t);
        }
        if (!typed && !is_let) || (is_let && line.trim_start().starts_with("let mut")) {
            mutable.insert(n);
        }
    }
    let list: Vec<(String, String)> = order
        .into_iter()
        .map(|n| (n.clone(), types.remove(&n).unwrap_or_else(|| "i64".to_string())))
        .collect();
    (list, mutable)
}

impl Backend for RsBackend {
    fn name(&self) -> &'static str {
        "rust"
    }

    fn prelude(&self) -> String {
        r#"#![allow(unused_variables, unused_assignments, dead_code, unused_mut)]
fn ml_into_string<T: AsRef<str>>(x: &T) -> String {
    x.as_ref().to_string()
}
fn ml_concat<A: AsRef<str>, B: AsRef<str>>(l: A, r: B) -> String {
    format!("{}{}", l.as_ref(), r.as_ref())
}
fn ml_print_str<S: AsRef<str>>(s: &S) {
    println!("{}", s.as_ref());
}
fn ml_print_bool(b: bool) {
    println!("{}", b);
}
fn ml_print_i64(v: i64) {
    println!("{}", v);
}
fn ml_print_f64(v: f64) {
    // affiche comme l'interpréteur (Display Rust, pas de notation scientifique)
    println!("{}", v);
}
trait MLLen {
    fn ml_len(&self) -> i64;
}
impl MLLen for str {
    fn ml_len(&self) -> i64 {
        self.chars().count() as i64
    }
}
impl MLLen for String {
    fn ml_len(&self) -> i64 {
        self.chars().count() as i64
    }
}
impl<T> MLLen for Vec<T> {
    fn ml_len(&self) -> i64 {
        self.len() as i64
    }
}
impl<T: MLLen + ?Sized> MLLen for &T {
    fn ml_len(&self) -> i64 {
        (**self).ml_len()
    }
}
fn ml_len_arg<T: MLLen + ?Sized>(x: &T) -> i64 {
    x.ml_len()
}
fn char_at<S: AsRef<str>>(s: S, i: i64) -> String {
    if i < 0 {
        return String::new();
    }
    s.as_ref().chars().nth(i as usize).map(|c| c.to_string()).unwrap_or_default()
}
fn str_slice<S: AsRef<str>>(s: S, a: i64, b: i64) -> String {
    let a = a.max(0) as usize;
    let b = b.max(0) as usize;
    if b <= a {
        return String::new();
    }
    s.as_ref().chars().skip(a).take(b - a).collect()
}
fn str_contains<H: AsRef<str>, N: AsRef<str>>(h: H, n: N) -> bool {
    h.as_ref().contains(n.as_ref())
}
fn format_hm(minutes: f64) -> String {
    let m = (ml_to_i64(minutes.floor(), "format_hm") as i64).rem_euclid(1440);
    format!("{:02}:{:02}", m / 60, m % 60)
}
// builtins mathématiques (le backend C s'appuie sur math.h, JS sur Math.*)
fn cos<T: Into<f64>>(x: T) -> f64 {
    f64::cos(x.into())
}
fn sin<T: Into<f64>>(x: T) -> f64 {
    f64::sin(x.into())
}
fn tan<T: Into<f64>>(x: T) -> f64 {
    f64::tan(x.into())
}
fn ml_dom(v: f64, name: &str) -> f64 {
    if v.is_nan() {
        eprintln!("error: '{}' is undefined (domain error)", name);
        std::process::exit(1);
    }
    v
}
fn ml_to_i64(r: f64, name: &str) -> f64 {
    if !(r >= -9_223_372_036_854_775_808.0 && r < 9_223_372_036_854_775_808.0) {
        eprintln!("error: '{}' result does not fit in i64", name);
        std::process::exit(1);
    }
    r
}
fn acos<T: Into<f64>>(x: T) -> f64 {
    ml_dom(f64::acos(x.into()), "acos")
}
fn asin<T: Into<f64>>(x: T) -> f64 {
    ml_dom(f64::asin(x.into()), "asin")
}
fn atan<T: Into<f64>>(x: T) -> f64 {
    f64::atan(x.into())
}
fn atan2<T: Into<f64>, U: Into<f64>>(y: T, x: U) -> f64 {
    f64::atan2(y.into(), x.into())
}
fn sqrt<T: Into<f64>>(x: T) -> f64 {
    ml_dom(f64::sqrt(x.into()), "sqrt")
}
fn pow<T: Into<f64>, U: Into<f64>>(a: T, b: U) -> f64 {
    f64::powf(a.into(), b.into())
}
fn floor<T: Into<f64>>(x: T) -> f64 {
    ml_to_i64(f64::floor(x.into()), "floor")
}
fn ceil<T: Into<f64>>(x: T) -> f64 {
    ml_to_i64(f64::ceil(x.into()), "ceil")
}
fn round<T: Into<f64>>(x: T) -> f64 {
    ml_to_i64(f64::round(x.into()), "round")
}
fn abs<T: Into<f64>>(x: T) -> f64 {
    f64::abs(x.into())
}
fn exp<T: Into<f64>>(x: T) -> f64 {
    f64::exp(x.into())
}
fn log<T: Into<f64>>(x: T) -> f64 {
    f64::ln(x.into())
}
fn log2<T: Into<f64>>(x: T) -> f64 {
    f64::log2(x.into())
}
fn log10<T: Into<f64>>(x: T) -> f64 {
    f64::log10(x.into())
}
fn fmod<T: Into<f64>, U: Into<f64>>(a: T, b: U) -> f64 {
    a.into() % b.into()
}
fn min<T: Into<f64>, U: Into<f64>>(a: T, b: U) -> f64 {
    a.into().min(b.into())
}
fn max<T: Into<f64>, U: Into<f64>>(a: T, b: U) -> f64 {
    a.into().max(b.into())
}
"#
        .to_string()
    }

    fn predeclares(&self) -> bool {
        true
    }

    fn ident(&self, name: &str) -> String {
        rs_ident(name)
    }

    fn fn_head(&self, f: &Func) -> String {
        let name = if f.name == "main" { "mathlog_main".to_string() } else { f.name.clone() };
        let params: Vec<String> = f
            .params
            .iter()
            .map(|(n, t)| format!("{}: {}", rs_ident(n), rs_type_s(t)))
            .collect();
        let ret = if f.void { "()".to_string() } else { rs_type_s(&f.ret) };
        format!("fn {}({}) -> {} {{\n", name, params.join(", "), ret)
    }

    fn fn_open(&self, f: &Func, _body: &str) -> String {
        let (mut list, _mutable) = rs_collect(f);
        // les temps produits par enum_match n'apparaissent dans le corps QUE
        // dans les lignes `test` : ils doivent être prédéclarés ici aussi.
        let known: HashSet<String> = list.iter().map(|(n, _)| n.clone()).collect();
        for (n, t) in collect_test_temps(&f.body, &self.defs) {
            if !known.contains(&n) {
                list.push((n, t));
            }
        }
        let params: HashSet<&str> = f.params.iter().map(|(n, _)| n.as_str()).collect();
        let mut s = String::new();
        let state = f.body.contains("jump ") || f.body.contains("branch ");
        s.push_str(&format!("  {}block: i64 = 0;\n", if state { "let mut " } else { "let " }));
        for (n, t) in &list {
            if params.contains(n.as_str()) {
                continue; // déjà déclaré par les paramètres
            }
            let ty = rs_type_s(t);
            let init = if rs_is_user(t) {
                rs_default_value(self, t)
            } else {
                match ty.as_str() {
                    "String" => "String::new()".to_string(),
                    "bool" => "false".to_string(),
                    _ if ty.starts_with("Vec<") => "Vec::new()".to_string(),
                    "f64" => "0.0".to_string(),
                    _ => "0".to_string(),
                }
            };
            // tout est mutable : les déclarations MIR sont émises en affectation
            s.push_str(&format!("  let mut {}: {} = {};\n", rs_ident(n), ty, init));
        }
        // pas de goto en Rust : machine à états (comme le backend JS)
        self.arm_open.set(false);
        s.push_str("  loop {\n");
        s
    }

    fn fn_close(&self) -> String {
        let mut s = String::new();
        if self.arm_open.get() {
            s.push_str("    }\n");
        }
        s.push_str("    break;\n  }\n  0\n}\n");
        s
    }

    fn label(&self, block: &str) -> String {
        let n = block.strip_prefix("block").unwrap_or(block);
        let mut s = String::new();
        if self.arm_open.get() {
            s.push_str("    }\n"); // ferme le bras précédent
        }
        self.arm_open.set(true);
        s.push_str(&format!("    if block == {} {{\n", n));
        s
    }

    fn jump(&self, block: &str) -> String {
        let n = block.strip_prefix("block").unwrap_or(block);
        format!("      block = {}; continue;\n", n)
    }

    fn branch(&self, cond: &str, a: &str, b: &str) -> String {
        let an = a.strip_prefix("block").unwrap_or(a);
        let bn = b.strip_prefix("block").unwrap_or(b);
        format!(
            "      if {} {{\n        block = {};\n      }} else {{\n        block = {};\n      }}\n      continue;\n",
            cond, an, bn
        )
    }

    fn return_stmt(&self, expr: &str) -> String {
        format!("      return {};\n", expr)
    }

    fn return_typed(&self, ty: &str, expr: &str) -> String {
        if rs_is_string(ty) {
            format!("      return ml_into_string(&{});\n", expr)
        } else {
            format!("      return {};\n", expr)
        }
    }

    fn return_void(&self, _ret: &str, void: bool) -> String {
        if void {
            // fonction void : `return;` nu (le MIR peut émettre `return 0;` de secours)
            "      return;\n".to_string()
        } else if rs_is_bool(_ret) {
            "      return false;\n".to_string()
        } else if rs_is_string(_ret) {
            "      return String::new();\n".to_string()
        } else if rs_is_array(_ret) {
            "      return Vec::new();\n".to_string()
        } else if rs_is_float(_ret) {
            "      return 0.0;\n".to_string()
        } else {
            "      return 0;\n".to_string()
        }
    }

    fn return_in(&self, ty: &str, void: bool, expr: &str) -> String {
        if void {
            // fonction void : une valeur de retour MIR est ignorée
            "      return;\n".to_string()
        } else {
            self.return_typed(ty, expr)
        }
    }

    fn fn_close_typed(&self, ret: &str, void: bool) -> String {
        let mut s = String::new();
        if self.arm_open.get() {
            s.push_str("    }\n");
        }
        s.push_str("    break;\n  }\n");
        if void {
            s.push_str("}\n");
            return s;
        }
        let tail = if rs_is_bool(ret) {
            "false"
        } else if rs_is_string(ret) {
            "String::new()"
        } else if rs_is_array(ret) {
            "Vec::new()"
        } else if rs_is_float(ret) {
            "0.0"
        } else {
            "0"
        };
        s.push_str(&format!("  {}\n}}\n", tail));
        s
    }

    fn decl(&self, ty: &str, name: &str, init: &str) -> String {
        // tout est prédéclaré dans fn_open : `decl` devient une affectation
        let n = self.ident(name);
        let t = ty.trim();
        if rs_is_user(t) {
            format!("  {} = {};\n", n, init)
        } else if rs_is_string(t) {
            format!("  {} = ml_into_string(&{});\n", n, init)
        } else if rs_is_array(t) || rs_is_bool(t) {
            format!("  {} = {};\n", n, init)
        } else if rs_is_float(t) {
            format!("  {} = ({}) as f64;\n", n, init)
        } else {
            format!("  {} = ({}) as i64;\n", n, init)
        }
    }

    fn assign(&self, ty: &str, name: &str, expr: &str) -> String {
        let n = self.ident(name);
        let t = ty.trim();
        if rs_is_user(t) {
            format!("  {} = {};\n", n, expr)
        } else if rs_is_string(t) {
            format!("  {} = ml_into_string(&{});\n", n, expr)
        } else if rs_is_array(t) || rs_is_bool(t) {
            format!("  {} = {};\n", n, expr)
        } else if rs_is_float(t) {
            format!("  {} = ({}) as f64;\n", n, expr)
        } else {
            format!("  {} = ({}) as i64;\n", n, expr)
        }
    }

    fn atom(&self, atom: &str, _vars: &HashMap<String, String>) -> String {
        let atom = atom.trim();
        if let Some(num) = atom.strip_prefix('%') {
            return self.ident(num.trim());
        }
        if let Some(var) = atom.strip_prefix('$') {
            return self.ident(var.trim());
        }
        match atom {
            "inf" => "f64::INFINITY".to_string(),
            "-inf" => "f64::NEG_INFINITY".to_string(),
            "NaN" => "f64::NAN".to_string(),
            _ => atom.to_string(),
        }
    }

    fn is_str(&self, atom: &str, vars: &HashMap<String, String>) -> bool {
        let a = atom.trim();
        if a.starts_with('"') && a.ends_with('"') {
            return true;
        }
        let key = a.trim_start_matches('%').trim_start_matches('$').trim();
        vars.get(key).map(|t| rs_is_string(t)).unwrap_or(false)
    }

    fn concat(&self, l: &str, r: &str) -> String {
        format!("ml_concat(&{}, &{})", l, r)
    }

    fn call(&self, name: &str, args: &str, vars: &HashMap<String, String>) -> Option<String> {
        match name {
            "len" => Some(format!("ml_len_arg(&{})", args.trim())),
            "pi" => Some("std::f64::consts::PI".to_string()),
            "format_hm" => Some(format!("format_hm({})", args.trim())),
            _ => self.call_user(name, args, vars),
        }
    }

    fn call_user(
        &self,
        name: &str,
        args: &str,
        vars: &HashMap<String, String>,
    ) -> Option<String> {
        // les arguments de chaîne (littéraux ou variables string) doivent être
        // convertis en String : les paramètres Rust sont typés String
        let parts = split_args(args);
        let params = self.sigs.get(name).cloned().unwrap_or_default();
        let mut out: Vec<String> = Vec::new();
        for (i, a) in parts.iter().enumerate() {
            let a = a.trim();
            let key = a.trim_start_matches('%').trim_start_matches('$').trim();
            let a_ty = if a.starts_with('"') && a.ends_with('"') {
                "string".to_string()
            } else {
                vars.get(key).cloned().unwrap_or_else(|| {
                    if a.contains('.') {
                        "f64".to_string()
                    } else {
                        "i64".to_string()
                    }
                })
            };
            let is_str = a_ty == "string" || (a.starts_with('"') && a.ends_with('"'));
            // coercition vers le type du paramètre (entier <-> flottant)
            if let Some(p) = params.get(i) {
                if rs_is_float(p) && !rs_is_float(&a_ty) && !is_str {
                    out.push(format!("({}) as f64", a));
                    continue;
                }
                if !rs_is_float(p) && rs_is_float(&a_ty) && !is_str {
                    out.push(format!("({}) as i64", a));
                    continue;
                }
            }
            if is_str {
                out.push(format!("ml_into_string(&{})", a));
            } else {
                out.push(a.to_string());
            }
        }
        Some(format!("{}({})", name, out.join(", ")))
    }

    fn index(&self, arr: &str, idx: &str, ty: &str) -> String {
        if rs_is_string(ty) {
            // tableau de chaînes : clone pour éviter une sortie de valeur
            format!("{}.clone()", format!("{}[{1} as usize]", arr, idx))
        } else {
            format!("{}[{1} as usize]", arr, idx)
        }
    }

    fn convert(&self, expr: &str, to: &str, _vars: &HashMap<String, String>) -> String {
        match to.trim() {
            "bool" => format!("!!({})", expr),
            "f32" | "f64" | "float" | "double" | "f" => format!("({}) as f64", expr),
            _ => format!("({}) as i64", expr),
        }
    }

    fn negate(&self, x: &str) -> String {
        format!("-{}", x)
    }

    fn array_literal(&self, ty: &str, name: &str, elems: &[String]) -> Option<String> {
        let n = self.ident(name);
        if rs_is_string(ty) {
            let els: Vec<String> = elems
                .iter()
                .map(|e| {
                    let e = e.trim();
                    if e.starts_with('"') && e.ends_with('"') {
                        format!("{}.to_string()", e)
                    } else {
                        e.to_string()
                    }
                })
                .collect();
            Some(format!("  {} = vec![{}];\n", n, els.join(", ")))
        } else {
            Some(format!("  {} = vec![{}];\n", n, elems.join(", ")))
        }
    }

    fn copy_array(&self, _ty: &str, name: &str, src: &str) -> Option<String> {
        Some(format!("  {} = {}.clone();\n", self.ident(name), self.ident(src)))
    }

    fn type_decls(&self, defs: &[TypeDef]) -> String {
        let mut out = String::new();
        for def in defs {
            if def.is_enum {
                let variants: Vec<String> = def
                    .variants
                    .iter()
                    .map(|(v, p)| {
                        if p.is_empty() {
                            v.clone()
                        } else {
                            format!("{}({})", v, p.join(", "))
                        }
                    })
                    .collect();
                let copy = def
                    .variants
                    .iter()
                    .all(|(_, p)| p.iter().all(|pt| rs_is_copyable(pt, &self.defs)));
                let deriv = if copy { "#[derive(Clone, Copy)]" } else { "#[derive(Clone)]" };
                out.push_str(&format!(
                    "{}\npub enum {} {{ {} }}\n\n",
                    deriv, def.name, variants.join(", ")
                ));
            } else {
                let copy = def
                    .fields
                    .iter()
                    .all(|(_, ft)| rs_is_copyable(ft, &self.defs));
                let deriv = if copy { "#[derive(Clone, Copy)]" } else { "#[derive(Clone)]" };
                let fields: Vec<String> = def
                    .fields
                    .iter()
                    .map(|(f, t)| format!("    pub {}: {},", f, rs_field_type(t, &self.defs)))
                    .collect();
                out.push_str(&format!(
                    "{}\npub struct {} {{\n{}\n}}\n\n",
                    deriv, def.name, fields.join("\n")
                ));
            }
        }
        out
    }

    fn struct_lit(&self, type_name: &str, fields: &[(String, String)]) -> Option<String> {
        let body: Vec<String> = fields
            .iter()
            .map(|(f, v)| format!("{}: {}", f, v))
            .collect();
        Some(format!("{} {{ {} }}", type_name, body.join(", ")))
    }

    fn field_access(&self, target: &str, field: &str) -> Option<String> {
        Some(format!("{}.{}", target, field))
    }

    fn field_assign_stmt(&self, target: &str, field: &str, value: &str) -> Option<String> {
        let empty: HashMap<String, String> = HashMap::new();
        let t = self.atom(target, &empty);
        Some(format!("  {}.{} = {};\n", t, field, value))
    }

    fn index_assign_stmt(&self, arr: &str, idx: &str, val: &str) -> Option<String> {
        Some(format!("  {}[{}] = {};\n", arr, idx, val))
    }

    fn enum_construct(
        &self,
        defs: &[TypeDef],
        enum_name: &str,
        variant: &str,
        payload: &[String],
        _ty: &str,
    ) -> Option<String> {
        let def = defs.iter().find(|d| d.name == enum_name && d.is_enum)?;
        let (_, vp) = def.variants.iter().find(|(v, _)| v == variant)?;
        if payload.len() != vp.len() {
            return None;
        }
        if payload.is_empty() {
            Some(format!("{}::{}", enum_name, variant))
        } else {
            Some(format!("{}::{}({})", enum_name, variant, payload.join(", ")))
        }
    }

    fn enum_test(&self, defs: &[TypeDef], line: &str) -> Option<String> {
        let line = line.trim().trim_end_matches(';');
        let rest = line.strip_prefix("test ")?;
        let (lhs, rhs) = rest.split_once(" = enum_match(")?;
        let result = lhs.trim();
        let close = rhs.rfind(") -> [")?;
        let args = &rhs[..close];
        let temps: Vec<String> = rhs[close + 6..]
            .trim_end_matches(']')
            .split(',')
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .collect();
        let (scrutinee, tail) = args.split_once(", ")?;
        let (enum_name, variant) = tail.rsplit_once('.')?;
        let enum_name = enum_name.trim();
        let variant = variant.trim();
        let def = defs.iter().find(|d| d.name == enum_name && d.is_enum)?;
        let (_vi, vp) = def.variants.iter().find(|(v, _)| v == variant)?;

        let empty: HashMap<String, String> = HashMap::new();
        let scrutinee_rs = self.atom(scrutinee.trim(), &empty);
        let result_rs = self.ident(result.trim_start_matches('%').trim_start_matches('$'));
        let et = format!("__ml_et_{}", result_rs);

        let mut out = String::new();
        out.push_str(&format!(
            "  let mut {}: {} = {};\n",
            et, bare_type(enum_name), scrutinee_rs
        ));
        out.push_str(&format!("  {} = false;\n", result_rs));

        let mut binds: Vec<String> = Vec::new();
        let mut assigns: Vec<String> = Vec::new();
        for pi in 0..vp.len() {
            let pat = format!("__ml_p{}", pi);
            binds.push(pat.clone());
            if let Some(tmp) = temps.get(pi) {
                let name = self.ident(tmp.trim_start_matches('%').trim_start_matches('$'));
                assigns.push(format!("{} = {};", name, pat));
            }
        }
        let pattern = if binds.is_empty() {
            format!("{}::{}", enum_name, variant)
        } else {
            format!("{}::{}({})", enum_name, variant, binds.join(", "))
        };
        out.push_str(&format!(
            "  match {} {{\n    {} => {{ {} = true; {} }}\n    _ => {{}}\n  }}\n",
            et, pattern, result_rs, assigns.join(" ")
        ));
        let _ = (def, vp);
        Some(out)
    }

    fn phi_decl(&self, ty: &str, name: &str) -> Option<String> {
        let n = self.ident(name);
        let rt = rs_type_s(ty);
        if rs_is_user(ty) {
            let default = rs_default_value(self, ty);
            Some(format!("  let {}: {} = {};\n", n, rt, default))
        } else if rs_is_string(ty) {
            Some(format!("  let {}: String = String::new();\n", n))
        } else if rs_is_array(ty) {
            Some(format!("  let {}: Vec<i64> = Vec::new();\n", n))
        } else if rs_is_bool(ty) {
            Some(format!("  let {}: bool = false;\n", n))
        } else if rs_is_float(ty) {
            Some(format!("  let {}: f64 = 0.0;\n", n))
        } else {
            Some(format!("  let {}: i64 = 0;\n", n))
        }
    }

    fn atom_ty(&self, atom: &str, vars: &HashMap<String, String>) -> Option<String> {
        let a = atom.trim();
        if a.starts_with('%') || a.starts_with('$') {
            let key = a.trim_start_matches('%').trim_start_matches('$').trim();
            return vars.get(key).cloned();
        }
        if a == "pi" {
            return Some("f64".to_string());
        }
        if a == "true" || a == "false" {
            return Some("bool".to_string());
        }
        if a.contains('.') {
            return Some("f64".to_string());
        }
        Some("i64".to_string())
    }

    fn binop(
        &self,
        op: &str,
        l: &str,
        r: &str,
        l_ty: Option<&str>,
        r_ty: Option<&str>,
    ) -> Option<String> {
        let lf = l_ty.map(rs_is_float).unwrap_or(false);
        let rf = r_ty.map(rs_is_float).unwrap_or(false);
        let lb = l_ty.map(rs_is_bool).unwrap_or(false);
        let rb = r_ty.map(rs_is_bool).unwrap_or(false);
        if lb || rb {
            return None; // booléens : opérateurs par défaut (==, !=)
        }
        let ls = l_ty.map(rs_is_string).unwrap_or(false);
        let rs = r_ty.map(rs_is_string).unwrap_or(false);
        if ls || rs {
            return None; // concaténation gérée ailleurs
        }
        let sym = match op {
            "ADD" | "PLUS" => "+",
            "SUBTRACT" | "MINUS" => "-",
            "MULTIPLY" => "*",
            "DIVIDE" => "/",
            "REMAINDER" => "%",
            "NOTEQUAL" => "!=",
            "EQUAL" => "==",
            "LESS" => "<",
            "LESSEQUAL" => "<=",
            "GREATER" => ">",
            "GREATEREQUAL" => ">=",
            "NOT" => "!=",
            _ => return None,
        };
        if op == "DIVIDE" && !lf && !rf {
            return Some(format!("{} / {}", l, r)); // division entière
        }
        if op == "REMAINDER" && !lf && !rf {
            return Some(format!("{} % {}", l, r));
        }
        if lf || rf {
            if std::env::var_os("ML_DEBUG_BINOP").is_some() {
                eprintln!("BINOP {} {} {} | lty={:?} rty={:?}", op, l, r, l_ty, r_ty);
            }
            return Some(format!("({} as f64) {} ({} as f64)", l, sym, r));
        }
        None
    }

    fn print_stmt(&self, arg: &str, vars: &HashMap<String, String>) -> String {
        let a = translate_expr(arg, vars, self);
        let key = arg.trim().trim_start_matches('%').trim_start_matches('$').trim();
        let ty = vars.get(key).cloned().unwrap_or_default();
        if self.is_str(arg, vars) || rs_is_string(&ty) {
            format!("  ml_print_str(&{});\n", a)
        } else if rs_is_bool(&ty) {
            format!("  ml_print_bool({});\n", a)
        } else if rs_is_float(&ty) {
            format!("  ml_print_f64({});\n", a)
        } else {
            format!("  ml_print_i64({});\n", a)
        }
    }
}

/// Résultats de phi `%8: f64 = phi [...]` -> (nom, type).
fn collect_phi_temps(body: &str) -> Vec<(String, String)> {
    let mut out = Vec::new();
    for line in body.lines() {
        let t = line.trim();
        let Some(rest) = t.strip_prefix('%') else { continue };
        let Some((name, rest)) = rest.split_once(':') else { continue };
        if !rest.contains(" = phi ") {
            continue;
        }
        out.push((name.trim().to_string(), rest.split(" = phi ").next().unwrap_or("").trim().to_string()));
    }
    out
}

/// Découpe une ligne de déclaration/affectation MIR en (mot-clé, lhs, expr, typé).
fn parse_decl(t: &str) -> Option<(&str, &str, &str, bool)> {
    let (kw, rest) = if let Some(r) = t.strip_prefix("let ") {
        if let Some(r2) = r.strip_prefix("mut ") {
            ("let mut ", r2)
        } else {
            ("let ", r)
        }
    } else if t.starts_with('$') || t.starts_with('%') {
        ("", t)
    } else {
        return None;
    };
    let eq = rest.find('=')?;
    let lhs = rest[..eq].trim();
    let expr = rest[eq + 1..].trim().trim_end_matches(';').trim();
    let has_type = lhs.contains(':');
    Some((kw, lhs, expr, has_type))
}

/// Anote les affectations sans type (`%1 = convert 0 to i64;`) en déclarations
/// typées. Deux passes : on collecte d'abord TOUS les types typés (par fonction,
/// y compris les déclarations postérieures) pour que l'inférence ne dépende
/// pas de l'ordre du texte.
fn annotate_untyped(mir: &str) -> String {
    let lines: Vec<&str> = mir.lines().collect();
    // passe 1 : une carte des types par fonction (params + déclarations typées)
    let mut func_maps: Vec<HashMap<String, String>> = Vec::new();
    {
        let mut current: HashMap<String, String> = HashMap::new();
        let mut in_fn = false;
        for line in &lines {
            let t = line.trim();
            if let Some(rest) = t.strip_prefix("fn ") {
                if in_fn {
                    func_maps.push(current);
                }
                current = HashMap::new();
                in_fn = true;
                if let Some(paren) = rest.find('(') {
                    let inside = &rest[paren + 1..];
                    let end = inside.find(')').unwrap_or(inside.len());
                    for p in split_args(&inside[..end]) {
                        let p = p.trim();
                        if let Some((n, ty)) = p.split_once(':') {
                            current.insert(
                                n.trim().trim_start_matches('$').to_string(),
                                ty.trim().to_string(),
                            );
                        }
                    }
                }
                continue;
            }
            if in_fn {
                if let Some((_kw, lhs, _expr, has_type)) = parse_decl(t) {
                    if has_type {
                        if let Some((n, ty)) = lhs.split_once(':') {
                            current.insert(
                                n.trim().trim_start_matches('$').trim_start_matches('%').to_string(),
                                ty.trim().to_string(),
                            );
                        }
                    }
                }
            }
        }
        if in_fn {
            func_maps.push(current);
        }
    }
    if std::env::var_os("ML_DEBUG_ANNOTATE").is_some() {
        eprintln!("FUNC MAPS: {func_maps:?}");
    }
    // passe 2 : annotation
    let mut types: HashMap<String, String> = HashMap::new();
    let mut out: Vec<String> = Vec::new();
    let mut fn_idx = 0usize;
    for line in &lines {
        let t = line.trim();
        if t.starts_with("fn ") {
            types = func_maps.get(fn_idx).cloned().unwrap_or_default();
            fn_idx += 1;
            out.push(line.to_string());
            continue;
        }
        let Some((kw, lhs, expr, has_type)) = parse_decl(t) else {
            out.push(line.to_string());
            continue;
        };
        let indent = &line[..line.len() - line.trim_start().len()];
        if has_type {
            out.push(line.to_string());
            continue;
        }
        let name = lhs.trim_start_matches('$').trim_start_matches('%').to_string();
        let inferred = infer_type(expr, &types);
        // on conserve un type déclaré connu si l'inférence ne voit pas l'atome
        let ty = match types.get(&name) {
            Some(existing) => {
                let bare = !expr.chars().any(|c| "+-*/%<>=!( )".contains(c));
                if bare && inferred == "i64" && existing != "i64" {
                    existing.clone()
                } else {
                    inferred.clone()
                }
            }
            None => inferred.clone(),
        };
        types.insert(name, ty.clone());
        out.push(format!("{}{}{}: {} = {};", indent, kw, lhs, ty, expr));
    }
    let mut res = out.join("\n");
    if mir.ends_with('\n') {
        res.push('\n');
    }
    res
}

/// Code Rust complet (avec l'entrée `fn main()` qui appelle l'entrée MIR).
pub fn emit_rs(mir: &str) -> String {
    let annotated = annotate_untyped(mir);
    if std::env::var_os("ML_DEBUG_ANNOTATE").is_some() {
        eprintln!("=== ANNOTATED MIR ===\n{annotated}");
    }
    let mut backend = RsBackend::new();
    backend.set_sigs(&annotated);
    backend.set_defs(&parse_type_defs(&annotated));
    let mut s = emit(&annotated, &backend);
    if !s.contains("fn main() {") {
        s.push_str("\nfn main() {\n    let code = mathlog_main();\n    if code != 0 { std::process::exit(code as i32); }\n}\n");
    }
    s
}

/// nom de fichier temporaire unique (évite les courses entre tests parallèles)
fn unique_tag() -> String {
    use std::sync::atomic::{AtomicU64, Ordering};
    static COUNTER: AtomicU64 = AtomicU64::new(0);
    let n = COUNTER.fetch_add(1, Ordering::Relaxed);
    format!("{}_{}", std::process::id(), n)
}

pub fn build_and_run_rs(rs_source: &str) -> Result<String, String> {
    let dir = std::env::temp_dir();
    let tag = unique_tag();
    let rs_path = dir.join(format!("ml_native_test_{tag}.rs"));
    let bin_path = dir.join(format!("ml_native_test_bin_{tag}"));
    std::fs::write(&rs_path, rs_source).map_err(|e| e.to_string())?;
    let status = std::process::Command::new("rustc")
        .arg("-O")
        .arg(&rs_path)
        .arg("-o")
        .arg(&bin_path)
        .status()
        .map_err(|e| format!("rustc failed: {e}"))?;
    if !status.success() {
        return Err("rustc compile failed".into());
    }
    let out = std::process::Command::new(&bin_path)
        .output()
        .map_err(|e| e.to_string())?;
    Ok(format!(
        "{}{}",
        String::from_utf8_lossy(&out.stdout),
        String::from_utf8_lossy(&out.stderr)
    ))
}

// ---------------------------------------------------------------------------
// Expressions (partagées, délèguées au backend)
// ---------------------------------------------------------------------------

fn translate_atom(atom: &str, vars: &HashMap<String, String>, b: &dyn Backend) -> String {
    let atom = atom.trim();
    if let Some(num) = atom.strip_prefix('%') {
        let key = num.trim();
        if let Some(t) = vars.get(key) {
            if is_string_type(t) {
                return b.ident(key);
            }
        }
        return b.ident(key);
    }
    if let Some(var) = atom.strip_prefix('$') {
        return b.ident(var.trim());
    }
    atom.to_string()
}

fn translate_args(args: &str, vars: &HashMap<String, String>, b: &dyn Backend) -> String {
    split_args(args)
        .iter()
        .map(|a| translate_expr(a, vars, b))
        .collect::<Vec<_>>()
        .join(", ")
}

fn translate_expr(expr: &str, vars: &HashMap<String, String>, b: &dyn Backend) -> String {
    let e = expr.trim();
    // NEGATE(x) — négation (MIR peut l'écrire sans le préfixe call)
    if let Some(inner) = e.strip_prefix("NEGATE(") {
        if let Some(inner) = inner.strip_suffix(')') {
            return b.negate(&translate_expr(inner, vars, b));
        }
    }
    // NOT(x) / PLUS(x) — unaire (MIR peut écrire NOT($f) / PLUS($x))
    if let Some(inner) = e.strip_prefix("NOT(").and_then(|s| s.strip_suffix(')')) {
        return format!("!({})", translate_expr(inner, vars, b));
    }
    if let Some(inner) = e.strip_prefix("PLUS(").and_then(|s| s.strip_suffix(')')) {
        return translate_expr(inner, vars, b);
    }
    // convert X to T
    if let Some(rest) = e.strip_prefix("convert ") {
        if let Some(pos) = rest.find(" to ") {
            let x = rest[..pos].trim();
            let to = rest[pos + 4..].trim();
            return b.convert(&translate_atom(x, vars, b), to, vars);
        }
    }
    // call f(args)
    if let Some(rest) = e.strip_prefix("call ") {
        if let Some(paren) = rest.find('(') {
            let fname = rest[..paren].trim();
            let args = rest[paren + 1..].trim_end_matches(')').trim();
            let args_t = translate_args(args, vars, b);
            if let Some(r) = b.call(fname, &args_t, vars) {
                return r;
            }
            if let Some(r) = b.call_user(fname, &args_t, vars) {
                return r;
            }
            return format!("{}({})", fname, args_t);
        }
    }
    // index arr, i
    if let Some(idx) = e.strip_prefix("index ") {
        let parts: Vec<&str> = idx.splitn(2, ',').collect();
        if parts.len() == 2 {
            let arr_atom = parts[0].trim();
            let i = translate_atom(parts[1].trim(), vars, b);
            let arr = translate_atom(arr_atom, vars, b);
            let ty = vars
                .get(arr_atom.trim_start_matches('%').trim_start_matches('$').trim())
                .cloned()
                .unwrap_or_default();
            return b.index(&arr, &i, &ty);
        }
    }
    // opérateurs (long -> court, bornes de mot)
    let mut order: Vec<(&str, &str)> = OPS.to_vec();
    order.sort_by(|a, b2| b2.0.len().cmp(&a.0.len()));
    for (op, c) in order {
        if let Some(i) = find_op(e, op) {
            let l_atom = &e[..i].trim();
            let r_atom = &e[i + op.len()..].trim();
            let l = translate_atom(l_atom, vars, b);
            let r = translate_atom(r_atom, vars, b);
            if op == "ADD" && b.is_str(l_atom, vars) && b.is_str(r_atom, vars) {
                return b.concat(&l, &r);
            }
            let l_ty = b.atom_ty(l_atom, vars);
            let r_ty = b.atom_ty(r_atom, vars);
            if let Some(s) = b.binop(op, &l, &r, l_ty.as_deref(), r_ty.as_deref()) {
                return s;
            }
            let _ = c;
            return if op == "ADD" {
                format!("{} + {}", l, r)
            } else {
                format!("{} {} {}", l, c, r)
            };
        }
    }
    translate_atom(e, vars, b)
}

// ---------------------------------------------------------------------------
// Émission complète
// ---------------------------------------------------------------------------

pub fn emit(mir: &str, b: &dyn Backend) -> String {
    let funcs = parse_functions(mir);
    let defs = parse_type_defs(mir);
    let void_fns: HashSet<String> = funcs.iter().filter(|f| f.void).map(|f| f.name.clone()).collect();
    let mut out = String::new();
    out.push_str(&b.prelude());
    out.push_str(&b.type_decls(&defs));
    for f in &funcs {
        if f.name == "__module" {
            continue;
        }
        let blocks = split_blocks(&f.body);
        let (phi_map, _temps) = analyze_phis(&blocks);
        let mut vars: HashMap<String, String> = f
            .params
            .iter()
            .map(|(n, t)| (n.clone(), t.clone()))
            .collect();
        let mut declared: HashSet<String> = vars.keys().cloned().collect();
        let mut mutable: HashSet<String> = HashSet::new();
        // littéraux de tableaux connus (pour copier sans réifier le temp)
        let mut array_literals: HashMap<String, Vec<String>> = HashMap::new();

        out.push_str(&b.fn_head(f));
        out.push_str(&b.fn_open(f, &f.body));
        // résultats de phi : la cible C ne les déclare pas tout seul
        if !b.predeclares() {
            for (name, ty) in collect_phi_temps(&f.body) {
                if !declared.contains(&name) {
                    if let Some(decl) = b.phi_decl(&ty, &name) {
                        out.push_str(&decl);
                    }
                    declared.insert(name.clone());
                    vars.insert(name.clone(), ty.clone());
                }
            }
        }
        for (bname, lines) in &blocks {
            out.push_str(&b.label(bname));
            // phi : chaque prédécesseur affecte sa valeur AVANT son saut
            // (émise juste avant le terme du bloc, pas au début).
            let mut pending_phis: Vec<String> = Vec::new();
            if let Some(items) = phi_map.get(bname) {
                for (n, ty, v) in items {
                    let e = translate_expr(v, &vars, b);
                    // un phi peut recevoir `nil` sur un chemin (retour implicite) :
                    // la valeur par défaut de la cible (0 / String::new()) suffit,
                    // et le chemin qui produisait réellement la valeur l'écrit.
                    if e == "nil" {
                        continue;
                    }
                    pending_phis.push(b.assign(ty, n, &e));
                }
            }
            for line in lines {
                let is_terminator = line.starts_with("jump ")
                    || line.starts_with("branch ")
                    || line == "return;"
                    || line.starts_with("return ");
                if is_terminator {
                    for p in &pending_phis {
                        out.push_str(p);
                    }
                    pending_phis.clear();
                }
                let line = line.trim();
                if line.is_empty() {
                    continue;
                }
                if let Some(_test) = line.strip_prefix("test ") {
                    if let Some(code) = b.enum_test(&defs, line) {
                        out.push_str(&code);
                        continue;
                    }
                }
                if let Some(rest) = line.strip_prefix("field ") {
                    let body = rest.trim_end_matches(';');
                    if let Some((target, value)) = body.split_once(" = ") {
                        if let Some((target, field)) = target.split_once(" . ") {
                            // la valeur est une expression MIR : la traduire
                            // (sinon `$name`/`%t` fuiraient dans le code)
                            let value = translate_expr(value.trim(), &vars, b);
                            if let Some(code) =
                                b.field_assign_stmt(target.trim(), field.trim(), &value)
                            {
                                out.push_str(&code);
                                continue;
                            }
                        }
                    }
                }
                if let Some(j) = line.strip_prefix("jump ") {
                    out.push_str(&b.jump(j.trim_end_matches(';').trim()));
                    continue;
                }
                if let Some(br) = line.strip_prefix("branch ") {
                    let parts: Vec<&str> = br.trim_end_matches(';').split(',').collect();
                    if parts.len() == 3 {
                        let c = translate_expr(parts[0].trim(), &vars, b);
                        out.push_str(&b.branch(&c, parts[1].trim(), parts[2].trim()));
                    }
                    continue;
                }
                if let Some(r) = line.strip_prefix("return ") {
                    let e = translate_expr(r.trim_end_matches(';').trim(), &vars, b);
                    out.push_str(&b.return_in(&f.ret, f.void, &e));
                    continue;
                }
                if line == "return;" {
                    out.push_str(&b.return_void(&f.ret, f.void));
                    continue;
                }
                if let Some(rest) = line.strip_prefix('$') {
                    // $x = expr;  (énoncé d'affectation)
                    // forme annotée par le backend Rust : $x: i64 = expr;
                    let rest = rest.trim_end_matches(';').trim();
                    let (lhs, expr) = rest.split_once('=').unwrap_or((rest, "0"));
                    let lhs = lhs.trim();
                    let name_part = lhs.split_once(':').map(|(n, _)| n).unwrap_or(lhs);
                    let raw = name_part.trim().trim_start_matches('$');
                    let known = vars.get(raw).cloned();
                    let (name, ty) = match lhs.split_once(':') {
                        Some((n, t)) => (
                            n.trim().trim_start_matches('$').to_string(),
                            // la déclaration connue (vars) prime sur une éventuelle
                            // annotation obsolète sur la ligne d'affectation
                            known.unwrap_or_else(|| t.trim().to_string()),
                        ),
                        None => (
                            raw.to_string(),
                            known.unwrap_or_else(|| "i64".to_string()),
                        ),
                    };
                    let e = translate_expr(expr.trim(), &vars, b);
                    out.push_str(&b.assign(&ty, &name, &e));
                    continue;
                }
                if let Some(rest) = line.strip_prefix("index ") {
                    let body = rest.trim_end_matches(';');
                    if let Some((lhs, val)) = body.split_once(" = ") {
                        if let Some((arr, idx_part)) = lhs.split_once('[') {
                            let idx = idx_part.trim_end_matches(']');
                            let a = translate_expr(arr.trim(), &vars, b);
                            let i = translate_expr(idx.trim(), &vars, b);
                            let v = translate_expr(val.trim(), &vars, b);
                            if let Some(code) = b.index_assign_stmt(&a, &i, &v) {
                                out.push_str(&code);
                                continue;
                            }
                        }
                    }
                }
                let (name, ty, expr, is_mut) = match parse_mir_assign(line) {
                    Some(x) => x,
                    None => continue,
                };
                // la ligne phi est matérialisée par les prédécesseurs (phi_map)
                if expr.starts_with("phi [") {
                    continue;
                }
                if let Some((type_name, fields)) = parse_struct_lit(&expr) {
                    let pairs: Vec<(String, String)> = fields
                        .iter()
                        .map(|(f, raw)| (f.clone(), translate_expr(raw.trim(), &vars, b)))
                        .collect();
                    if let Some(init) = b.struct_lit(&type_name, &pairs) {
                        if declared.contains(&name) && (mutable.contains(&name) || is_mut) {
                            out.push_str(&b.assign(&ty, &name, &init));
                        } else {
                            out.push_str(&b.decl(&ty, &name, &init));
                            declared.insert(name.clone());
                            vars.insert(name.clone(), ty.clone());
                        }
                        continue;
                    }
                }
                if let Some((enum_name, variant, payload)) = parse_enum_construct(&expr) {
                    let payload: Vec<String> = payload
                        .iter()
                        .map(|p| translate_expr(p.trim(), &vars, b))
                        .collect();
                    if let Some(init) =
                        b.enum_construct(&defs, &enum_name, &variant, &payload, &ty)
                    {
                        if declared.contains(&name) && (mutable.contains(&name) || is_mut) {
                            out.push_str(&b.assign(&ty, &name, &init));
                        } else {
                            out.push_str(&b.decl(&ty, &name, &init));
                            declared.insert(name.clone());
                            vars.insert(name.clone(), ty.clone());
                        }
                        continue;
                    }
                }
                if let Some((target, field)) = parse_field_access(&expr) {
                    let t = translate_expr(target.trim(), &vars, b);
                    if let Some(e) = b.field_access(&t, field.trim()) {
                        if declared.contains(&name) && (mutable.contains(&name) || is_mut) {
                            out.push_str(&b.assign(&ty, &name, &e));
                        } else {
                            out.push_str(&b.decl(&ty, &name, &e));
                            declared.insert(name.clone());
                            vars.insert(name.clone(), ty.clone());
                        }
                        continue;
                    }
                }
                if let Some(rest) = expr.strip_prefix("call print_raw(") {
                    let arg = rest.trim_end_matches(')').trim();
                    if let Some(code) = b.print_raw_stmt(arg, &vars) {
                        out.push_str(&code);
                        continue;
                    }
                }
                if expr.starts_with("call print(") {
                    let arg = expr
                        .trim_start_matches("call print(")
                        .trim_end_matches(')')
                        .trim();
                    // Le résultat nil d'un print peut être capturé par un phi :
                    // le déclarer quand même pour que la cible le connaisse.
                    if !declared.contains(&name) && ty != "void" && ty != "unknown" {
                        out.push_str(&b.decl(&ty, &name, "0"));
                        declared.insert(name.clone());
                        vars.insert(name.clone(), ty.clone());
                    }
                    out.push_str(&b.print_stmt(arg, &vars));
                    continue;
                }
                if ty.starts_with("array<") {
                    if let Some(elems) = parse_array_elems(&expr) {
                        if let Some(l) = b.array_literal(&ty, &name, &elems) {
                            out.push_str(&l);
                            vars.insert(name.clone(), ty.clone());
                            declared.insert(name.clone());
                            array_literals.insert(name.clone(), elems);
                            continue;
                        }
                    }
                    if expr.starts_with('%') {
                        let src = expr.trim_start_matches('%').trim();
                        // copie depuis un littéral : ré-déclarer avec les mêmes éléments
                        if let Some(elems) = array_literals.get(src).cloned() {
                            if let Some(l) = b.array_literal(&ty, &name, &elems) {
                                out.push_str(&l);
                                vars.insert(name.clone(), ty.clone());
                                declared.insert(name.clone());
                                array_literals.insert(name.clone(), elems);
                                continue;
                            }
                        }
                        if let Some(l) = b.copy_array(&ty, &name, src) {
                            out.push_str(&l);
                            vars.insert(name.clone(), ty.clone());
                            declared.insert(name.clone());
                            continue;
                        }
                    }
                }
                // appel d'une fonction void stocké dans un temp : énoncé seul, sans cast
                if (ty == "unknown" || ty == "void") && expr.starts_with("call ") {
                    if let Some(paren) = expr.find('(') {
                        let fname = expr[5..paren].trim();
                        if void_fns.contains(fname) {
                            let e = translate_expr(&expr, &vars, b);
                            out.push_str(&format!("{};\n", e));
                            continue;
                        }
                    }
                }
                if declared.contains(&name) && (mutable.contains(&name) || is_mut) {
                    let e = translate_expr(&expr, &vars, b);
                    out.push_str(&b.assign(&ty, &name, &e));
                } else {
                    let e = translate_expr(&expr, &vars, b);
                    out.push_str(&b.decl(&ty, &name, &e));
                    declared.insert(name.clone());
                    if is_mut {
                        mutable.insert(name.clone());
                    }
                    vars.insert(name.clone(), ty.clone());
                }
            }
        }
        out.push_str(&b.fn_close_typed(&f.ret, f.void));
    }
    out
}

pub fn emit_c(mir: &str) -> String {
    emit(mir, &CBackend)
}

pub fn emit_js(mir: &str) -> String {
    let mut s = String::from("// Mathlog -> JavaScript (généré depuis le MIR)\n");
    s.push_str(&emit(mir, &JsBackend));
    s.push_str(
        "\nif (typeof module !== \"undefined\" && module.exports) {\n  module.exports = { main: (typeof main === \"function\") ? main : null };\n}\n",
    );
    s.push_str("function ml_main() { if (typeof main === 'function') { main(); } }\nml_main();\n");
    s
}

// ---------------------------------------------------------------------------
// Exécution : MIR -> cible -> binaire
// ---------------------------------------------------------------------------

pub fn build_and_run_c(c_source: &str) -> Result<String, String> {
    let dir = std::env::temp_dir();
    let tag = unique_tag();
    let c_path = dir.join(format!("ml_native_test_{tag}.c"));
    let bin_path = dir.join(format!("ml_native_test_{tag}"));
    std::fs::write(&c_path, c_source).map_err(|e| e.to_string())?;
    let status = std::process::Command::new("gcc")
        .arg(&c_path)
        .arg("-o")
        .arg(&bin_path)
        .arg("-lm")
        .status()
        .map_err(|e| format!("gcc failed: {e}"))?;
    if !status.success() {
        return Err("gcc compile failed".into());
    }
    let out = std::process::Command::new(&bin_path)
        .output()
        .map_err(|e| e.to_string())?;
    Ok(format!(
        "{}{}",
        String::from_utf8_lossy(&out.stdout),
        String::from_utf8_lossy(&out.stderr)
    ))
}

pub fn build_and_run_js(js_source: &str) -> Result<String, String> {
    let dir = std::env::temp_dir();
    let tag = unique_tag();
    let js_path = dir.join(format!("ml_native_test_{tag}.js"));
    std::fs::write(&js_path, js_source).map_err(|e| e.to_string())?;
    let out = std::process::Command::new("node")
        .arg(&js_path)
        .output()
        .map_err(|e| format!("node failed: {e}"))?;
    Ok(format!(
        "{}{}",
        String::from_utf8_lossy(&out.stdout),
        String::from_utf8_lossy(&out.stderr)
    ))
}

/// Compile+exécute une source Mathlog via la cible JS (Node).
pub fn run_js_mir(mir: &str) -> Result<String, String> {
    build_and_run_js(&emit_js(mir))
}

/// Compile+exécute une source Mathlog via une cible ("c" = C/gcc, "js" = Node,
/// "rust" = rustc, "csharp" = .NET).
/// C'est le point d'entrée partagé pour `mlc build --target`.
pub fn run_source_target(source: &str, target: &str) -> Result<String, String> {
    let mir = crate::mir_of_source(source).map_err(|e| crate::format_diagnostic(source, &e))?;
    match target {
        "js" => build_and_run_js(&emit_js(&mir)),
        "rust" => build_and_run_rs(&emit_rs(&mir)),
        "c" | "native" => build_and_run_c(&emit_c(&mir)),
        "csharp" | "cs" => build_and_run_csharp(&emit_csharp(&mir)),
        other => Err(format!(
            "cible inconnue: {other} (attendu: c, js, rust ou csharp)"
        )),
    }
}

// ---------------------------------------------------------------------------
// C# / .NET — applications Windows / Linux / macOS (et Android plus tard via
// .NET MAUI). Cible réellement compilée (dotnet build + exécution), avec les
// mêmes sémantiques que C/JS pour le MIR : division/modulo tronquants,
// concaténation de chaînes, entiers i64, flottants f64, tableaux, structs,
// enums (tag + champs vN_), phis.
// ---------------------------------------------------------------------------

const CS_KEYWORDS: &[&str] = &[
    "abstract", "as", "base", "bool", "break", "byte", "case", "catch", "char", "checked", "class",
    "const", "continue", "decimal", "default", "delegate", "do", "double", "else", "enum", "event",
    "explicit", "extern", "false", "finally", "fixed", "float", "for", "foreach", "goto", "if",
    "implicit", "in", "int", "interface", "internal", "is", "long", "namespace", "new", "null",
    "object", "operator", "out", "override", "params", "private", "protected", "public", "readonly",
    "ref", "return", "sbyte", "sealed", "short", "sizeof", "stackalloc", "static", "string",
    "struct", "switch", "this", "throw", "true", "try", "typeof", "uint", "ulong", "unchecked",
    "unsafe", "ushort", "using", "virtual", "void", "volatile", "while", "add", "and", "alias",
    "async", "await", "by", "descending", "dynamic", "equals", "from", "get", "global", "group",
    "init", "into", "join", "let", "managed", "nameof", "nint", "not", "null", "on", "or",
    "orderby", "partial", "record", "remove", "required", "scoped", "select", "set", "unmanaged",
    "value", "var", "when", "where", "with", "yield", "file",
];

/// Type MIR -> type C# (i64/int -> long, f64 -> double, string -> string,
/// array<T> -> T[], struct/enum -> nom de classe).
fn cs_type(t: &str) -> String {
    let t = t.trim();
    if let Some(inner) = t.strip_prefix("array<") {
        let close = inner.find('>').unwrap_or(inner.len());
        return format!("{}[]", cs_type(&inner[..close]));
    }
    let bare = bare_type(t);
    match bare {
        "string" | "&string" => "string".to_string(),
        "bool" => "bool".to_string(),
        "void" => "void".to_string(),
        "unknown" | "nil" => "double".to_string(),
        "f32" | "f64" | "float" | "double" | "f" => "double".to_string(),
        "i8" | "i16" | "i32" | "i64" | "usize" | "isize" | "u8" | "u16" | "u32" | "u64" | "i"
        | "u" => "long".to_string(),
        "" => "long".to_string(),
        other => other.to_string(),
    }
}

/// Nom d'identifiant C# : les noms numériques de temporaries sont préfixés,
/// les mots-clés sont échappés avec '@' (le nom reste reconnaissable dans le
/// code généré et l'accès aux champs utilise le même ident).
fn cs_ident(name: &str) -> String {
    let n = name.trim().trim_start_matches('%').trim_start_matches('$');
    if n.chars().all(|c| c.is_ascii_digit()) {
        return format!("t{n}");
    }
    if CS_KEYWORDS.contains(&n) {
        return format!("@{n}");
    }
    n.to_string()
}

/// Litérateur de chaîne MIR (style C, avec les quotes entourantes) ->
/// litérateur C# équivalent, en reconstruisant le contenu pour que les
/// échappements (\n, \xHH, \uXXXX, octal...) soient valides des deux côtés.
fn cs_string_literal(raw: &str) -> String {
    let inner = &raw[1..raw.len().saturating_sub(1)];
    let mut out = String::from("\"");
    let mut chars = inner.chars();
    while let Some(c) = chars.next() {
        match c {
            '\\' => match chars.next() {
                Some('n') => out.push_str("\\n"),
                Some('t') => out.push_str("\\t"),
                Some('r') => out.push_str("\\r"),
                Some('0') => out.push_str("\\0"),
                Some('"') => out.push_str("\\\""),
                Some('\\') => out.push_str("\\\\"),
                Some('x') => {
                    let mut h = String::new();
                    for _ in 0..2 {
                        if let Some(d) = chars.next() {
                            h.push(d);
                        }
                    }
                    out.push_str("\\x");
                    out.push_str(&h);
                }
                Some('u') => {
                    let mut h = String::new();
                    for _ in 0..4 {
                        if let Some(d) = chars.next() {
                            h.push(d);
                        }
                    }
                    out.push_str("\\u");
                    out.push_str(&h);
                }
                Some('U') => {
                    let mut h = String::new();
                    for _ in 0..8 {
                        if let Some(d) = chars.next() {
                            h.push(d);
                        }
                    }
                    out.push_str("\\U");
                    out.push_str(&h);
                }
                Some(other) => {
                    out.push('\\');
                    out.push(other);
                }
                None => out.push('\\'),
            },
            '"' => out.push_str("\\\""),
            '\n' => out.push_str("\\n"),
            '\t' => out.push_str("\\t"),
            '\r' => out.push_str("\\r"),
            c if (c as u32) < 0x20 => out.push_str(&format!("\\u{:04x}", c as u32)),
            c => out.push(c),
        }
    }
    out.push('"');
    out
}

fn cs_prelude() -> String {
    r#"using System;
using System.Globalization;

namespace Mathlog.Generated
{
    static class Program
    {
        static void Print(double v)
        {
            if (double.IsNaN(v)) { Console.WriteLine("NaN"); return; }
            if (double.IsPositiveInfinity(v)) { Console.WriteLine("inf"); return; }
            if (double.IsNegativeInfinity(v)) { Console.WriteLine("-inf"); return; }
            if (v == Math.Floor(v) && Math.Abs(v) < 1e15)
                Console.WriteLine(((long)v).ToString(CultureInfo.InvariantCulture));
            else
                Console.WriteLine(v.ToString("R", CultureInfo.InvariantCulture));
        }

        static long ToI64(double r, string fn)
        {
            if (!(r >= -9223372036854775808.0 && r < 9223372036854775808.0))
            {
                Console.Error.WriteLine($"error: '{fn}' result does not fit in i64");
                Environment.Exit(1);
            }
            return (long)r;
        }

        static string FormatHm(double minutes)
        {
            long m = ToI64(Math.Floor(minutes), "format_hm") % 1440;
            if (m < 0) m += 1440;
            long h = m / 60, mi = m % 60;
            return h.ToString("00", CultureInfo.InvariantCulture) + ":" + mi.ToString("00", CultureInfo.InvariantCulture);
        }

        static long Length<T>(T v) => v is string s ? s.Length : v is Array a ? a.Length : 0;

        static string CharAt(string s, long i) => i < 0 || i >= s.Length ? "" : s.Substring((int)i, 1);

        static string StrSlice(string s, long a, long b)
        {
            long n = s.Length;
            if (a < 0) a = 0;
            if (b > n) b = n;
            if (b <= a) return "";
            return s.Substring((int)a, (int)(b - a));
        }

        static bool StrContains(string h, string n) => h.Contains(n);

        static void CopyArray<T>(T[] dst, T[] src)
        {
            int n = Math.Min(dst.Length, src.Length);
            for (int i = 0; i < n; i++) dst[i] = src[i];
        }

        static double Dom(double v, string fn)
        {
            if (double.IsNaN(v))
            {
                Console.Error.WriteLine($"error: '{fn}' is undefined (domain error)");
                Environment.Exit(1);
            }
            return v;
        }

        static double Sqrt(double x) => Dom(Math.Sqrt(x), "sqrt");
        static double ASin(double x) => Dom(Math.Asin(x), "asin");
        static double ACos(double x) => Dom(Math.Acos(x), "acos");
        static double Sin(double x) => Math.Sin(x);
        static double Cos(double x) => Math.Cos(x);
        static double Tan(double x) => Math.Tan(x);
        static double Atan(double x) => Math.Atan(x);
        static double Atan2(double y, double x) => Math.Atan2(y, x);
        static double Pow(double a, double b) => Math.Pow(a, b);
        static double Log(double x) => Math.Log(x);
        static double Log2(double x) => Math.Log2(x);
        static double Log10(double x) => Math.Log10(x);
        static double Exp(double x) => Math.Exp(x);
        static double FMod(double a, double b) { double q = Math.Truncate(a / b); return a - q * b; }
        static double Min(double a, double b) => Math.Min(a, b);
        static double Max(double a, double b) => Math.Max(a, b);
        static double Abs(double x) => Math.Abs(x);
        static long AbsI(long x) => x < 0 ? -x : x;
        static long MinI(long a, long b) => a < b ? a : b;
        static long MaxI(long a, long b) => a > b ? a : b;
        static long FloorI(double x, string fn) => ToI64(Math.Floor(x), fn);
        static long CeilI(double x, string fn) => ToI64(Math.Ceiling(x), fn);
        static long RoundI(double x, string fn) => ToI64(Math.Round(x, MidpointRounding.AwayFromZero), fn);
"#
    .to_string()
}

pub struct CSharpBackend;

impl Backend for CSharpBackend {
    fn name(&self) -> &'static str {
        "csharp"
    }

    fn prelude(&self) -> String {
        cs_prelude()
    }

    fn assign(&self, _ty: &str, name: &str, expr: &str) -> String {
        format!("  {} = {};\n", cs_ident(name), expr)
    }

    fn decl(&self, ty: &str, name: &str, init: &str) -> String {
        format!("  {} {} = {};\n", cs_type(ty), cs_ident(name), init)
    }

    fn return_stmt(&self, expr: &str) -> String {
        format!("  return {expr};\n")
    }

    fn fn_head(&self, f: &Func) -> String {
        let ret = if f.void { "void".to_string() } else { cs_type(&f.ret) };
        let params: Vec<String> = f
            .params
            .iter()
            .map(|(n, t)| format!("{} {}", cs_type(t), cs_ident(n)))
            .collect();
        format!("static {ret} {}({})\n{{\n", cs_ident(&f.name), params.join(", "))
    }

    fn fn_open(&self, _f: &Func, _body: &str) -> String {
        String::new()
    }

    fn fn_close(&self) -> String {
        String::new()
    }

    fn fn_close_typed(&self, _ret: &str, _void: bool) -> String {
        "    }\n\n".to_string()
    }

    fn label(&self, block: &str) -> String {
        format!("{block}:\n")
    }

    fn jump(&self, block: &str) -> String {
        format!("  goto {block};\n")
    }

    fn branch(&self, cond: &str, a: &str, b: &str) -> String {
        format!("  if ({cond}) goto {a}; else goto {b};\n")
    }

    fn return_in(&self, ty: &str, void: bool, expr: &str) -> String {
        if void || ty.trim() == "void" {
            "  return;\n".to_string()
        } else {
            format!("  return {expr};\n")
        }
    }

    fn return_void(&self, ret: &str, void: bool) -> String {
        if void || ret.trim() == "void" {
            "  return;\n".to_string()
        } else {
            // retour implicite d'une fonction non void (MIR `return;`) : le C
            // retombe sur `return 0;` ; en C# on utilise default (0/false/"")
            // pour rester cohérent avec la sémantique du C.
            "  return default;\n".to_string()
        }
    }

    fn ident(&self, name: &str) -> String {
        cs_ident(name)
    }

    fn atom(&self, atom: &str, vars: &HashMap<String, String>) -> String {
        let atom = atom.trim();
        if let Some(num) = atom.strip_prefix('%') {
            let key = num.trim();
            if let Some(t) = vars.get(key) {
                if is_string_type(t) {
                    return cs_ident(key);
                }
            }
            return cs_ident(key);
        }
        if let Some(var) = atom.strip_prefix('$') {
            return cs_ident(var.trim());
        }
        match atom {
            "inf" => return "double.PositiveInfinity".to_string(),
            "-inf" => return "double.NegativeInfinity".to_string(),
            "NaN" => return "double.NaN".to_string(),
            _ => {}
        }
        if atom.len() >= 2 && atom.starts_with('"') && atom.ends_with('"') {
            return cs_string_literal(atom);
        }
        atom.to_string()
    }

    fn is_str(&self, atom: &str, vars: &HashMap<String, String>) -> bool {
        let a = atom.trim();
        if a.starts_with('"') && a.ends_with('"') && a.len() >= 2 {
            return true;
        }
        let key = a.trim_start_matches('%').trim_start_matches('$').trim();
        vars.get(key).map(|t| is_string_type(t)).unwrap_or(false)
    }

    fn concat(&self, l: &str, r: &str) -> String {
        format!("{l} + {r}")
    }

    fn call(&self, name: &str, args: &str, vars: &HashMap<String, String>) -> Option<String> {
        let a = args.trim();
        let first = a.split(',').next().unwrap_or(a).trim();
        let first_ty = self.atom_ty(first, vars).unwrap_or_default();
        let is_int = matches!(
            first_ty.as_str(),
            "i64" | "i32" | "i" | "u64" | "u32" | "usize" | "i8" | "i16" | "u8" | "u16"
        );
        match name {
            "pi" => Some("Math.PI".to_string()),
            "len" => Some(format!("Length({a})")),
            "format_hm" => Some(format!("FormatHm({a})")),
            "char_at" => Some(format!("CharAt({a})")),
            "str_slice" => Some(format!("StrSlice({a})")),
            "str_contains" => Some(format!("StrContains({a})")),
            "sqrt" => Some(format!("Sqrt({a})")),
            "asin" => Some(format!("ASin({a})")),
            "acos" => Some(format!("ACos({a})")),
            "floor" => Some(format!("FloorI({a}, \"floor\")")),
            "ceil" => Some(format!("CeilI({a}, \"ceil\")")),
            "round" => Some(format!("RoundI({a}, \"round\")")),
            "sin" => Some(format!("Sin({a})")),
            "cos" => Some(format!("Cos({a})")),
            "tan" => Some(format!("Tan({a})")),
            "atan" => Some(format!("Atan({a})")),
            "atan2" => Some(format!("Atan2({a})")),
            "pow" => Some(format!("Pow({a})")),
            "log" => Some(format!("Log({a})")),
            "log2" => Some(format!("Log2({a})")),
            "log10" => Some(format!("Log10({a})")),
            "exp" => Some(format!("Exp({a})")),
            "fmod" => Some(format!("FMod({a})")),
            "min" => Some(format!(
                "{}({})",
                if is_int { "MinI" } else { "Min" },
                a
            )),
            "max" => Some(format!(
                "{}({})",
                if is_int { "MaxI" } else { "Max" },
                a
            )),
            "abs" => Some(format!("{}({})", if is_int { "AbsI" } else { "Abs" }, a)),
            _ => None,
        }
    }

    fn index(&self, arr: &str, idx: &str, ty: &str) -> String {
        if ty.trim() == "string" {
            return format!("CharAt({arr}, {idx})");
        }
        format!("({arr})[{idx}]")
    }

    fn convert(&self, expr: &str, to: &str, _vars: &HashMap<String, String>) -> String {
        match cs_type(to).as_str() {
            "double" => format!("(double)({expr})"),
            "long" => {
                if expr.trim().starts_with('"') {
                    format!("long.Parse({expr}, CultureInfo.InvariantCulture)")
                } else {
                    format!("(long)({expr})")
                }
            }
            "bool" => format!("({expr}) != 0"),
            "string" => format!("Convert.ToString({expr}, CultureInfo.InvariantCulture)"),
            other => format!("({other})({expr})"),
        }
    }

    fn negate(&self, x: &str) -> String {
        format!("-({x})")
    }

    fn array_literal(&self, ty: &str, name: &str, elems: &[String]) -> Option<String> {
        let elem = cs_type(ty);
        let elem = elem.strip_suffix("[]").unwrap_or(&elem).to_string();
        Some(format!(
            "  {elem}[] {} = new {elem}[] {{ {} }};\n",
            cs_ident(name),
            elems.join(", ")
        ))
    }

    fn copy_array(&self, _ty: &str, name: &str, src: &str) -> Option<String> {
        Some(format!("  CopyArray({name}, {src});\n"))
    }

    fn print_stmt(&self, arg: &str, vars: &HashMap<String, String>) -> String {
        let a = translate_expr(arg, vars, self);
        if self.is_str(arg, vars) {
            format!("  Console.WriteLine({a});\n")
        } else if is_bool_type(arg, vars) {
            format!("  Console.WriteLine({a} ? \"true\" : \"false\");\n")
        } else {
            format!("  Print({a});\n")
        }
    }

    fn print_raw_stmt(&self, arg: &str, vars: &HashMap<String, String>) -> Option<String> {
        let a = translate_expr(arg, vars, self);
        Some(format!("  Console.Write({a});\n"))
    }

    fn type_decls(&self, defs: &[TypeDef]) -> String {
        let mut out = String::new();
        for def in defs {
            if !def.is_enum {
                let fields: Vec<String> = def
                    .fields
                    .iter()
                    .map(|(n, t)| format!("    public {} {};\n", cs_type(t), cs_ident(n)))
                    .collect();
                out.push_str(&format!(
                    "    public class {} {{\n{}{}}}\n\n",
                    def.name,
                    fields.concat(),
                    if fields.is_empty() { "    }" } else { "" }
                ));
            } else {
                let mut members: Vec<String> = vec!["    public int tag;".to_string()];
                for (vi, (_variant, payload)) in def.variants.iter().enumerate() {
                    for (pi, p) in payload.iter().enumerate() {
                        members.push(format!(
                            "    public {} v{}_{};\n",
                            cs_type(p),
                            vi,
                            pi
                        ));
                    }
                }
                if members.len() == 1 {
                    members.push("    public long v0_;\n".to_string());
                }
                out.push_str(&format!(
                    "    public class {} {{\n{}}}  \n\n",
                    def.name,
                    members.concat()
                ));
            }
        }
        out
    }

    fn struct_lit(&self, type_name: &str, fields: &[(String, String)]) -> Option<String> {
        let inits: Vec<String> = fields
            .iter()
            .map(|(f, v)| format!("{} = {v}", cs_ident(f)))
            .collect();
        Some(format!("new {type_name} {{ {} }}", inits.join(", ")))
    }

    fn field_access(&self, target: &str, field: &str) -> Option<String> {
        Some(format!("{target}.{}", cs_ident(field)))
    }

    fn field_assign_stmt(&self, target: &str, field: &str, value: &str) -> Option<String> {
        // Le MIR passe la cible brute (`$p` ou `%t`); il faut la traduire
        // comme un atome (sinon le `$` fuite dans le code généré).
        let t = self.atom(target, &HashMap::new());
        Some(format!("  {t}.{} = {value};\n", cs_ident(field)))
    }

    fn enum_construct(
        &self,
        defs: &[TypeDef],
        enum_name: &str,
        variant: &str,
        payload: &[String],
        ty: &str,
    ) -> Option<String> {
        let def = defs.iter().find(|d| d.name == enum_name && d.is_enum)?;
        let vi = def.variants.iter().position(|(v, _)| v == variant)?;
        let mut init = format!("tag = {vi}");
        for (pi, value) in payload.iter().enumerate() {
            init.push_str(&format!(", v{}_{} = {value}", vi, pi));
        }
        let _ = ty;
        Some(format!("new {} {{ {init} }}", bare_type(ty)))
    }

    fn enum_test(&self, defs: &[TypeDef], line: &str) -> Option<String> {
        let line = line.trim().trim_end_matches(';');
        let rest = line.strip_prefix("test ")?;
        let (lhs, rhs) = rest.split_once(" = enum_match(")?;
        let result = lhs.trim();
        let close = rhs.rfind(") -> [")?;
        let args = &rhs[..close];
        let temps: Vec<String> = rhs[close + 6..]
            .trim_end_matches(']')
            .split(',')
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .collect();
        let (scrutinee, rest2) = args.split_once(", ")?;
        let (enum_name, variant) = rest2.rsplit_once('.')?;
        let enum_name = enum_name.trim();
        let variant = variant.trim();
        let def = defs.iter().find(|d| d.name == enum_name && d.is_enum)?;
        let vi = def.variants.iter().position(|(v, _)| v == variant)?;
        let vp = def.variants[vi].1.clone();
        let empty: HashMap<String, String> = HashMap::new();
        let scrutinee_cs = self.atom(scrutinee.trim(), &empty);
        let result_cs = cs_ident(result.trim_start_matches('%').trim_start_matches('$'));
        let mut out = String::new();
        out.push_str(&format!(
            "    {} __et_{result_cs} = {scrutinee_cs};\n",
            cs_type(&format!("enum {enum_name}"))
        ));
        for (pi, p) in vp.iter().enumerate() {
            let t = temps.get(pi).cloned().unwrap_or_default();
            out.push_str(&format!(
                "    {} {} = default;\n",
                cs_type(p),
                cs_ident(t.trim_start_matches('%').trim_start_matches('$'))
            ));
        }
        out.push_str(&format!(
            "    bool {result_cs} = (__et_{result_cs}.tag == {vi});\n"
        ));
        for (pi, _p) in vp.iter().enumerate() {
            let t = temps.get(pi).cloned().unwrap_or_default();
            let cname = cs_ident(t.trim_start_matches('%').trim_start_matches('$'));
            out.push_str(&format!(
                "    if (__et_{result_cs}.tag == {vi}) {{ {cname} = __et_{result_cs}.v{vi}_{pi}; }}\n"
            ));
        }
        let _ = vp;
        Some(out)
    }

    fn phi_decl(&self, ty: &str, name: &str) -> Option<String> {
        Some(format!(
            "  {} {} = default;\n",
            cs_type(ty),
            cs_ident(name)
        ))
    }

    fn atom_ty(&self, atom: &str, vars: &HashMap<String, String>) -> Option<String> {
        let a = atom.trim();
        // littéral de chaîne : avant le test de '.' (un point décimal
        // dans un texte comme "." ne doit pas être lu comme un f64)
        if a.len() >= 2 && a.starts_with('"') && a.ends_with('"') {
            return Some("string".to_string());
        }
        let key = a.trim_start_matches('%').trim_start_matches('$').trim();
        if let Some(t) = vars.get(key) {
            return Some(t.clone());
        }
        match a {
            "true" | "false" => return Some("bool".to_string()),
            _ => {}
        }
        if a.contains('.') || a.contains('e') || a.contains('E') {
            return Some("f64".to_string());
        }
        if a.parse::<i64>().is_ok() {
            return Some("i64".to_string());
        }
        None
    }

    fn binop(
        &self,
        op: &str,
        l: &str,
        r: &str,
        l_ty: Option<&str>,
        r_ty: Option<&str>,
    ) -> Option<String> {
        let sym = match op {
            "MULTIPLY" => "*",
            "DIVIDE" => "/",
            "REMAINDER" => "%",
            "SUBTRACT" => "-",
            "ADD" => "+",
            "LESSEQUAL" => "<=",
            "GREATEREQUAL" => ">=",
            "LESS" => "<",
            "GREATER" => ">",
            "NOTEQUAL" => "!=",
            "EQUAL" => "==",
            "MINUS" => "-",
            "PLUS" => "+",
            "AND" => "&&",
            "OR" => "||",
            "NOT" => "!",
            _ => op,
        };
        let lt = l_ty.map(cs_type).unwrap_or_default();
        let rt = r_ty.map(cs_type).unwrap_or_default();
        let l_f = lt == "double";
        let r_f = rt == "double";
        if l_f || r_f {
            let l2 = if l_f { l.to_string() } else { format!("(double){l}") };
            let r2 = if r_f { r.to_string() } else { format!("(double){r}") };
            return Some(format!("({l2} {sym} {r2})"));
        }
        match op {
            "AND" => return Some(format!("({l} && {r})")),
            "OR" => return Some(format!("({l} || {r})")),
            "NOT" => return Some(format!("!({l})")),
            _ => {}
        }
        None
    }
}

/// Émission complète d'un programme C# : le prelude ouvre `namespace` +
/// `Program`, `emit` ajoute les types imbriqués et les fonctions, et on ferme
/// la classe + le namespace en fin. Une entropie `Main` appelle `main` (le
/// point d'entrée du programme Mathlog) et propage son code de retour.
pub fn emit_csharp(mir: &str) -> String {
    let mut src = emit(mir, &CSharpBackend);
    let has_main = parse_functions(mir).iter().any(|f| f.name == "main");
    let closing = "    }\n}\n";
    if has_main {
        let main = "    static void Main()\n    {\n        Environment.ExitCode = (int)main();\n    }\n\n";
        let idx = src.rfind(closing).unwrap_or(src.len());
        src.insert_str(idx, main);
    }
    src.push_str(closing);
    src
}

pub fn build_and_run_csharp(source: &str) -> Result<String, String> {
    let dir = std::env::temp_dir().join(format!("ml_csharp_test_{}", unique_tag()));
    std::fs::create_dir_all(&dir).map_err(|e| e.to_string())?;
    let result = (|| -> Result<String, String> {
        std::fs::write(dir.join("Program.cs"), source).map_err(|e| e.to_string())?;
        std::fs::write(
            dir.join("ML.csproj"),
            "<Project Sdk=\"Microsoft.NET.Sdk\">\n  <PropertyGroup>\n    <OutputType>Exe</OutputType>\n    <TargetFramework>net10.0</TargetFramework>\n    <ImplicitUsings>disable</ImplicitUsings>\n    <Nullable>disable</Nullable>\n    <AssemblyName>ML</AssemblyName>\n    <RootNamespace>Mathlog.Generated</RootNamespace>\n  </PropertyGroup>\n</Project>\n",
        )
        .map_err(|e| e.to_string())?;
        let status = std::process::Command::new("dotnet")
            .current_dir(&dir)
            .args(["build", "--nologo", "-v:q", "-o", "out"])
            .output()
            .map_err(|e| format!("dotnet not found (installez le SDK .NET 10) : {e}"))?;
        if !status.status.success() {
            return Err(format!(
                "build C# échoué :\n{}{}",
                String::from_utf8_lossy(&status.stdout),
                String::from_utf8_lossy(&status.stderr)
            ));
        }
        let exe = if cfg!(windows) { "out/ML.exe" } else { "out/ML" };
        let out = std::process::Command::new(dir.join(exe))
            .current_dir(&dir)
            .output()
            .map_err(|e| e.to_string())?;
        Ok(format!(
            "{}{}",
            String::from_utf8_lossy(&out.stdout),
            String::from_utf8_lossy(&out.stderr)
        ))
    })();
    let _ = std::fs::remove_dir_all(&dir);
    result
}

/// Compile+exécute une source Mathlog via la cible C# (.NET).
pub fn run_csharp_mir(mir: &str) -> Result<String, String> {
    build_and_run_csharp(&emit_csharp(mir))
}


#[cfg(test)]
mod rust_nested_field_type_tests {
    use super::*;

    // Regression: a nested struct field whose MIR type is the BARE name `Inner`
    // used to be emitted as `i64` (rs_field_type didn't know user types without
    // the `struct ` prefix), producing non-compilable Rust (E0308). It must now
    // resolve to `Inner`.
    #[test]
    fn rust_field_type_resolves_bare_struct_name() {
        let d = parse_type_defs("struct Inner { a: i64, b: i64 }\nstruct Nested { inner: Inner }\n");
        let nested = d.iter().find(|x| x.name == "Nested").expect("Nested def");
        // the real MIR stores the nested field type as the bare name `Inner`
        assert_eq!(nested.fields[0].1, "Inner");
        // the emitter maps it to `Inner`, not `i64`
        assert_eq!(rs_field_type("Inner", &d), "Inner");
        assert_eq!(rs_field_type("struct Inner", &d), "Inner");
        assert_eq!(rs_field_type("i64", &d), "i64");
        assert_eq!(rs_field_type("string", &d), "String");
        assert_eq!(rs_field_type("array<Inner>", &d), "Vec<Inner>");

        let out = {
            let mut backend = RsBackend::new();
            backend.set_defs(&d);
            backend.type_decls(&d)
        };
        assert!(out.contains("pub inner: Inner"), "got:\n{out}");
        assert!(!out.contains("pub inner: i64"), "got:\n{out}");
    }
}

#[cfg(test)]
mod csharp_backend_tests {
    use super::*;
    use std::process::Command;

    fn dotnet_available() -> bool {
        Command::new("dotnet")
            .arg("--version")
            .output()
            .map(|o| o.status.success())
            .unwrap_or(false)
    }

    #[test]
    fn cs_type_maps_mir_types() {
        assert_eq!(cs_type("i64"), "long");
        assert_eq!(cs_type("i32"), "long");
        assert_eq!(cs_type("f64"), "double");
        assert_eq!(cs_type("bool"), "bool");
        assert_eq!(cs_type("string"), "string");
        assert_eq!(cs_type("array<i64>"), "long[]");
        assert_eq!(cs_type("array<string>"), "string[]");
        assert_eq!(cs_type("array<array<i64>>"), "long[][]");
        assert_eq!(cs_type("struct Point"), "Point");
        assert_eq!(cs_type("enum Shape"), "Shape");
        assert_eq!(cs_type("nil"), "double");
        assert_eq!(cs_type("void"), "void");
        assert_eq!(cs_type("unknown"), "double");
    }

    #[test]
    fn cs_ident_escapes_keywords_and_numeric_temps() {
        assert_eq!(cs_ident("%0"), "t0");
        assert_eq!(cs_ident("$x"), "x");
        assert_eq!(cs_ident("class"), "@class");
        assert_eq!(cs_ident("value"), "@value");
        assert_eq!(cs_ident("normal"), "normal");
    }

    #[test]
    fn cs_string_literal_converts_escapes() {
        assert_eq!(cs_string_literal("\"a\\nb\""), "\"a\\nb\"");
        assert_eq!(cs_string_literal("\"q\\\"z\""), "\"q\\\"z\"");
        assert_eq!(cs_string_literal("\"tab\\there\""), "\"tab\\there\"");
        assert_eq!(cs_string_literal("\"back\\\\slash\""), "\"back\\\\slash\"");
    }

    #[test]
    fn csharp_emit_has_entrypoint_and_no_dollar_leak() {
        let mir = "fn main() -> i32 {\nblock0:\n  %0 = convert 1 to i64;\n  let $x: i64 = %0;\n  %1: nil = call print($x);\n  return 0;\n}\n";
        let out = emit_csharp(mir);
        assert!(out.contains("static long main()"), "got:\n{out}");
        assert!(out.contains("static void Main()"), "got:\n{out}");
        assert!(out.contains("Environment.ExitCode"), "got:\n{out}");
        // un `convert` non annoté doit être typé par sa cible (i64), pas f64
        assert!(out.contains("long t0 = (long)(1)"), "got:\n{out}");
        assert!(out.contains("long x = t0"), "got:\n{out}");
        assert!(!out.contains("$x") && !out.contains("%0"), "leak MIR nom: {out}");
    }

    #[test]
    fn csharp_field_assignment_translates_target() {
        let b = CSharpBackend;
        // la cible MIR est brute ($p2) ; la valeur est déjà traduite par le
        // émetteur générique (qui passe une expression MIR traduite).
        let stmt = b.field_assign_stmt("$p2", "x", "v + 1").expect("field assign");
        assert_eq!(stmt, "  p2.x = v + 1;\n");
    }

    #[test]
    fn csharp_enum_uses_payload_fields() {
        let defs = parse_type_defs("enum Shape { Circle (f64) }\n");
        let init = CSharpBackend
            .enum_construct(
                &defs,
                "Shape",
                "Circle",
                &["2.0".to_string()],
                "enum Shape",
            )
            .expect("enum construct");
        assert_eq!(init, "new Shape { tag = 0, v0_0 = 2.0 }");
        // et l'accès de payload couvre le même nom (v0_0)
        let line = "test %r = enum_match(%s, Shape.Circle) -> [%t1];";
        let code = CSharpBackend
            .enum_test(&defs, line)
            .expect("enum test");
        assert!(code.contains("v0_0"), "got:\n{code}");
        assert!(!code.contains('$'), "leak '$': {code}");
    }

    #[test]
    fn csharp_target_matches_interpreter_on_examples() {
        if !dotnet_available() {
            // pas de SDK .NET : le test est skip, pas échoué
            return;
        }
        let dir = env!("CARGO_MANIFEST_DIR");
        for ex in [
            "hello", "factorial", "arrays", "for_loop", "first_app", "foreach",
            "capabilities", "adhan", "structs", "enums", "strings", "mini_eval",
            "scicalc",
        ] {
            let path = format!("{dir}/examples/{ex}.mlog");
            // comme `mlc build` : load_program élargit les `use "..."`, puis
            // analyse; run_source_target(source) ne fait pas cette expansion.
            let mir = crate::analyze_program(&crate::load_program(&path).expect("load program"))
                .expect("analyze")
                .mir
                .render();
            let expected = crate::run_program(&crate::load_program(&path).expect("load program"))
                .expect("interpreter")
                .output;
            let got = build_and_run_csharp(&emit_csharp(&mir))
                .unwrap_or_else(|e| panic!("{ex} (C#): {e}"));
            assert_eq!(got, expected, "{ex} via csharp");
        }
    }
}