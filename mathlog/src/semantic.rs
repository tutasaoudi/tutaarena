use crate::ast::{Program, Stmt, Type};
use crate::error::{MathlogError, Result};
use crate::span::Span;
use std::collections::{HashMap, HashSet};

/// Function information shared by semantic analysis, type checking and MIR.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct FunctionSignature {
    pub name: String,
    pub params: Vec<Type>,
    pub return_type: Option<Type>,
    pub span: Span,
}

#[derive(Clone, Debug, Default)]
pub struct SemanticInfo {
    pub functions: HashMap<String, FunctionSignature>,
}

/// Perform module-level semantic checks which do not require type inference:
/// function collection, duplicate signatures, and control-flow context.
/// Name resolution and type compatibility are handled by `type_checker`.
pub fn analyze(program: &Program) -> Result<SemanticInfo> {
    let mut analyzer = SemanticAnalyzer::default();
    analyzer.collect_functions(&program.statements)?;
    analyzer.check_statements(&program.statements, true)?;
    Ok(analyzer.info)
}

/// Noms résolus avant les fonctions utilisateur par l'interpréteur, le
/// vérificateur de types et les backends (voir `eval_call` / `check_call`).
pub const BUILTIN_FUNCTIONS: &[&str] = &[
    "abs", "acos", "asin", "atan", "ceil", "char_at", "cos", "floor", "format_hm", "len", "pi",
    "print", "print_raw", "round", "sin", "sqrt", "str_contains", "str_slice", "tan",
];

#[derive(Default)]
struct SemanticAnalyzer {
    info: SemanticInfo,
    function_depth: usize,
    loop_depth: usize,
}

impl SemanticAnalyzer {
    fn collect_functions(&mut self, statements: &[Stmt]) -> Result<()> {
        for statement in statements {
            let Stmt::Function(function) = statement else {
                continue;
            };
            if BUILTIN_FUNCTIONS.contains(&function.name.as_str()) {
                return Err(MathlogError::at(
                    format!(
                        "function '{}' shadows a builtin; builtins are resolved first, so this definition would never be called — pick another name",
                        function.name
                    ),
                    function.span,
                ));
            }
            if let Some(previous) = self.info.functions.get(&function.name) {
                return Err(MathlogError::at(
                    format!(
                        "function '{}' is already defined (previous definition at bytes {}..{})",
                        function.name, previous.span.start, previous.span.end
                    ),
                    function.span,
                ));
            }
            let mut parameter_names = HashSet::new();
            for parameter in &function.params {
                if !parameter_names.insert(&parameter.name) {
                    return Err(MathlogError::at(
                        format!("duplicate parameter '{}'", parameter.name),
                        parameter.span,
                    ));
                }
            }
            self.info.functions.insert(
                function.name.clone(),
                FunctionSignature {
                    name: function.name.clone(),
                    params: function
                        .params
                        .iter()
                        .map(|parameter| parameter.ty.clone())
                        .collect(),
                    return_type: function.return_type.clone(),
                    span: function.span,
                },
            );
        }
        Ok(())
    }

    fn check_statements(&mut self, statements: &[Stmt], module_scope: bool) -> Result<()> {
        for statement in statements {
            match statement {
                Stmt::Function(function) => {
                    if !module_scope {
                        return Err(MathlogError::at(
                            "function declarations are only allowed at module scope",
                            function.span,
                        ));
                    }
                    self.check_function(function)?;
                }
                Stmt::Let { value, .. } => self.check_expr(value)?,
                Stmt::Expr(expression) => self.check_expr(expression)?,
                Stmt::If {
                    condition,
                    then_branch,
                    else_branch,
                    ..
                } => {
                    self.check_expr(condition)?;
                    self.check_statements(then_branch, false)?;
                    if let Some(else_branch) = else_branch {
                        self.check_statements(else_branch, false)?;
                    }
                }
                Stmt::While {
                    condition, body, ..
                } => {
                    self.check_expr(condition)?;
                    self.loop_depth += 1;
                    let result = self.check_statements(body, false);
                    self.loop_depth -= 1;
                    result?;
                }
                Stmt::For {
                    start, end, body, ..
                } => {
                    self.check_expr(start)?;
                    self.check_expr(end)?;
                    self.loop_depth += 1;
                    let result = self.check_statements(body, false);
                    self.loop_depth -= 1;
                    result?;
                }
                Stmt::Foreach {
                    array, body, ..
                } => {
                    self.check_expr(array)?;
                    self.loop_depth += 1;
                    let result = self.check_statements(body, false);
                    self.loop_depth -= 1;
                    result?;
                }
                Stmt::Return { value, .. } => {
                    if self.function_depth == 0 {
                        return Err(MathlogError::at(
                            "'return' is only valid inside a function",
                            statement.span(),
                        ));
                    }
                    if let Some(value) = value {
                        self.check_expr(value)?;
                    }
                }
                Stmt::Break { .. } => {
                    if self.loop_depth == 0 {
                        return Err(MathlogError::at(
                            "'break' is only valid inside a loop",
                            statement.span(),
                        ));
                    }
                }
                Stmt::Continue { .. } => {
                    if self.loop_depth == 0 {
                        return Err(MathlogError::at(
                            "'continue' is only valid inside a loop",
                            statement.span(),
                        ));
                    }
                }
                Stmt::Struct(_) | Stmt::Enum(_) | Stmt::Use { .. } => {
                    if !module_scope {
                        return Err(MathlogError::at(
                            "struct/enum declarations are only allowed at module scope",
                            statement.span(),
                        ));
                    }
                }
            }
        }
        Ok(())
    }

    /// Explicitly traverse every current expression variant. Adding a new
    /// statement/expression variant will therefore require an explicit decision
    /// here instead of being hidden by a wildcard arm.
    fn check_expr(&self, expression: &crate::ast::Expr) -> Result<()> {
        use crate::ast::Expr;
        match expression {
            Expr::Literal { .. } | Expr::Variable { .. } => Ok(()),
            Expr::Array { elements, .. } => {
                for element in elements {
                    self.check_expr(element)?;
                }
                Ok(())
            }
            Expr::Unary { expr, .. } => self.check_expr(expr),
            Expr::Binary { left, right, .. } => {
                self.check_expr(left)?;
                self.check_expr(right)
            }
            Expr::Call { callee, args, .. } => {
                self.check_expr(callee)?;
                for argument in args {
                    self.check_expr(argument)?;
                }
                Ok(())
            }
            Expr::Index { target, index, .. } => {
                self.check_expr(target)?;
                self.check_expr(index)
            }
            Expr::Assign { target, value, .. } => {
                self.check_expr(target)?;
                self.check_expr(value)
            }
            Expr::StructLit { fields, .. } => {
                for (_, value) in fields {
                    self.check_expr(value)?;
                }
                Ok(())
            }
            Expr::Field { target, .. } => self.check_expr(target),
            Expr::Cast { expr, .. } => self.check_expr(expr),
            Expr::Match { scrutinee, arms, .. } => {
                self.check_expr(scrutinee)?;
                for arm in arms {
                    self.check_expr(&arm.body)?;
                }
                Ok(())
            }
        }
    }

    fn check_function(&mut self, function: &crate::ast::Function) -> Result<()> {
        self.function_depth += 1;
        let saved_loop_depth = self.loop_depth;
        self.loop_depth = 0;
        let result = self.check_statements(&function.body, false);
        self.loop_depth = saved_loop_depth;
        self.function_depth -= 1;
        result?;
        if function.return_type.is_some() && !always_returns(&function.body) {
            return Err(MathlogError::at(
                format!("function '{}' does not return on all paths", function.name),
                function.span,
            ));
        }
        Ok(())
    }
}

/// Conservative definite-return analysis. A statement list returns on all
/// paths when one of its statements is itself definite-returning; an `if`
/// counts only when both branches do so. Loops are deliberately conservative.
pub fn always_returns(statements: &[Stmt]) -> bool {
    for statement in statements {
        let returns = match statement {
            Stmt::Return { .. } => true,
            Stmt::If {
                then_branch,
                else_branch: Some(else_branch),
                ..
            } => always_returns(then_branch) && always_returns(else_branch),
            Stmt::If { .. } => false,
            Stmt::Let { .. }
            | Stmt::Expr(_)
            | Stmt::Function(_)
            | Stmt::While { .. }
            | Stmt::For { .. }
            | Stmt::Foreach { .. }
            | Stmt::Break { .. }
            | Stmt::Continue { .. }
            | Stmt::Struct(_)
            | Stmt::Enum(_)
            | Stmt::Use { .. } => false,
        };
        if returns {
            return true;
        }
    }
    false
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::parser::parse;

    #[test]
    fn collects_signatures_and_accepts_valid_control_flow() {
        let program = parse(
            "fn f(x: i32) -> i32 { while true { if x == 1 { break; } continue; } return x; }",
        )
        .unwrap();
        let info = analyze(&program).unwrap();
        assert_eq!(info.functions["f"].params, vec![Type::I32]);
    }

    #[test]
    fn rejects_invalid_control_flow_and_duplicate_functions() {
        assert!(analyze(&parse("return 1;").unwrap()).is_err());
        assert!(analyze(&parse("while true { } break;").unwrap()).is_err());
        assert!(analyze(&parse("fn f() {} fn f() {}").unwrap()).is_err());
        assert!(analyze(&parse("fn f() { fn nested() {} }").unwrap()).is_err());
    }

    #[test]
    fn rejects_functions_that_do_not_return_on_all_paths() {
        assert!(analyze(
            &parse("fn f(x: i32) -> i32 { if x == 1 { return x; } }").unwrap()
        )
        .is_err());
        assert!(analyze(&parse("fn f(x: i32) -> i32 { if x == 1 { return x; } return 0; }").unwrap()).is_ok());
        assert!(analyze(&parse("fn f() -> i32 { while true { return 1; } }").unwrap()).is_err());
    }
}
