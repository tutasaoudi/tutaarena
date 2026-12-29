use crate::ast::{BinaryOp, Expr, Function, Literal, Pattern, Program, Stmt, Type, UnaryOp};
use crate::error::{MathlogError, Result};
use crate::span::Span;
use crate::value::{coerce_like, coerce_to_type, Value};
use std::cmp::Ordering;
use std::collections::HashMap;

const MAX_STEPS: usize = 10_000_000;
/// Profondeur maximale d'appels imbriqués (voir `call_function`).
pub const MAX_CALL_DEPTH: usize = 1_000;

/// Match a pattern against a runtime value, returning the payload bindings
/// (or `None` if the pattern does not match).
fn match_pattern(
    pattern: &Pattern,
    value: &Value,
) -> Result<Option<Vec<(String, Value)>>> {
    match pattern {
        Pattern::Wildcard { .. } => Ok(Some(Vec::new())),
        Pattern::Binding { name, .. } => Ok(Some(vec![(name.clone(), value.clone())])),
        Pattern::Literal { value: literal, .. } => {
            let matched = match (literal, value) {
                (Literal::Integer(l), Value::I32(v)) => *l == i64::from(*v),
                (Literal::Integer(l), Value::I64(v)) => l == v,
                (Literal::Integer(l), Value::U8(v)) => *l == i64::from(*v),
                (Literal::Float(l), Value::F64(v)) => l == v,
                (Literal::Bool(l), Value::Bool(v)) => l == v,
                (Literal::String(l), Value::String(v)) => l == v,
                _ => false,
            };
            Ok(if matched { Some(Vec::new()) } else { None })
        }
        Pattern::EnumVariant {
            variant,
            bindings,
            span,
            ..
        } => match value {
            Value::Enum { variant: v, payload } if v == variant => {
                let payload = match payload {
                    Some(p) => p,
                    None => return Ok(Some(Vec::new())),
                };
                if bindings.len() != payload.len() {
                    return Err(MathlogError::at(
                        "pattern binding arity mismatch",
                        *span,
                    ));
                }
                let mut result = Vec::new();
                for (b, val) in bindings.iter().zip(payload.iter()) {
                    result.push((b.clone(), val.clone()));
                }
                Ok(Some(result))
            }
            _ => Ok(None),
        },
    }
}

/// Coerce a value to a target type, resolving `Named` struct/enum types by
/// identity (a struct value of that name, or any enum) so call arguments,
/// returns, field writes, array elements and enum payloads all work without
/// needing `&self` borrows.
fn coerce_value(value: Value, target_ty: &Type, span: Span) -> Result<Value> {
    if let Type::Named(name) = target_ty {
        match &value {
            Value::Struct { name: actual, .. } if actual == name => return Ok(value),
            Value::Enum { .. } => return Ok(value),
            _ => {}
        }
    }
    coerce_to_type(value, target_ty).map_err(|error| error.located(span))
}

#[derive(Clone, Debug)]
struct Binding {
    value: Value,
    mutable: bool,
}

#[derive(Clone, Debug)]
enum Flow {
    Normal(Value),
    Return(Value),
    Break,
    Continue,
}

/// A small tree-walking bootstrap interpreter.
///
/// It is deliberately not presented as the native Mathlog compiler. The
/// interpreter gives the grammar and semantics a executable reference while
/// MIR/LLVM and self-hosting are designed.
pub struct Interpreter {
    functions: HashMap<String, Function>,
    struct_types: HashMap<String, Vec<(String, Type)>>,
    enum_types: HashMap<String, Vec<(String, Option<Vec<Type>>)>>,
    scopes: Vec<HashMap<String, Binding>>,
    output: String,
    steps: usize,
    call_depth: usize,
}

impl Default for Interpreter {
    fn default() -> Self {
        Self::new()
    }
}

impl Interpreter {
    pub fn new() -> Self {
        Self {
            functions: HashMap::new(),
            struct_types: HashMap::new(),
            enum_types: HashMap::new(),
            scopes: vec![HashMap::new()],
            output: String::new(),
            steps: 0,
            call_depth: 0,
        }
    }

    pub fn output(&self) -> &str {
        &self.output
    }

    pub fn take_output(&mut self) -> String {
        std::mem::take(&mut self.output)
    }

    /// Execute a complete program and invoke `main` when it is defined.
    pub fn execute_program(&mut self, program: &Program) -> Result<Value> {
        self.execute(program, true)
    }

    /// Execute declarations/statements without implicitly invoking `main`.
    /// This is used by the REPL so definitions remain available between lines.
    pub fn execute_repl(&mut self, program: &Program) -> Result<Value> {
        self.execute(program, false)
    }

    fn execute(&mut self, program: &Program, call_main: bool) -> Result<Value> {
        self.steps = 0;
        self.register_functions(&program.statements)?;
        let mut last = Value::Nil;
        for statement in &program.statements {
            if matches!(
                statement,
                Stmt::Function(_) | Stmt::Struct(_) | Stmt::Enum(_) | Stmt::Use { .. }
            ) {
                continue;
            }
            match self.exec_statement(statement)? {
                Flow::Normal(value) => last = value,
                Flow::Return(_) => {
                    return Err(MathlogError::at(
                        "'return' is only valid inside a function",
                        statement.span(),
                    ))
                }
                Flow::Break => {
                    return Err(MathlogError::at(
                        "'break' is only valid inside a loop",
                        statement.span(),
                    ))
                }
                Flow::Continue => {
                    return Err(MathlogError::at(
                        "'continue' is only valid inside a loop",
                        statement.span(),
                    ))
                }
            }
        }
        if call_main && self.functions.contains_key("main") {
            return self.call_function("main", Vec::new());
        }
        Ok(last)
    }

    fn register_functions(&mut self, statements: &[Stmt]) -> Result<()> {
        for statement in statements {
            match statement {
                Stmt::Function(function) => {
                    if self.functions.contains_key(&function.name) {
                        return Err(MathlogError::at(
                            format!("function '{}' is already defined", function.name),
                            function.span,
                        ));
                    }
                    self.functions.insert(function.name.clone(), function.clone());
                }
                Stmt::Struct(definition) => {
                    if self.struct_types.contains_key(&definition.name) {
                        return Err(MathlogError::at(
                            format!("struct '{}' is already defined", definition.name),
                            definition.span,
                        ));
                    }
                    self.struct_types.insert(
                        definition.name.clone(),
                        definition
                            .fields
                            .iter()
                            .map(|field| (field.name.clone(), field.ty.clone()))
                            .collect(),
                    );
                }
                Stmt::Enum(definition) => {
                    if self.enum_types.contains_key(&definition.name) {
                        return Err(MathlogError::at(
                            format!("enum '{}' is already defined", definition.name),
                            definition.span,
                        ));
                    }
                    self.enum_types.insert(
                        definition.name.clone(),
                        definition
                            .variants
                            .iter()
                            .map(|variant| {
                                (
                                    variant.name.clone(),
                                    variant.payload.clone(),
                                )
                            })
                            .collect(),
                    );
                }
                _ => {}
            }
        }
        Ok(())
    }

    fn exec_statement(&mut self, statement: &Stmt) -> Result<Flow> {
        self.tick(statement.span())?;
        match statement {
            Stmt::Let {
                name,
                name_span,
                ty,
                mutable,
                value,
                ..
            } => {
                let value = self.eval_expr(value)?;
                let value = match ty {
                    Some(ty) => coerce_value(value, ty, *name_span)?,
                    None => value,
                };
                self.define(name, value, *mutable, *name_span)?;
                Ok(Flow::Normal(Value::Nil))
            }
            Stmt::Expr(expression) => Ok(Flow::Normal(self.eval_expr(expression)?)),
            Stmt::Function(function) => Err(MathlogError::at(
                "function declarations are only allowed at module scope",
                function.span,
            )),
            Stmt::If {
                condition,
                then_branch,
                else_branch,
                ..
            } => {
                let condition_span = condition.span();
                let condition = self.eval_expr(condition)?;
                if expect_bool(&condition, condition_span)? {
                    self.exec_block(then_branch)
                } else if let Some(else_branch) = else_branch {
                    self.exec_block(else_branch)
                } else {
                    Ok(Flow::Normal(Value::Nil))
                }
            }
            Stmt::While {
                condition, body, ..
            } => {
                let mut last = Value::Nil;
                loop {
                    self.tick(statement.span())?;
                    let condition_value = self.eval_expr(condition)?;
                    if !expect_bool(&condition_value, condition.span())? {
                        break;
                    }
                    match self.exec_block(body)? {
                        Flow::Normal(value) => last = value,
                        Flow::Continue => continue,
                        Flow::Break => break,
                        Flow::Return(value) => return Ok(Flow::Return(value)),
                    }
                }
                Ok(Flow::Normal(last))
            }
            Stmt::For {
                var,
                start,
                end,
                inclusive,
                body,
                ..
            } => {
                let start_value = self.eval_expr(start)?;
                let end_value = self.eval_expr(end)?;
                let to_i64 = |value: Value, span: Span| -> Result<i64> {
                    match value {
                        Value::I64(v) => Ok(v),
                        Value::I32(v) => Ok(v as i64),
                        Value::U8(v) => Ok(v as i64),
                        _ => Err(MathlogError::at("for-loop bounds must be integers", span)),
                    }
                };
                // The loop variable keeps the common integer type of its
                // bounds (i32 for `0..10`, i64 if either bound is i64), exactly
                // as the type checker infers it.
                let wide = matches!(start_value, Value::I64(_)) || matches!(end_value, Value::I64(_));
                let medium = matches!(start_value, Value::I32(_)) || matches!(end_value, Value::I32(_));
                let make = move |v: i64| -> Value {
                    if wide {
                        Value::I64(v)
                    } else if medium {
                        Value::I32(v as i32)
                    } else {
                        Value::U8(v as u8)
                    }
                };
                let start_i = to_i64(start_value, start.span())?;
                let end_i = to_i64(end_value, end.span())?;
                let limit = if *inclusive { end_i } else { end_i.saturating_sub(1) };
                let mut counter = start_i;
                let mut last = Value::Nil;
                while counter <= limit {
                    self.tick(statement.span())?;
                    self.scopes.push(HashMap::new());
                    self.define(var, make(counter), false, statement.span())?;
                    let flow = self.exec_block(body)?;
                    self.scopes.pop();
                    match flow {
                        Flow::Normal(value) => last = value,
                        Flow::Continue => {}
                        Flow::Break => break,
                        Flow::Return(value) => return Ok(Flow::Return(value)),
                    }
                    // #16: `for i in a..=i64::MAX` must stop instead of overflowing
                    match counter.checked_add(1) {
                        Some(next) => counter = next,
                        None => break,
                    }
                }
                Ok(Flow::Normal(last))
            }
            Stmt::Foreach {
                var,
                array,
                body,
                ..
            } => {
                let array_value = self.eval_expr(array)?;
                let items = match array_value {
                    Value::Array(values) => values,
                    _ => return Err(MathlogError::at("foreach iterates an array", array.span())),
                };
                let mut last = Value::Nil;
                for index in 0..items.len() {
                    self.tick(statement.span())?;
                    self.scopes.push(HashMap::new());
                    self.define(var, items[index].clone(), false, statement.span())?;
                    let flow = self.exec_block(body)?;
                    self.scopes.pop();
                    match flow {
                        Flow::Normal(value) => last = value,
                        Flow::Continue => {}
                        Flow::Break => break,
                        Flow::Return(value) => return Ok(Flow::Return(value)),
                    }
                }
                Ok(Flow::Normal(last))
            }
            Stmt::Return { value, span } => {
                let value = match value {
                    Some(expression) => self.eval_expr(expression)?,
                    None => Value::Nil,
                };
                let _ = span;
                Ok(Flow::Return(value))
            }
            Stmt::Break { .. } => Ok(Flow::Break),
            Stmt::Continue { .. } => Ok(Flow::Continue),
            Stmt::Struct(_) | Stmt::Enum(_) | Stmt::Use { .. } => Ok(Flow::Normal(Value::Nil)),
        }
    }

    fn exec_block(&mut self, statements: &[Stmt]) -> Result<Flow> {
        self.scopes.push(HashMap::new());
        let result = (|| {
            let mut last = Value::Nil;
            for statement in statements {
                match self.exec_statement(statement)? {
                    Flow::Normal(value) => last = value,
                    other => return Ok(other),
                }
            }
            Ok(Flow::Normal(last))
        })();
        self.scopes.pop();
        result
    }

    fn eval_expr(&mut self, expression: &Expr) -> Result<Value> {
        self.tick(expression.span())?;
        match expression {
            Expr::Literal { value, .. } => Ok(match value {
                Literal::Integer(value) => {
                    // Unsuffixed integer literals default to i32 when they
                    // fit, and to i64 otherwise. Annotations can explicitly
                    // widen them at bindings and parameters.
                    match i32::try_from(*value) {
                        Ok(value) => Value::I32(value),
                        Err(_) => Value::I64(*value),
                    }
                }
                Literal::Float(value) => Value::F64(*value),
                Literal::Bool(value) => Value::Bool(*value),
                Literal::String(value) => Value::String(value.clone()),
            }),
            Expr::Variable { name, span } => self.get_variable(name, *span),
            Expr::Array { elements, .. } => {
                let mut values = Vec::with_capacity(elements.len());
                for element in elements {
                    values.push(self.eval_expr(element)?);
                }
                Ok(Value::Array(values))
            }
            Expr::Unary { op, expr, span } => {
                let value = self.eval_expr(expr)?;
                eval_unary(*op, value).map_err(|error| error.located(*span))
            }
            Expr::Binary {
                op,
                left,
                right,
                span,
            } => self.eval_binary(*op, left, right).map_err(|error| error.located(*span)),
            Expr::Call { callee, args, span } => self
                .eval_call(callee, args)
                .map_err(|error| error.located(*span)),
            Expr::Index {
                target,
                index,
                span,
            } => {
                let target = self.eval_expr(target)?;
                let index = self.eval_expr(index)?;
                eval_index(target, index).map_err(|error| error.located(*span))
            }
            Expr::Assign {
                target, value, span, ..
            } => self
                .eval_assignment(target, value)
                .map_err(|error| error.located(*span)),
            Expr::StructLit { type_name, fields, .. } => {
                let mut field_values = Vec::with_capacity(fields.len());
                for (field_name, value) in fields {
                    field_values.push((field_name.clone(), self.eval_expr(value)?));
                }
                Ok(Value::Struct {
                    name: type_name.clone(),
                    fields: field_values,
                })
            }
            Expr::Field { target, field, span } => {
                // Enum variant construction (unit variant): Color.Red
                if let Expr::Variable { name, .. } = target.as_ref() {
                    if let Some(variants) = self.enum_types.get(name) {
                        if let Some((_, payload)) = variants.iter().find(|(v, _)| v == field) {
                            return match payload {
                                None => Ok(Value::Enum {
                                    variant: field.clone(),
                                    payload: None,
                                }),
                                Some(_) => Err(MathlogError::at(
                                    "enum variant with payload requires arguments",
                                    *span,
                                )),
                            };
                        }
                    }
                }
                let target_value = self.eval_expr(target)?;
                match target_value {
                    Value::Struct { fields, .. } => fields
                        .iter()
                        .find(|(key, _)| key == field)
                        .map(|(_, value)| value.clone())
                        .ok_or_else(|| {
                            MathlogError::at(
                                format!("struct has no field '{field}'"),
                                *span,
                            )
                        }),
                    other => Err(MathlogError::at(
                        format!("cannot access field '{field}' on {}", other.type_name()),
                        *span,
                    )),
                }
            },
            Expr::Cast { expr, ty, span } => {
                let value = self.eval_expr(expr)?;
                // explicit `as`: f64 -> integer truncates toward zero
                if let (Value::F64(f), Type::I32 | Type::I64 | Type::U8) = (&value, ty) {
                    let truncated = f.trunc();
                    if !f.is_finite() || truncated < -9.223_372_036_854_775_808e18 || truncated >= 9.223_372_036_854_775_808e18 {
                        return Err(MathlogError::at(
                            format!("{f} cannot be converted to {}", ty.name()),
                            *span,
                        ));
                    }
                    return coerce_to_type(Value::I64(truncated as i64), ty)
                        .map_err(|error| error.located(*span));
                }
                coerce_to_type(value, ty).map_err(|error| error.located(*span))
            }
            Expr::Match { scrutinee, arms, span } => {
                let value = self.eval_expr(scrutinee)?;
                for arm in arms {
                    if let Some(bindings) = match_pattern(&arm.pattern, &value)? {
                        self.scopes.push(HashMap::new());
                        for (name, val) in &bindings {
                            self.define(name, val.clone(), false, arm.span)?;
                        }
                        let result = self.eval_expr(&arm.body);
                        self.scopes.pop();
                        return result;
                    }
                }
                Err(MathlogError::at("no match arm matched", *span))
            }
        }
    }

    fn eval_binary(
        &mut self,
        op: BinaryOp,
        left: &Expr,
        right: &Expr,
    ) -> Result<Value> {
        // Logical operators are short-circuiting and require booleans.
        if matches!(op, BinaryOp::And | BinaryOp::Or) {
            let left_value = self.eval_expr(left)?;
            let left_bool = expect_bool(&left_value, left.span())?;
            if op == BinaryOp::And && !left_bool {
                return Ok(Value::Bool(false));
            }
            if op == BinaryOp::Or && left_bool {
                return Ok(Value::Bool(true));
            }
            let right_value = self.eval_expr(right)?;
            let right_bool = expect_bool(&right_value, right.span())?;
            return Ok(Value::Bool(if op == BinaryOp::And {
                left_bool && right_bool
            } else {
                left_bool || right_bool
            }));
        }

        // All other operands are evaluated from left to right.
        let left_value = self.eval_expr(left)?;
        let right_value = self.eval_expr(right)?;
        eval_binary_values(op, left_value, right_value)
    }

    fn eval_call(&mut self, callee: &Expr, args: &[Expr]) -> Result<Value> {
        // Enum variant construction: Color.Red / Shape.Circle(1.5)
        if let Expr::Field {
            target: enum_name_expr,
            field,
            span,
        } = callee
        {
            if let Expr::Variable { name, .. } = enum_name_expr.as_ref() {
                if let Some(variants) = self.enum_types.get(name) {
                    if let Some((_, payload)) = variants.iter().find(|(v, _)| v == field) {
                                                let payload = payload.clone();
                                                let mut values = Vec::with_capacity(args.len());
                        for argument in args {
                            values.push(self.eval_expr(argument)?);
                        }
                        return match payload {
                            None if values.is_empty() => Ok(Value::Enum {
                                variant: field.clone(),
                                payload: None,
                            }),
                            Some(types) if types.len() == values.len() => {
                                let mut coerced = Vec::with_capacity(values.len());
                                for (value, ty) in values.iter().zip(types) {
                                    coerced.push(
                                        coerce_value(value.clone(), &ty, *span)
                                            .map_err(|error| error.located(*span))?,
                                    );
                                }
                                Ok(Value::Enum {
                                    variant: field.clone(),
                                    payload: Some(coerced),
                                })
                            }
                            _ => {
                                return Err(MathlogError::at(
                                    format!("enum variant '{field}' expects arguments"),
                                    *span,
                                ))
                            }
                        };
                    }
                }
            }
        }
        let Expr::Variable { name, span } = callee else {
            return Err(MathlogError::at(
                "only named functions can be called in the bootstrap interpreter",
                callee.span(),
            ));
        };
        let mut values = Vec::with_capacity(args.len());
        for argument in args {
            values.push(self.eval_expr(argument)?);
        }
        match name.as_str() {
            "print" | "print_raw" => {
                if values.len() != 1 {
                    return Err(MathlogError::at(
                        format!("'{name}' expects exactly one argument"),
                        *span,
                    ));
                }
                self.output.push_str(&values[0].display_string());
                if name == "print" {
                    self.output.push('\n');
                }
                Ok(Value::Nil)
            }
            "len" => {
                if values.len() != 1 {
                    return Err(MathlogError::at(
                        "'len' expects exactly one argument",
                        *span,
                    ));
                }
                let length = match &values[0] {
                    Value::Array(values) => values.len(),
                    Value::String(value) => value.chars().count(),
                    other => {
                        return Err(MathlogError::at(
                            format!("'len' does not support {}", other.type_name()),
                            *span,
                        ))
                    }
                };
                Ok(Value::I64(length as i64))
            }
            "sin" | "cos" | "tan" | "asin" | "acos" | "atan" | "sqrt" | "abs" => {
                if values.len() != 1 {
                    return Err(MathlogError::at(
                        format!("'{name}' expects exactly one argument"),
                        *span,
                    ));
                }
                let x = arg_f64(&values, 0, *span)?;
                let result = match name.as_str() {
                    "sin" => x.sin(),
                    "cos" => x.cos(),
                    "tan" => x.tan(),
                    "asin" => x.asin(),
                    "acos" => x.acos(),
                    "atan" => x.atan(),
                    "abs" => x.abs(),
                    _ => x.sqrt(),
                };
                // #6: `sqrt(-1)`, `asin(2)`… produce NaN in IEEE arithmetic; the
                // language reports a domain error instead of printing "NaN".
                if result.is_nan() {
                    return Err(MathlogError::at(
                        format!("'{name}({x})' is undefined (domain error)"),
                        *span,
                    ));
                }
                Ok(Value::F64(result))
            }
            "pi" => {
                if values.len() != 0 {
                    return Err(MathlogError::at("'pi' takes no arguments", *span));
                }
                Ok(Value::F64(std::f64::consts::PI))
            }
            "floor" | "ceil" | "round" => {
                if values.len() != 1 {
                    return Err(MathlogError::at(
                        format!("'{name}' expects exactly one argument"),
                        *span,
                    ));
                }
                let x = arg_f64(&values, 0, *span)?;
                let result = match name.as_str() {
                    "floor" => x.floor(),
                    "ceil" => x.ceil(),
                    _ => x.round(),
                };
                // #7: `as i64` saturates silently; report values outside i64.
                if !f64_fits_i64(result) {
                    return Err(MathlogError::at(
                        format!("'{name}({x})' result does not fit in i64"),
                        *span,
                    ));
                }
                Ok(Value::I64(result as i64))
            }
            "format_hm" => {
                if values.len() != 1 {
                    return Err(MathlogError::at(
                        "'format_hm' expects exactly one argument",
                        *span,
                    ));
                }
                let minutes = arg_f64(&values, 0, *span)?;
                Ok(Value::String(format_hm_minutes(minutes)))
            }
            "char_at" => {
                if values.len() != 2 {
                    return Err(MathlogError::at(
                        "'char_at' expects exactly two arguments",
                        *span,
                    ));
                }
                let text = match &values[0] {
                    Value::String(s) => s,
                    other => {
                        return Err(MathlogError::at(
                            format!(
                                "'char_at' expects string as first argument, got {}",
                                other.type_name()
                            ),
                            *span,
                        ))
                    }
                };
                let index = arg_index(&values, 1, *span)?;
                let ch = text.chars().nth(index).ok_or_else(|| {
                    MathlogError::at(
                        format!(
                            "string index {index} out of bounds for length {}",
                            text.chars().count()
                        ),
                        *span,
                    )
                })?;
                Ok(Value::String(ch.to_string()))
            }
            "str_slice" => {
                if values.len() != 3 {
                    return Err(MathlogError::at(
                        "'str_slice' expects exactly three arguments",
                        *span,
                    ));
                }
                let text = match &values[0] {
                    Value::String(s) => s,
                    other => {
                        return Err(MathlogError::at(
                            format!(
                                "'str_slice' expects string as first argument, got {}",
                                other.type_name()
                            ),
                            *span,
                        ))
                    }
                };
                let start = arg_index(&values, 1, *span)?;
                let end = arg_index(&values, 2, *span)?;
                let chars: Vec<char> = text.chars().collect();
                if start > end || end > chars.len() {
                    return Err(MathlogError::at(
                        format!(
                            "string slice {start}..{end} out of bounds for length {}",
                            chars.len()
                        ),
                        *span,
                    ));
                }
                Ok(Value::String(chars[start..end].iter().collect()))
            }
            "str_contains" => {
                if values.len() != 2 {
                    return Err(MathlogError::at(
                        "'str_contains' expects exactly two arguments",
                        *span,
                    ));
                }
                match (&values[0], &values[1]) {
                    (Value::String(haystack), Value::String(needle)) => {
                        Ok(Value::Bool(haystack.contains(needle.as_str())))
                    }
                    (left, right) => Err(MathlogError::at(
                        format!(
                            "'str_contains' expects (string, string), got ({}, {})",
                            left.type_name(),
                            right.type_name()
                        ),
                        *span,
                    )),
                }
            }
            _ => self.call_function(name, values),
        }
    }

    fn call_function(&mut self, name: &str, args: Vec<Value>) -> Result<Value> {
        let function = self.functions.get(name).cloned().ok_or_else(|| {
            MathlogError::new(format!("undefined function '{name}'"))
        })?;
        if args.len() != function.params.len() {
            return Err(MathlogError::at(
                format!(
                    "function '{}' expects {} arguments, got {}",
                    name,
                    function.params.len(),
                    args.len()
                ),
                function.span,
            ));
        }

        let mut bindings = HashMap::new();
        for (param, value) in function.params.iter().zip(args) {
            let value = coerce_value(value, &param.ty, param.span)?;
            if bindings.contains_key(&param.name) {
                return Err(MathlogError::at(
                    format!("duplicate parameter '{}'", param.name),
                    param.span,
                ));
            }
            bindings.insert(
                param.name.clone(),
                Binding {
                    value,
                    mutable: false,
                },
            );
        }

        // #5: unbounded recursion must surface as a language error, not as a
        // native stack overflow that kills the process.
        if self.call_depth >= MAX_CALL_DEPTH {
            return Err(MathlogError::at(
                format!("maximum call depth ({MAX_CALL_DEPTH}) exceeded in '{name}' (infinite recursion?)"),
                function.span,
            ));
        }
        self.call_depth += 1;
        self.scopes.push(bindings);
        let result = self.exec_block(&function.body);
        self.scopes.pop();
        self.call_depth -= 1;
        let flow = result?;
        match flow {
            Flow::Return(value) => {
                if let Some(return_type) = function.return_type {
                    coerce_value(value, &return_type, function.span)
                } else {
                    Ok(value)
                }
            }
            Flow::Normal(_) => {
                if function.return_type.is_some() {
                    Err(MathlogError::at(
                        format!("function '{}' must return a value", name),
                        function.span,
                    ))
                } else {
                    Ok(Value::Nil)
                }
            }
            Flow::Break | Flow::Continue => Err(MathlogError::at(
                "loop control escaped a function body",
                function.span,
            )),
        }
    }

    fn eval_assignment(&mut self, target: &Expr, value: &Expr) -> Result<Value> {
        match target {
            Expr::Variable { name, span } => {
                let value = self.eval_expr(value)?;
                self.assign_variable(name, value, *span)
            }
            Expr::Index { target: arr, index, .. } => {
                let Expr::Variable { name, .. } = arr.as_ref() else {
                    return Err(MathlogError::at(
                        "only assignment to a variable or an array element of a variable is supported",
                        target.span(),
                    ));
                };
                self.assign_index(name, index, value, target.span())
            }
            Expr::Field {
                target: base,
                field,
                span: fspan,
            } => {
                let Expr::Variable { name, .. } = base.as_ref() else {
                    return Err(MathlogError::at(
                        "only assignment to a struct field of a variable is supported",
                        target.span(),
                    ));
                };
                let value = self.eval_expr(value)?;
                // Resolve the struct type from the variable's current value
                // (the variable name is not the type name).
                let struct_name = {
                    let mut resolved = None;
                    for scope in self.scopes.iter().rev() {
                        if let Some(binding) = scope.get(name) {
                            if !binding.mutable {
                                return Err(MathlogError::at(
                                    format!("cannot assign to immutable variable '{name}'"),
                                    *fspan,
                                ));
                            }
                            if let Value::Struct { name: type_name, .. } = &binding.value {
                                resolved = Some(type_name.clone());
                            }
                            break;
                        }
                    }
                    resolved.ok_or_else(|| {
                        MathlogError::at(format!("undefined variable '{name}'"), *fspan)
                    })?
                };
                let field_type = self
                    .struct_types
                    .get(&struct_name)
                    .and_then(|fields| {
                        fields
                            .iter()
                            .find(|(key, _)| key == field)
                            .map(|(_, ty)| ty.clone())
                    })
                    .ok_or_else(|| {
                        MathlogError::at(
                            format!("struct '{struct_name}' has no field '{field}'"),
                            *fspan,
                        )
                    })?;
                for scope in self.scopes.iter_mut().rev() {
                    if let Some(binding) = scope.get_mut(name) {
                        if let Value::Struct { fields, .. } = &mut binding.value {
                            if let Some((_, slot)) = fields.iter_mut().find(|(k, _)| k == field) {
                                let coerced = coerce_value(value, &field_type, *fspan)?;
                                *slot = coerced.clone();
                                return Ok(coerced);
                            }
                            return Err(MathlogError::at(
                                format!("struct has no field '{field}'"),
                                *fspan,
                            ));
                        }
                    }
                }
                Err(MathlogError::at(format!("undefined variable '{name}'"), *fspan))
            }
            _ => Err(MathlogError::at(
                "only variable, array-element, and struct-field assignment are supported",
                target.span(),
            )),
        }
    }

    /// Assign `arr[index] = value`, mutating the array held by a mutable
    /// variable in the current scope. Arrays are values (copied on read), so
    /// this mutates the array bound to `arr` in that scope only.
    fn assign_index(
        &mut self,
        arr_name: &str,
        index_expr: &Expr,
        value_expr: &Expr,
        span: Span,
    ) -> Result<Value> {
        let index_value = self.eval_expr(index_expr)?;
        let index = match index_value {
            Value::I32(v) => v as i64,
            Value::I64(v) => v,
            Value::U8(v) => v as i64,
            other => {
                return Err(MathlogError::at(
                    format!("array index must be an integer, got {}", other.type_name()),
                    span,
                ))
            }
        };
        if index < 0 {
            return Err(MathlogError::at("array index cannot be negative", span));
        }
        let value = self.eval_expr(value_expr)?;
        for scope in self.scopes.iter_mut().rev() {
            if let Some(binding) = scope.get_mut(arr_name) {
                if !binding.mutable {
                    return Err(MathlogError::at(
                        format!("cannot assign to immutable array variable '{arr_name}'"),
                        span,
                    ));
                }
                match &mut binding.value {
                    Value::Array(vec) => {
                        let idx = index as usize;
                        if idx >= vec.len() {
                            return Err(MathlogError::at(
                                format!("array index {index} is out of bounds for length {}", vec.len()),
                                span,
                            ));
                        }
                        let element_ty = vec.first().and_then(|e| e.scalar_type());
                        let coerced = match element_ty {
                            Some(ty) => coerce_value(value, &ty, span)?,
                            None => value,
                        };
                        vec[idx] = coerced.clone();
                        return Ok(coerced);
                    }
                    other => {
                        return Err(MathlogError::at(
                            format!("cannot index a value of type {} (not an array)", other.type_name()),
                            span,
                        ))
                    }
                }
            }
        }
        Err(MathlogError::at(format!("undefined variable '{arr_name}'"), span))
    }

    fn define(
        &mut self,
        name: &str,
        value: Value,
        mutable: bool,
        span: Span,
    ) -> Result<()> {
        let scope = self.scopes.last_mut().expect("a root scope always exists");
        if scope.contains_key(name) {
            return Err(MathlogError::at(
                format!("variable '{name}' is already defined in this scope"),
                span,
            ));
        }
        scope.insert(
            name.to_string(),
            Binding {
                value,
                mutable,
            },
        );
        Ok(())
    }

    fn get_variable(&self, name: &str, span: Span) -> Result<Value> {
        for scope in self.scopes.iter().rev() {
            if let Some(binding) = scope.get(name) {
                return Ok(binding.value.clone());
            }
        }
        Err(MathlogError::at(
            format!("undefined variable '{name}'"),
            span,
        ))
    }

    fn assign_variable(&mut self, name: &str, value: Value, span: Span) -> Result<Value> {
        for scope in self.scopes.iter_mut().rev() {
            if let Some(binding) = scope.get_mut(name) {
                if !binding.mutable {
                    return Err(MathlogError::at(
                        format!("cannot assign to immutable variable '{name}'"),
                        span,
                    ));
                }
                let value = coerce_like(value, &binding.value)
                    .map_err(|error| error.located(span))?;
                binding.value = value.clone();
                return Ok(value);
            }
        }
        Err(MathlogError::at(
            format!("undefined variable '{name}'"),
            span,
        ))
    }

    fn tick(&mut self, span: Span) -> Result<()> {
        self.steps += 1;
        if self.steps > MAX_STEPS {
            Err(MathlogError::at(
                format!("execution step limit ({MAX_STEPS}) exceeded"),
                span,
            ))
        } else {
            Ok(())
        }
    }
}

fn expect_bool(value: &Value, span: Span) -> Result<bool> {
    match value {
        Value::Bool(value) => Ok(*value),
        other => Err(MathlogError::at(
            format!("expected bool, got {}", other.type_name()),
            span,
        )),
    }
}

fn eval_unary(op: UnaryOp, value: Value) -> Result<Value> {
    match op {
        UnaryOp::Not => match value {
            Value::Bool(value) => Ok(Value::Bool(!value)),
            other => Err(MathlogError::new(format!(
                "'!' expects bool, got {}",
                other.type_name()
            ))),
        },
        UnaryOp::Plus => match value {
            Value::I32(_) | Value::I64(_) | Value::U8(_) | Value::F64(_) => Ok(value),
            other => Err(MathlogError::new(format!(
                "unary '+' expects a number, got {}",
                other.type_name()
            ))),
        },
        UnaryOp::Negate => match value {
            Value::I32(value) => value
                .checked_neg()
                .map(Value::I32)
                .ok_or_else(|| MathlogError::new("integer overflow in unary '-'")),
            Value::I64(value) => value
                .checked_neg()
                .map(Value::I64)
                .ok_or_else(|| MathlogError::new("integer overflow in unary '-'")),
            Value::U8(_) => Err(MathlogError::new(
                "cannot negate u8; convert to a signed type first",
            )),
            Value::F64(value) => Ok(Value::F64(-value)),
            other => Err(MathlogError::new(format!(
                "unary '-' expects a number, got {}",
                other.type_name()
            ))),
        },
    }
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum IntKind {
    I32,
    I64,
    U8,
}

fn integer_value(value: &Value) -> Option<(IntKind, i128)> {
    match value {
        Value::I32(value) => Some((IntKind::I32, i128::from(*value))),
        Value::I64(value) => Some((IntKind::I64, i128::from(*value))),
        Value::U8(value) => Some((IntKind::U8, i128::from(*value))),
        _ => None,
    }
}

fn float_value(value: &Value) -> Option<f64> {
    match value {
        Value::I32(value) => Some(f64::from(*value)),
        Value::I64(value) => Some(*value as f64),
        Value::U8(value) => Some(f64::from(*value)),
        Value::F64(value) => Some(*value),
        _ => None,
    }
}

fn common_int_kind(left: IntKind, right: IntKind) -> IntKind {
    if left == right {
        return left;
    }
    if left == IntKind::I64 || right == IntKind::I64 {
        IntKind::I64
    } else if left == IntKind::I32 || right == IntKind::I32 {
        IntKind::I32
    } else {
        IntKind::U8
    }
}

fn int_result(kind: IntKind, value: i128) -> Result<Value> {
    match kind {
        IntKind::I32 => i32::try_from(value)
            .map(Value::I32)
            .map_err(|_| MathlogError::new("integer overflow in i32 arithmetic")),
        IntKind::I64 => i64::try_from(value)
            .map(Value::I64)
            .map_err(|_| MathlogError::new("integer overflow in i64 arithmetic")),
        IntKind::U8 => u8::try_from(value)
            .map(Value::U8)
            .map_err(|_| MathlogError::new("integer overflow in u8 arithmetic")),
    }
}

fn eval_binary_values(op: BinaryOp, left: Value, right: Value) -> Result<Value> {
    match op {
        BinaryOp::Add => {
            if let (Value::String(left), Value::String(right)) = (&left, &right) {
                return Ok(Value::String(format!("{left}{right}")));
            }
        }
        BinaryOp::Equal | BinaryOp::NotEqual => {
            let equal = values_equal(&left, &right)?;
            return Ok(Value::Bool(if op == BinaryOp::Equal {
                equal
            } else {
                !equal
            }));
        }
        BinaryOp::Less
        | BinaryOp::LessEqual
        | BinaryOp::Greater
        | BinaryOp::GreaterEqual => {
            let ordering = compare_values(&left, &right)?;
            let result = match op {
                BinaryOp::Less => ordering == Ordering::Less,
                BinaryOp::LessEqual => ordering != Ordering::Greater,
                BinaryOp::Greater => ordering == Ordering::Greater,
                BinaryOp::GreaterEqual => ordering != Ordering::Less,
                _ => unreachable!(),
            };
            return Ok(Value::Bool(result));
        }
        _ => {}
    }

    let arithmetic = matches!(
        op,
        BinaryOp::Add
            | BinaryOp::Subtract
            | BinaryOp::Multiply
            | BinaryOp::Divide
            | BinaryOp::Remainder
    );
    if !arithmetic {
        return Err(MathlogError::new("unsupported binary operator"));
    }

    if matches!(&left, Value::F64(_)) || matches!(&right, Value::F64(_)) {
        if !matches!(&left, Value::F64(_)) || !matches!(&right, Value::F64(_)) {
            return Err(MathlogError::new(
                "mixed integer/floating arithmetic requires an explicit f64 conversion",
            ));
        }
        let left_number = float_value(&left).ok_or_else(|| {
            MathlogError::new(format!("expected numeric operands, got {}", left.type_name()))
        })?;
        let right_number = float_value(&right).ok_or_else(|| {
            MathlogError::new(format!("expected numeric operands, got {}", right.type_name()))
        })?;
        if matches!(op, BinaryOp::Divide | BinaryOp::Remainder) && right_number == 0.0 {
            return Err(MathlogError::new("division by zero"));
        }
        let result = match op {
            BinaryOp::Add => left_number + right_number,
            BinaryOp::Subtract => left_number - right_number,
            BinaryOp::Multiply => left_number * right_number,
            BinaryOp::Divide => left_number / right_number,
            BinaryOp::Remainder => left_number % right_number,
            _ => unreachable!(),
        };
        if !result.is_finite() {
            return Err(MathlogError::new(
                "floating-point operation produced a non-finite result",
            ));
        }
        return Ok(Value::F64(result));
    }

    let (left_kind, left_integer) = integer_value(&left).ok_or_else(|| {
        MathlogError::new(format!("expected numeric operands, got {}", left.type_name()))
    })?;
    let (right_kind, right_integer) = integer_value(&right).ok_or_else(|| {
        MathlogError::new(format!("expected numeric operands, got {}", right.type_name()))
    })?;
    if matches!(op, BinaryOp::Divide | BinaryOp::Remainder) && right_integer == 0 {
        return Err(MathlogError::new("division by zero"));
    }
    let kind = common_int_kind(left_kind, right_kind);
    let result = match op {
        BinaryOp::Add => left_integer.checked_add(right_integer),
        BinaryOp::Subtract => left_integer.checked_sub(right_integer),
        BinaryOp::Multiply => left_integer.checked_mul(right_integer),
        BinaryOp::Divide => left_integer.checked_div(right_integer),
        BinaryOp::Remainder => left_integer.checked_rem(right_integer),
        _ => unreachable!(),
    }
    .ok_or_else(|| MathlogError::new("integer overflow in arithmetic"))?;
    int_result(kind, result)
}

fn reject_mixed_numeric(left: &Value, right: &Value) -> Result<()> {
    let left_float = matches!(left, Value::F64(_));
    let right_float = matches!(right, Value::F64(_));
    let left_numeric = left_float || integer_value(left).is_some();
    let right_numeric = right_float || integer_value(right).is_some();
    if left_numeric && right_numeric && left_float != right_float {
        Err(MathlogError::new(
            "mixed integer/floating comparison requires an explicit f64 conversion",
        ))
    } else {
        Ok(())
    }
}

fn values_equal(left: &Value, right: &Value) -> Result<bool> {
    reject_mixed_numeric(left, right)?;
    if let (Value::Struct { name: n1, fields: f1 }, Value::Struct { name: n2, fields: f2 }) = (&left, &right) {
        if n1 != n2 || f1.len() != f2.len() {
            return Ok(false);
        }
        for (key, value) in f1 {
            match f2.iter().find(|(k, _)| k == key) {
                Some((_, other)) if values_equal(value, other)? => {}
                _ => return Ok(false),
            }
        }
        return Ok(true);
    }
    if let (Value::Enum { variant: v1, payload: p1 }, Value::Enum { variant: v2, payload: p2 }) =
        (&left, &right)
    {
        if v1 != v2 {
            return Ok(false);
        }
        return match (p1, p2) {
            (None, None) => Ok(true),
            (Some(a), Some(b)) if a.len() == b.len() => {
                for (x, y) in a.iter().zip(b.iter()) {
                    if !values_equal(x, y)? {
                        return Ok(false);
                    }
                }
                Ok(true)
            }
            _ => Ok(false),
        };
    }
    if integer_value(left).is_some() && integer_value(right).is_some() {
        return Ok(integer_value(left).unwrap().1 == integer_value(right).unwrap().1);
    }
    if float_value(left).is_some() && float_value(right).is_some()
        && (matches!(left, Value::F64(_)) || matches!(right, Value::F64(_)))
    {
        let left_number = float_value(left).unwrap();
        let right_number = float_value(right).unwrap();
        if left_number.is_nan() || right_number.is_nan() {
            return Err(MathlogError::new("NaN equality is not defined in bootstrap"));
        }
        return Ok(left_number == right_number);
    }
    if std::mem::discriminant(left) != std::mem::discriminant(right) {
        return Ok(false);
    }
    Ok(left == right)
}

fn compare_values(left: &Value, right: &Value) -> Result<Ordering> {
    reject_mixed_numeric(left, right)?;
    if integer_value(left).is_some() && integer_value(right).is_some() {
        return Ok(integer_value(left).unwrap().1.cmp(&integer_value(right).unwrap().1));
    }
    if float_value(left).is_some() && float_value(right).is_some()
        && (matches!(left, Value::F64(_)) || matches!(right, Value::F64(_)))
    {
        let left_number = float_value(left).unwrap();
        let right_number = float_value(right).unwrap();
        return left_number
            .partial_cmp(&right_number)
            .ok_or_else(|| MathlogError::new("unordered floating-point comparison"));
    }
    Err(MathlogError::new(format!(
        "values of type {} and {} are not ordered",
        left.type_name(),
        right.type_name()
    )))
}

fn eval_index(target: Value, index: Value) -> Result<Value> {
    let index = match index {
        Value::I32(value) if value >= 0 => value as usize,
        Value::I64(value) if value >= 0 => value as usize,
        Value::U8(value) => value as usize,
        Value::I32(_) | Value::I64(_) => {
            return Err(MathlogError::new("array index cannot be negative"))
        }
        other => {
            return Err(MathlogError::new(format!(
                "array index must be an integer, got {}",
                other.type_name()
            )))
        }
    };
    match target {
        Value::Array(values) => values.get(index).cloned().ok_or_else(|| {
            MathlogError::new(format!(
                "array index {index} is out of bounds for length {}",
                values.len()
            ))
        }),
        other => Err(MathlogError::new(format!(
            "indexing requires an array, got {}",
            other.type_name()
        ))),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::parser::parse;

    fn run(source: &str) -> Result<Value> {
        let program = parse(source)?;
        Interpreter::new().execute_program(&program)
    }

    #[test]
    fn evaluates_arithmetic_and_short_circuiting() {
        assert_eq!(run("1 + 2 * 3;").unwrap(), Value::I32(7));
        assert_eq!(run("false && (1 / 0 == 0);").unwrap(), Value::Bool(false));
        assert_eq!(run("true || (1 / 0 == 0);").unwrap(), Value::Bool(true));
    }

    #[test]
    fn executes_functions_loops_and_arrays() {
        let source = r#"
            fn sum_to(n: i64) -> i64 {
                let mut total: i64 = 0;
                let mut i: i64 = 1;
                while i <= n {
                    total = total + i;
                    i = i + 1;
                }
                return total;
            }
            fn main() -> i32 {
                let values = [1, 2, 3];
                print(sum_to(len(values)));
                return 0;
            }
        "#;
        let program = parse(source).unwrap();
        let mut interpreter = Interpreter::new();
        let value = interpreter.execute_program(&program).unwrap();
        assert_eq!(value, Value::I32(0));
        assert_eq!(interpreter.output(), "6\n");
    }

    #[test]
    fn checks_overflow_division_and_bounds() {
        assert!(run("let x: i64 = 9223372036854775807; x + 1;").is_err());
        assert!(run("let x: i32 = 2147483647; x + 1;").is_err());
        assert!(run("1 / 0;").is_err());
        assert!(run("[1][4];").is_err());
        assert!(run("1 + 2.0;").is_err());
        assert!(run("let x: f64 = 1e308; x * x;").is_err());
    }

    #[test]
    fn enforces_mutability() {
        assert!(run("let x = 1; x = 2;").is_err());
        assert_eq!(run("let mut x = 1; x = 2; x;").unwrap(), Value::I32(2));
        assert!(run("let mut x: f64 = 1.0; x = 2;").is_err());
    }

    #[test]
    fn executes_structs_fields_and_enums() {
        let source = r#"
            struct Point { x: i32, y: i32 }
            enum Color { Red, Green }
            enum Shape { Circle(f64), Square(i32) }
            fn main() -> i32 {
                let mut p = Point { x: 3, y: 4 };
                p.x = p.x + 1;
                let c = Color.Red;
                let s = Shape.Circle(1.5);
                let same = (p.x == 4) && (c == Color.Red);
                print(p.x);
                print(p.y);
                print(same);
                return 0;
            }
        "#;
        let program = parse(source).unwrap();
        let mut interpreter = Interpreter::new();
        let value = interpreter.execute_program(&program).unwrap();
        assert_eq!(value, Value::I32(0));
        assert_eq!(interpreter.output(), "4\n4\ntrue\n");
    }
}

/// Convert a call argument to an f64, allowing integer literals/values.
fn arg_f64(values: &[Value], index: usize, span: Span) -> Result<f64> {
    let value = values
        .get(index)
        .ok_or_else(|| MathlogError::at("missing argument", span))?;
    let converted = coerce_to_type(value.clone(), &crate::ast::Type::F64)
        .map_err(|error| error.located(span))?;
    match converted {
        Value::F64(f) => Ok(f),
        other => Err(MathlogError::at(
            format!("expected a number, got {}", other.type_name()),
            span,
        )),
    }
}

fn arg_index(values: &[Value], index: usize, span: Span) -> Result<usize> {
    let value = values
        .get(index)
        .ok_or_else(|| MathlogError::at("missing argument", span))?;
    match value {
        Value::I32(v) if *v >= 0 => Ok(*v as usize),
        Value::I64(v) if *v >= 0 => Ok(*v as usize),
        Value::U8(v) => Ok(*v as usize),
        Value::I32(_) | Value::I64(_) => Err(MathlogError::at(
            "string index cannot be negative",
            span,
        )),
        other => Err(MathlogError::at(
            format!("string index must be an integer, got {}", other.type_name()),
            span,
        )),
    }
}

/// Format minutes-since-midnight as a zero-padded 24-hour "HH:MM" string.
/// #8: travaille en minutes entières (floor) puis réduit modulo 1440 ; ainsi
/// `-0.001` donne `23:59` et non `24:00`, et le résultat est identique dans
/// l'interpréteur et dans les backends C/JS/Rust.
fn format_hm_minutes(minutes: f64) -> String {
    let whole = minutes.floor();
    let total = if f64_fits_i64(whole) { whole as i64 } else { 0 };
    let m = total.rem_euclid(1440);
    format!("{:02}:{:02}", m / 60, m % 60)
}

/// Vrai si `value` est fini et représentable exactement dans la plage i64
/// (`[-2^63, 2^63)`), c'est-à-dire si `value as i64` ne sature pas.
pub fn f64_fits_i64(value: f64) -> bool {
    value.is_finite() && value >= -9_223_372_036_854_775_808.0 && value < 9_223_372_036_854_775_808.0
}
