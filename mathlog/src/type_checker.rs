use crate::ast::{BinaryOp, Expr, Function, Literal, Pattern, Program, Stmt, Type, UnaryOp};
use crate::error::{MathlogError, Result};
use crate::semantic::{FunctionSignature, SemanticInfo};
use crate::span::Span;
use std::collections::HashMap;

/// Static value types used by the type checker and MIR. `Unknown` is used for
/// empty arrays and functions without an explicit return annotation; it is not
/// a claim that the final language has dynamic typing.
#[derive(Clone, Debug, PartialEq, Eq, Hash)]
pub enum ValueType {
    I32,
    I64,
    U8,
    F64,
    Bool,
    String,
    Array(Box<ValueType>),
    Named(String),
    Struct(String),
    Enum(String),
    Nil,
    Unknown,
}

impl ValueType {
    pub fn name(&self) -> String {
        match self {
            Self::I32 => "i32".to_string(),
            Self::I64 => "i64".to_string(),
            Self::U8 => "u8".to_string(),
            Self::F64 => "f64".to_string(),
            Self::Bool => "bool".to_string(),
            Self::String => "string".to_string(),
            Self::Array(element) => format!("array<{}>", element.name()),
            Self::Named(name) => name.clone(),
            Self::Struct(name) => format!("struct {name}"),
            Self::Enum(name) => format!("enum {name}"),
            Self::Nil => "nil".to_string(),
            Self::Unknown => "unknown".to_string(),
        }
    }

    pub fn is_integer(&self) -> bool {
        matches!(self, Self::I32 | Self::I64 | Self::U8)
    }

    pub fn is_float(&self) -> bool {
        matches!(self, Self::F64)
    }

    pub fn is_numeric(&self) -> bool {
        self.is_integer() || self.is_float()
    }
}

impl From<Type> for ValueType {
    fn from(ty: Type) -> Self {
        match ty {
            Type::I32 => Self::I32,
            Type::I64 => Self::I64,
            Type::U8 => Self::U8,
            Type::F64 => Self::F64,
            Type::Bool => Self::Bool,
            Type::String => Self::String,
            Type::Named(name) => Self::Named(name),
        }
    }
}

#[derive(Clone, Debug)]
pub enum UserType {
    Struct { fields: Vec<(String, ValueType)> },
    Enum { variants: Vec<(String, Vec<ValueType>)> },
}

#[derive(Clone, Debug)]
pub struct TypeInfo {
    pub functions: HashMap<String, FunctionSignature>,
    pub user_types: HashMap<String, UserType>,
    expression_types: HashMap<Span, ValueType>,
}

impl TypeInfo {
    pub fn expr_type(&self, expression: &Expr) -> Option<&ValueType> {
        self.expression_types.get(&expression.span())
    }

    pub fn function_signature(&self, name: &str) -> Option<&FunctionSignature> {
        self.functions.get(name)
    }
}

#[derive(Clone, Debug)]
struct BindingType {
    ty: ValueType,
    mutable: bool,
}

/// Run semantic analysis followed by static type checking.
pub fn check(program: &Program, semantic: &SemanticInfo) -> Result<TypeInfo> {
    let mut checker = TypeChecker {
        semantic,
        scopes: vec![HashMap::new()],
        current_function: None,
        loop_depth: 0,
        info: TypeInfo {
            functions: semantic.functions.clone(),
            user_types: HashMap::new(),
            expression_types: HashMap::new(),
        },
    };
    checker.register_types(program)?;

    // Module statements are processed first so function bodies can refer to
    // module bindings, just as they can when main is invoked by the interpreter.
    for statement in &program.statements {
        if !matches!(statement, Stmt::Function(_)) {
            checker.check_statement(statement)?;
        }
    }

    let functions = program
        .statements
        .iter()
        .filter_map(|statement| match statement {
            Stmt::Function(function) => Some(function.clone()),
            _ => None,
        })
        .collect::<Vec<_>>();
    for function in functions {
        checker.check_function(&function)?;
    }

    if let Some(main) = semantic.functions.get("main") {
        if !main.params.is_empty() {
            return Err(MathlogError::at(
                "main must not have parameters",
                main.span,
            ));
        }
    }
    Ok(checker.info)
}

struct TypeChecker<'a> {
    semantic: &'a SemanticInfo,
    scopes: Vec<HashMap<String, BindingType>>,
    current_function: Option<FunctionSignature>,
    loop_depth: usize,
    info: TypeInfo,
}

impl TypeChecker<'_> {
    fn check_function(&mut self, function: &Function) -> Result<()> {
        let signature = self
            .semantic
            .functions
            .get(&function.name)
            .cloned()
            .ok_or_else(|| MathlogError::at("missing function signature", function.span))?;
        self.current_function = Some(signature);
        self.scopes.push(HashMap::new());
        for parameter in &function.params {
            self.define(
                &parameter.name,
                self.resolve_type(&parameter.ty, parameter.span)?,
                false,
                parameter.span,
            )?;
        }
        let saved_loop_depth = self.loop_depth;
        self.loop_depth = 0;
        let result = self.check_statements(&function.body);
        self.loop_depth = saved_loop_depth;
        self.scopes.pop();
        self.current_function = None;
        result?;
        if function.return_type.is_some()
            && !crate::semantic::always_returns(&function.body)
        {
            return Err(MathlogError::at(
                format!("function '{}' does not return on all paths", function.name),
                function.span,
            ));
        }
        Ok(())
    }

    fn check_statements(&mut self, statements: &[Stmt]) -> Result<()> {
        for statement in statements {
            self.check_statement(statement)?;
        }
        Ok(())
    }

    fn check_statement(&mut self, statement: &Stmt) -> Result<()> {
        match statement {
            Stmt::Let {
                name,
                name_span,
                ty,
                mutable,
                value,
                ..
            } => {
                let value_type = self.check_expr(value)?;
                let binding_type = if let Some(annotation) = ty {
                    let target = self.resolve_type(annotation, *name_span)?;
                    ensure_convertible(&value_type, &target)
                        .map_err(|error| error.located(*name_span))?;
                    target
                } else {
                    value_type
                };
                self.define(name, binding_type, *mutable, *name_span)
            }
            Stmt::Expr(expression) => {
                self.check_expr(expression)?;
                Ok(())
            }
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
                let condition_type = self.check_expr(condition)?;
                expect_bool(&condition_type, condition.span())?;
                self.scopes.push(HashMap::new());
                let then_result = self.check_statements(then_branch);
                self.scopes.pop();
                then_result?;
                if let Some(else_branch) = else_branch {
                    self.scopes.push(HashMap::new());
                    let else_result = self.check_statements(else_branch);
                    self.scopes.pop();
                    else_result?;
                }
                Ok(())
            }
            Stmt::While {
                condition, body, ..
            } => {
                let condition_type = self.check_expr(condition)?;
                expect_bool(&condition_type, condition.span())?;
                self.loop_depth += 1;
                self.scopes.push(HashMap::new());
                let result = self.check_statements(body);
                self.scopes.pop();
                self.loop_depth -= 1;
                result
            }
            Stmt::For {
                var,
                var_span,
                start,
                end,
                body,
                ..
            } => {
                let start_type = self.check_expr(start)?;
                let end_type = self.check_expr(end)?;
                if !matches!(start_type, ValueType::I32 | ValueType::I64 | ValueType::U8 | ValueType::Unknown) {
                    return Err(MathlogError::at("for-loop start must be an integer", start.span()));
                }
                if !matches!(end_type, ValueType::I32 | ValueType::I64 | ValueType::U8 | ValueType::Unknown) {
                    return Err(MathlogError::at("for-loop end must be an integer", end.span()));
                }
                let loop_ty = if start_type == ValueType::Unknown || end_type == ValueType::Unknown {
                    ValueType::I64
                } else {
                    common_integer_type(&start_type, &end_type)
                };
                self.loop_depth += 1;
                self.scopes.push(HashMap::new());
                self.define(var, loop_ty, false, *var_span)?;
                let result = self.check_statements(body);
                self.scopes.pop();
                self.loop_depth -= 1;
                result
            }
            Stmt::Foreach {
                var,
                var_span,
                array,
                body,
                ..
            } => {
                let array_type = self.check_expr(array)?;
                let elem_ty = match &array_type {
                    ValueType::Array(elem) => elem.as_ref().clone(),
                    ValueType::Unknown => ValueType::I64,
                    _ => return Err(MathlogError::at("foreach iterates an array", array.span())),
                };
                self.loop_depth += 1;
                self.scopes.push(HashMap::new());
                self.define(var, elem_ty, false, *var_span)?;
                let result = self.check_statements(body);
                self.scopes.pop();
                self.loop_depth -= 1;
                result
            }
            Stmt::Return { value, span } => {
                let Some(function) = self.current_function.clone() else {
                    return Err(MathlogError::at(
                        "'return' is only valid inside a function",
                        *span,
                    ));
                };
                let value_type = match value {
                    Some(expression) => Some(self.check_expr(expression)?),
                    None => None,
                };
                if let Some(return_type) = function.return_type.clone() {
                    let target = self.resolve_type(&return_type, *span)?;
                    let Some(value_type) = value_type else {
                        return Err(MathlogError::at(
                            format!("function '{}' must return {}", function.name, target.name()),
                            *span,
                        ));
                    };
                    ensure_convertible(&value_type, &target)
                        .map_err(|error| error.located(*span))?;
                }
                Ok(())
            }
            Stmt::Break { span } | Stmt::Continue { span } => {
                if self.loop_depth == 0 {
                    Err(MathlogError::at(
                        "loop control is only valid inside a loop",
                        *span,
                    ))
                } else {
                    Ok(())
                }
            }
            Stmt::Struct(_) | Stmt::Enum(_) | Stmt::Use { .. } => Ok(()),
        }
    }

    fn check_expr(&mut self, expression: &Expr) -> Result<ValueType> {
        let ty = match expression {
            Expr::Literal { value, .. } => match value {
                Literal::Integer(value) => match i32::try_from(*value) {
                    Ok(_) => ValueType::I32,
                    Err(_) => ValueType::I64,
                },
                Literal::Float(_) => ValueType::F64,
                Literal::Bool(_) => ValueType::Bool,
                Literal::String(_) => ValueType::String,
            },
            Expr::Variable { name, span } => self.lookup(name, *span)?.ty,
            Expr::Array { elements, span } => {
                let mut element_type = ValueType::Unknown;
                for (index, element) in elements.iter().enumerate() {
                    let ty = self.check_expr(element)?;
                    if index == 0 {
                        element_type = ty;
                    } else if element_type == ValueType::Unknown {
                        element_type = ty;
                    } else if ty != ValueType::Unknown && ty != element_type {
                        return Err(MathlogError::at(
                            format!(
                                "array elements must have one type; expected {}, got {}",
                                element_type.name(),
                                ty.name()
                            ),
                            *span,
                        ));
                    }
                }
                ValueType::Array(Box::new(element_type))
            }
            Expr::Unary { op, expr, span } => {
                let inner = self.check_expr(expr)?;
                unary_type(*op, &inner).map_err(|error| error.located(*span))?
            }
            Expr::Binary {
                op,
                left,
                right,
                span,
            } => {
                // Keep evaluation and diagnostics in source order.
                let left_type = self.check_expr(left)?;
                let right_type = self.check_expr(right)?;
                binary_type(*op, &left_type, &right_type)
                    .map_err(|error| error.located(*span))?
            }
            Expr::Call { callee, args, span } => self
                .check_call(callee, args)
                .map_err(|error| error.located(*span))?,
            Expr::Index {
                target,
                index,
                span,
            } => {
                let target_type = self.check_expr(target)?;
                let index_type = self.check_expr(index)?;
                if !index_type.is_integer() && index_type != ValueType::Unknown {
                    return Err(MathlogError::at(
                        "array index must be an integer",
                        *span,
                    ));
                }
                match target_type {
                    ValueType::Array(element) => *element,
                    ValueType::Unknown => ValueType::Unknown,
                    other => {
                        return Err(MathlogError::at(
                            format!("cannot index {}", other.name()),
                            *span,
                        ))
                    }
                }
            }
            Expr::Assign { target, value, span } => match target.as_ref() {
                Expr::Variable { name, span: tspan } => {
                    let target_type = self.check_expr(target)?;
                    let binding = self.lookup(name, *tspan)?;
                    if !binding.mutable {
                        return Err(MathlogError::at(
                            format!("cannot assign to immutable variable '{name}'"),
                            target.span(),
                        ));
                    }
                    let value_type = self.check_expr(value)?;
                    ensure_assignment_compatible(&target_type, &value_type)
                        .map_err(|error| error.located(*span))?;
                    target_type
                }
                Expr::Index {
                    target: arr, index, span: ispan,
                } => {
                    let Expr::Variable { name, span: aspan } = arr.as_ref() else {
                        return Err(MathlogError::at(
                            "only assignment to a variable or an array element of a variable is supported",
                            *ispan,
                        ));
                    };
                    let arr_type = self.check_expr(arr)?;
                    let binding = self.lookup(name, *aspan)?;
                    if !binding.mutable {
                        return Err(MathlogError::at(
                            format!("cannot assign to immutable array variable '{name}'"),
                            *ispan,
                        ));
                    }
                    let element = match arr_type {
                        ValueType::Array(element) => *element,
                        other => {
                            return Err(MathlogError::at(
                                format!("cannot index a value of type {}", other.name()),
                                *ispan,
                            ))
                        }
                    };
                    let index_type = self.check_expr(index)?;
                    if !index_type.is_integer() && index_type != ValueType::Unknown {
                        return Err(MathlogError::at("array index must be an integer", *ispan));
                    }
                    let value_type = self.check_expr(value)?;
                    ensure_assignment_compatible(&element, &value_type)
                        .map_err(|error| error.located(*span))?;
                    element
                }
                Expr::Field {
                    target: base,
                    field,
                    span: fspan,
                } => {
                    let Expr::Variable { name, span: bspan } = base.as_ref() else {
                        return Err(MathlogError::at(
                            "only assignment to a struct field of a variable is supported",
                            *fspan,
                        ));
                    };
                    let binding = self.lookup(name, *bspan)?;
                    if !binding.mutable {
                        return Err(MathlogError::at(
                            format!("cannot assign to immutable variable '{name}'"),
                            *fspan,
                        ));
                    }
                    let struct_name = match &binding.ty {
                        ValueType::Struct(name) => name.clone(),
                        other => {
                            return Err(MathlogError::at(
                                format!("cannot assign a field on a value of type {}", other.name()),
                                *fspan,
                            ))
                        }
                    };
                    let field_ty = self.struct_field(&struct_name, field).ok_or_else(|| {
                        MathlogError::at(
                            format!("'{}' has no field '{field}'", struct_name),
                            *fspan,
                        )
                    })?;
                    let value_type = self.check_expr(value)?;
                    ensure_assignment_compatible(&field_ty, &value_type)
                        .map_err(|error| error.located(*span))?;
                    field_ty
                }
                _ => return Err(MathlogError::at(
                    "only variable, array-element, and struct-field assignment are supported",
                    target.span(),
                )),
            },
            Expr::StructLit { type_name, fields, span } => {
                let fields_type: Vec<(String, ValueType)> = match self.info.user_types.get(type_name) {
                    Some(UserType::Struct { fields }) => fields.clone(),
                    Some(_) => {
                        return Err(MathlogError::at(
                            format!("'{type_name}' is not a struct type"),
                            *span,
                        ))
                    }
                    None => {
                        return Err(MathlogError::at(
                            format!("unknown type '{type_name}'"),
                            *span,
                        ))
                    }
                };
                let mut provided: Vec<String> = Vec::new();
                for (field_name, value) in fields {
                    let field_ty = fields_type
                        .iter()
                        .find(|(name, _)| name.as_str() == field_name.as_str())
                                                                .map(|(_, ty)| ty)
                        .ok_or_else(|| {
                            MathlogError::at(
                                format!("'{type_name}' has no field '{field_name}'"),
                                *span,
                            )
                        })?;
                    let value_type = self.check_expr(value)?;
                    ensure_assignment_compatible(field_ty, &value_type)
                        .map_err(|error| error.located(*span))?;
                    provided.push(field_name.clone());
                }
                for (name, _) in fields_type.iter() {
                    if !provided.iter().any(|provided| provided == name) {
                        return Err(MathlogError::at(
                            format!("missing field '{name}' in {type_name} construction"),
                            *span,
                        ));
                    }
                }
                ValueType::Struct(type_name.clone())
            }
            Expr::Field { target, field, span } => {
                if let Expr::Variable { name, .. } = target.as_ref() {
                    if let Some(payload) = self.enum_variant(name, field) {
                        return match payload.is_empty() {
                            true => Ok(ValueType::Enum(name.clone())),
                            false => Err(MathlogError::at(
                                "enum variant with payload requires arguments",
                                *span,
                            )),
                        };
                    }
                }
                let target_type = self.check_expr(target)?;
                match target_type {
                    ValueType::Struct(struct_name) => match self.struct_field(&struct_name, field) {
                        Some(field_ty) => field_ty,
                        None => return Err(MathlogError::at(
                            format!("'{}' has no field '{field}'", struct_name),
                            *span,
                        )),
                    },
                    other => return Err(MathlogError::at(
                        format!("cannot access field '{field}' on {}", other.name()),
                        *span,
                    )),
                }
            },
            Expr::Cast { expr, ty, span } => {
                let source_type = self.check_expr(expr)?;
                let target_type = self.resolve_type(ty, *span)?;
                // an explicit `as` additionally allows f64 -> integer
                // (truncation toward zero, range-checked at run time)
                let float_to_integer = source_type.is_float() && target_type.is_integer();
                if !float_to_integer {
                    ensure_convertible(&source_type, &target_type)
                        .map_err(|error| error.located(*span))?;
                }
                target_type
            }
            Expr::Match { scrutinee, arms, span } => {
                let scrutinee_type = self.check_expr(scrutinee)?;
                let mut result_type: Option<ValueType> = None;
                let enum_scrutinee = match &scrutinee_type {
                    ValueType::Enum(name) => Some(name.clone()),
                    _ => None,
                };
                let mut covered: Vec<String> = Vec::new();
                let mut has_catch_all = false;
                for arm in arms {
                    self.scopes.push(HashMap::new());
                    match &arm.pattern {
                        Pattern::Wildcard { .. } => has_catch_all = true,
                        Pattern::Binding { name, .. } => {
                            self.define(name, scrutinee_type.clone(), false, arm.span)?;
                            has_catch_all = true;
                        }
                        Pattern::Literal { value, span: pattern_span } => {
                            let ok = match value {
                                Literal::Integer(_) => scrutinee_type.is_integer(),
                                Literal::Float(_) => scrutinee_type.is_float(),
                                Literal::Bool(_) => scrutinee_type == ValueType::Bool,
                                Literal::String(_) => scrutinee_type == ValueType::String,
                            } || scrutinee_type == ValueType::Unknown;
                            if !ok {
                                return Err(MathlogError::at(
                                    format!(
                                        "literal pattern does not match scrutinee type {}",
                                        scrutinee_type.name()
                                    ),
                                    *pattern_span,
                                ));
                            }
                            if let Literal::Bool(b) = value {
                                covered.push(format!("bool.{b}"));
                            }
                        }
                        Pattern::EnumVariant { type_name, variant, bindings, .. } => {
                            let payload = self.enum_variant(type_name, variant).ok_or_else(|| {
                                MathlogError::at(
                                    format!("unknown enum variant '{type_name}.{variant}'"),
                                    arm.span,
                                )
                            })?;
                            if !matches!(&scrutinee_type, ValueType::Enum(n) if n == type_name) {
                                return Err(MathlogError::at(
                                    format!(
                                        "pattern '{type_name}.{variant}' does not match scrutinee type {}",
                                        scrutinee_type.name()
                                    ),
                                    arm.span,
                                ));
                            }
                            if bindings.len() != payload.len() {
                                return Err(MathlogError::at(
                                    format!(
                                        "variant '{type_name}.{variant}' expects {} binding(s), got {}",
                                        payload.len(),
                                        bindings.len()
                                    ),
                                    arm.span,
                                ));
                            }
                            for (binding, payload_ty) in bindings.iter().zip(&payload) {
                                self.define(binding, payload_ty.clone(), false, arm.span)?;
                            }
                            covered.push(format!("{type_name}.{variant}"));
                        }
                    }
                    let body_type = self.check_expr(&arm.body)?;
                    match &result_type {
                        Some(existing)
                            if *existing != body_type
                                && *existing != ValueType::Unknown
                                && body_type != ValueType::Unknown =>
                        {
                            return Err(MathlogError::at(
                                "match arms have incompatible types",
                                arm.span,
                            ));
                        }
                        _ => result_type = Some(body_type.clone()),
                    }
                    self.scopes.pop();
                }
                if let Some(enum_name) = &enum_scrutinee {
                    if !has_catch_all {
                        // Counting arms is not enough: `match x { A => .., A => .. }`
                        // has two arms for an enum with two variants and would pass
                        // a length check while leaving `B` unhandled (runtime
                        // "no match arm matched"). Every variant must be covered.
                        let missing: Vec<String> = self
                            .enum_variant_names(enum_name)
                            .unwrap_or_default()
                            .into_iter()
                            .filter(|variant| {
                                let qualified = format!("{enum_name}.{variant}");
                                !covered.iter().any(|arm| arm == &qualified)
                            })
                            .collect();
                        if !missing.is_empty() {
                            return Err(MathlogError::at(
                                format!(
                                    "match on enum '{enum_name}' is not exhaustive: missing {}",
                                    missing.join(", ")
                                ),
                                *span,
                            ));
                        }
                    }
                } else if !has_catch_all {
                    // `true`/`false` literal arms cover a bool scrutinee
                    let bool_covered = scrutinee_type == ValueType::Bool
                        && covered.iter().any(|c| c == "bool.true")
                        && covered.iter().any(|c| c == "bool.false");
                    if !bool_covered {
                        return Err(MathlogError::at(
                            "match must be exhaustive: add a wildcard '_' or binding",
                            *span,
                        ));
                    }
                }
                result_type.unwrap_or(ValueType::Unknown)
            }
        };
        self.info.expression_types.insert(expression.span(), ty.clone());
        Ok(ty)
    }

    fn check_call(&mut self, callee: &Expr, args: &[Expr]) -> Result<ValueType> {
        // Enum variant construction: Color.Red / Shape.Circle(1.5)
        if let Expr::Field {
            target: enum_name_expr,
            field,
            span,
        } = callee
        {
            if let Expr::Variable { name, .. } = enum_name_expr.as_ref() {
                if let Some(payload) = self.enum_variant(name, field) {
                    let arg_types: Vec<ValueType> = args
                        .iter()
                        .map(|argument| self.check_expr(argument))
                        .collect::<Result<Vec<_>>>()?;
                    return match payload.is_empty() {
                        true if arg_types.is_empty() => Ok(ValueType::Enum(name.clone())),
                        false if arg_types.len() == payload.len() => {
                            for (argument, expected) in arg_types.iter().zip(&payload) {
                                ensure_convertible(argument, expected)
                                    .map_err(|error| error.located(*span))?;
                            }
                            Ok(ValueType::Enum(name.clone()))
                        }
                        _ => {
                            return Err(MathlogError::at(
                                format!("enum variant '{field}' expects {} argument(s)", payload.len()),
                                *span,
                            ))
                        }
                    };
                }
            }
        }
        let Expr::Variable { name, span } = callee else {
            return Err(MathlogError::at(
                "only named functions can be called",
                callee.span(),
            ));
        };
        let mut arg_types = Vec::with_capacity(args.len());
        for argument in args {
            arg_types.push(self.check_expr(argument)?);
        }
        match name.as_str() {
            "print" | "print_raw" => {
                if arg_types.len() != 1 {
                    return Err(MathlogError::at(
                        format!("'{name}' expects exactly one argument"),
                        *span,
                    ));
                }
                Ok(ValueType::Nil)
            }
            "len" => {
                if arg_types.len() != 1 {
                    return Err(MathlogError::at(
                        "'len' expects exactly one argument",
                        *span,
                    ));
                }
                match &arg_types[0] {
                    ValueType::Array(_) | ValueType::String | ValueType::Unknown => {
                        Ok(ValueType::I64)
                    }
                    other => Err(MathlogError::at(
                        format!("'len' does not support {}", other.name()),
                        *span,
                    )),
                }
            }
            "sin" | "cos" | "tan" | "asin" | "acos" | "atan" | "sqrt" | "abs" => {
                if arg_types.len() != 1 {
                    return Err(MathlogError::at(
                        format!("'{name}' expects exactly one argument"),
                        *span,
                    ));
                }
                ensure_convertible(&arg_types[0], &ValueType::F64)
                    .map_err(|error| error.located(*span))?;
                Ok(ValueType::F64)
            }
            "pi" => {
                if arg_types.len() != 0 {
                    return Err(MathlogError::at("'pi' takes no arguments", *span));
                }
                Ok(ValueType::F64)
            }
            "floor" | "ceil" | "round" => {
                if arg_types.len() != 1 {
                    return Err(MathlogError::at(
                        format!("'{name}' expects exactly one argument"),
                        *span,
                    ));
                }
                ensure_convertible(&arg_types[0], &ValueType::F64)
                    .map_err(|error| error.located(*span))?;
                Ok(ValueType::I64)
            }
            "format_hm" => {
                if arg_types.len() != 1 {
                    return Err(MathlogError::at(
                        "'format_hm' expects exactly one argument",
                        *span,
                    ));
                }
                ensure_convertible(&arg_types[0], &ValueType::F64)
                    .map_err(|error| error.located(*span))?;
                Ok(ValueType::String)
            }
            "char_at" => {
                if arg_types.len() != 2 {
                    return Err(MathlogError::at(
                        "'char_at' expects exactly two arguments",
                        *span,
                    ));
                }
                if arg_types[0] != ValueType::String {
                    return Err(MathlogError::at(
                        format!(
                            "'char_at' expects string as first argument, got {}",
                            arg_types[0].name()
                        ),
                        *span,
                    ));
                }
                ensure_convertible(&arg_types[1], &ValueType::I64)
                    .map_err(|error| error.located(*span))?;
                Ok(ValueType::String)
            }
            "str_slice" => {
                if arg_types.len() != 3 {
                    return Err(MathlogError::at(
                        "'str_slice' expects exactly three arguments",
                        *span,
                    ));
                }
                if arg_types[0] != ValueType::String {
                    return Err(MathlogError::at(
                        format!(
                            "'str_slice' expects string as first argument, got {}",
                            arg_types[0].name()
                        ),
                        *span,
                    ));
                }
                ensure_convertible(&arg_types[1], &ValueType::I64)
                    .map_err(|error| error.located(*span))?;
                ensure_convertible(&arg_types[2], &ValueType::I64)
                    .map_err(|error| error.located(*span))?;
                Ok(ValueType::String)
            }
            "str_contains" => {
                if arg_types.len() != 2 {
                    return Err(MathlogError::at(
                        "'str_contains' expects exactly two arguments",
                        *span,
                    ));
                }
                if arg_types[0] != ValueType::String || arg_types[1] != ValueType::String {
                    return Err(MathlogError::at(
                        format!(
                            "'str_contains' expects (string, string), got ({}, {})",
                            arg_types[0].name(),
                            arg_types[1].name()
                        ),
                        *span,
                    ));
                }
                Ok(ValueType::Bool)
            }
            _ => {
                let signature = self.semantic.functions.get(name).cloned().ok_or_else(|| {
                    MathlogError::at(format!("undefined function '{name}'"), *span)
                })?;
                if arg_types.len() != signature.params.len() {
                    return Err(MathlogError::at(
                        format!(
                            "function '{}' expects {} arguments, got {}",
                            name,
                            signature.params.len(),
                            arg_types.len()
                        ),
                        *span,
                    ));
                }
                for (argument, parameter) in arg_types.iter().zip(&signature.params) {
                    let parameter_type = self.resolve_type(parameter, *span)?;
                    ensure_convertible(argument, &parameter_type)
                        .map_err(|error| error.located(*span))?;
                }
                Ok(match &signature.return_type {
                    Some(return_type) => self.resolve_type(return_type, *span)?,
                    None => ValueType::Unknown,
                })
            }
        }
    }

    fn define(
        &mut self,
        name: &str,
        ty: ValueType,
        mutable: bool,
        span: Span,
    ) -> Result<()> {
        let scope = self.scopes.last_mut().expect("root scope exists");
        if scope.contains_key(name) {
            return Err(MathlogError::at(
                format!("variable '{name}' is already defined in this scope"),
                span,
            ));
        }
        scope.insert(
            name.to_string(),
            BindingType {
                ty,
                mutable,
            },
        );
        Ok(())
    }

    fn lookup(&self, name: &str, span: Span) -> Result<BindingType> {
        for scope in self.scopes.iter().rev() {
            if let Some(binding) = scope.get(name) {
                return Ok(binding.clone());
            }
        }
        Err(MathlogError::at(
            format!("undefined variable '{name}'"),
            span,
        ))
    }

    fn register_types(&mut self, program: &Program) -> Result<()> {
        // Pass 1: register names so forward references resolve.
        for statement in &program.statements {
            match statement {
                Stmt::Struct(definition) => {
                    if self.info.user_types.contains_key(&definition.name) {
                        return Err(MathlogError::at(
                            format!("type '{}' is already defined", definition.name),
                            definition.span,
                        ));
                    }
                    self.info.user_types.insert(
                        definition.name.clone(),
                        UserType::Struct { fields: Vec::new() },
                    );
                }
                Stmt::Enum(definition) => {
                    if self.info.user_types.contains_key(&definition.name) {
                        return Err(MathlogError::at(
                            format!("type '{}' is already defined", definition.name),
                            definition.span,
                        ));
                    }
                    self.info.user_types.insert(
                        definition.name.clone(),
                        UserType::Enum { variants: Vec::new() },
                    );
                }
                _ => {}
            }
        }
        // Pass 2: fill fields/variants, resolving Named references.
        for statement in &program.statements {
            match statement {
                Stmt::Struct(definition) => {
                    let mut fields = Vec::new();
                    for field in &definition.fields {
                        fields.push((field.name.clone(), self.resolve_type(&field.ty, field.span)?));
                    }
                    self.info.user_types
                        .insert(definition.name.clone(), UserType::Struct { fields });
                }
                Stmt::Enum(definition) => {
                    let mut variants = Vec::new();
                    for variant in &definition.variants {
                        let payload: Vec<ValueType> = match &variant.payload {
                            Some(types) => types
                                .iter()
                                .map(|ty| self.resolve_type(ty, variant.span))
                                .collect::<Result<Vec<_>>>()?,
                            None => Vec::new(),
                        };
                        variants.push((variant.name.clone(), payload));
                    }
                    self.info.user_types
                        .insert(definition.name.clone(), UserType::Enum { variants });
                }
                _ => {}
            }
        }
        Ok(())
    }

    fn resolve_type(&self, ty: &Type, span: Span) -> Result<ValueType> {
        match ty {
            Type::I32 => Ok(ValueType::I32),
            Type::I64 => Ok(ValueType::I64),
            Type::U8 => Ok(ValueType::U8),
            Type::F64 => Ok(ValueType::F64),
            Type::Bool => Ok(ValueType::Bool),
            Type::String => Ok(ValueType::String),
            Type::Named(name) => match self.info.user_types.get(name) {
                Some(UserType::Struct { .. }) => Ok(ValueType::Struct(name.clone())),
                Some(UserType::Enum { .. }) => Ok(ValueType::Enum(name.clone())),
                None => Err(MathlogError::at(format!("unknown type '{name}'"), span)),
            },
        }
    }

    fn struct_field(&self, struct_name: &str, field: &str) -> Option<ValueType> {
        match self.info.user_types.get(struct_name) {
            Some(UserType::Struct { fields }) => fields
                .iter()
                .find(|(name, _)| name.as_str() == field)
                .map(|(_, ty)| ty.clone()),
            _ => None,
        }
    }

    fn enum_variant(&self, enum_name: &str, variant: &str) -> Option<Vec<ValueType>> {
        match self.info.user_types.get(enum_name) {
            Some(UserType::Enum { variants }) => variants
                .iter()
                .find(|(name, _)| name.as_str() == variant)
                .map(|(_, payload)| payload.clone()),
            _ => None,
        }
    }

    fn enum_variant_names(&self, enum_name: &str) -> Option<Vec<String>> {
        match self.info.user_types.get(enum_name) {
            Some(UserType::Enum { variants }) => {
                Some(variants.iter().map(|(name, _)| name.clone()).collect())
            }
            _ => None,
        }
    }
}

fn expect_bool(ty: &ValueType, span: Span) -> Result<()> {
    if ty == &ValueType::Bool {
        Ok(())
    } else {
        Err(MathlogError::at(
            format!("expected bool condition, got {}", ty.name()),
            span,
        ))
    }
}

fn unary_type(op: UnaryOp, inner: &ValueType) -> Result<ValueType> {
    match op {
        UnaryOp::Not => {
            if inner == &ValueType::Bool {
                Ok(ValueType::Bool)
            } else {
                Err(MathlogError::new("'!' expects bool"))
            }
        }
        UnaryOp::Plus => {
            if inner.is_numeric() || inner == &ValueType::Unknown {
                Ok(inner.clone())
            } else {
                Err(MathlogError::new("unary '+' expects a number"))
            }
        }
        UnaryOp::Negate => {
            if inner == &ValueType::U8 {
                Err(MathlogError::new("cannot negate u8"))
            } else if inner.is_numeric() || inner == &ValueType::Unknown {
                Ok(inner.clone())
            } else {
                Err(MathlogError::new("unary '-' expects a number"))
            }
        }
    }
}

fn binary_type(op: BinaryOp, left: &ValueType, right: &ValueType) -> Result<ValueType> {
    if matches!(op, BinaryOp::And | BinaryOp::Or) {
        if left == &ValueType::Bool && right == &ValueType::Bool {
            return Ok(ValueType::Bool);
        }
        return Err(MathlogError::new("logical operators expect bool operands"));
    }
    if matches!(op, BinaryOp::Add) && left == &ValueType::String && right == &ValueType::String {
        return Ok(ValueType::String);
    }
    if matches!(op, BinaryOp::Equal | BinaryOp::NotEqual) {
        if left.is_numeric() && right.is_numeric() {
            reject_mixed_numeric(left, right)?;
            return Ok(ValueType::Bool);
        }
        if left == right
            && matches!(
                left,
                ValueType::String
                    | ValueType::Bool
                    | ValueType::Array(_)
                    | ValueType::Nil
                    | ValueType::Enum(_)
                    | ValueType::Struct(_)
            )
        {
            return Ok(ValueType::Bool);
        }
        return Err(MathlogError::new("equality requires compatible operand types"));
    }
    if matches!(
        op,
        BinaryOp::Less
            | BinaryOp::LessEqual
            | BinaryOp::Greater
            | BinaryOp::GreaterEqual
    ) {
        if left.is_numeric() && right.is_numeric() {
            reject_mixed_numeric(left, right)?;
            return Ok(ValueType::Bool);
        }
        return Err(MathlogError::new("ordering requires numeric operands"));
    }

    if left == &ValueType::Unknown || right == &ValueType::Unknown {
        return Ok(ValueType::Unknown);
    }
    if left.is_float() || right.is_float() {
        if left.is_float() && right.is_float() {
            return Ok(ValueType::F64);
        }
        return Err(MathlogError::new(
            "mixed integer/floating arithmetic requires an explicit f64 conversion",
        ));
    }
    if left.is_integer() && right.is_integer() {
        return Ok(common_integer_type(left, right));
    }
    Err(MathlogError::new("arithmetic expects numeric operands"))
}

fn common_integer_type(left: &ValueType, right: &ValueType) -> ValueType {
    if left == right {
        return left.clone();
    }
    if left == &ValueType::I64 || right == &ValueType::I64 {
        ValueType::I64
    } else if left == &ValueType::I32 || right == &ValueType::I32 {
        ValueType::I32
    } else {
        ValueType::U8
    }
}

fn reject_mixed_numeric(left: &ValueType, right: &ValueType) -> Result<()> {
    if left.is_float() != right.is_float() {
        Err(MathlogError::new(
            "mixed integer/floating comparison requires an explicit f64 conversion",
        ))
    } else {
        Ok(())
    }
}

/// Conversion at an annotated binding, parameter, or return boundary.
fn ensure_convertible(from: &ValueType, to: &ValueType) -> Result<()> {
    if from == to || from == &ValueType::Unknown || to == &ValueType::Unknown {
        return Ok(());
    }
    let integer_to_integer = from.is_integer() && to.is_integer();
    let integer_to_float = from.is_integer() && to.is_float();
    if integer_to_integer || integer_to_float {
        Ok(())
    } else {
        Err(MathlogError::new(format!(
            "cannot convert {} to {}",
            from.name(),
            to.name()
        )))
    }
}

/// Assignment is narrower than an annotated conversion boundary: in
/// particular, it never silently converts between integer and f64.
fn ensure_assignment_compatible(target: &ValueType, value: &ValueType) -> Result<()> {
    if target == value
        || target == &ValueType::Unknown
        || value == &ValueType::Unknown
        || (target.is_integer() && value.is_integer())
    {
        Ok(())
    } else {
        Err(MathlogError::new(format!(
            "cannot assign {} to {}",
            value.name(),
            target.name()
        )))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::parser::parse;
    use crate::semantic::analyze;

    fn check_source(source: &str) -> Result<TypeInfo> {
        let program = parse(source)?;
        let semantic = analyze(&program)?;
        check(&program, &semantic)
    }

    #[test]
    fn accepts_typed_functions_and_records_expression_types() {
        let program = parse("fn main() -> i32 { let x: i64 = 1; print(x + 2); return 0; }").unwrap();
        let semantic = analyze(&program).unwrap();
        let info = check(&program, &semantic).unwrap();
        let Stmt::Function(function) = &program.statements[0] else {
            panic!("expected function")
        };
        let Stmt::Expr(expression) = &function.body[1] else {
            panic!("expected expression")
        };
        assert_eq!(info.expr_type(expression), Some(&ValueType::Nil));
    }

    #[test]
    fn rejects_type_scope_and_call_errors() {
        assert!(check_source("let x: i32 = 1.0;").is_err());
        assert!(check_source("x;").is_err());
        assert!(check_source("let x = 1; x = 2;").is_err());
        assert!(check_source("1 + 2.0;").is_err());
        assert!(check_source("if 1 { }").is_err());
        assert!(check_source("fn f(x: i32) -> i32 { return x; } f();").is_err());
        assert!(check_source("let x = [1, 2.0];").is_err());
        assert!(check_source("fn f(x: i32) -> i32 { if x == 1 { return x; } }").is_err());
    }

    #[test]
    fn accepts_checked_integer_promotion_and_explicit_float_annotation() {
        assert!(check_source("let x: i64 = 1; x + 2;").is_ok());
        assert!(check_source("let x: f64 = 1; x + 2.0;").is_ok());
    }
}
