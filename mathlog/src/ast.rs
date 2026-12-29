use crate::span::Span;

#[derive(Clone, Debug, PartialEq)]
pub struct Program {
    pub module: Option<String>,
    pub statements: Vec<Stmt>,
    pub span: Span,
}

#[derive(Clone, Debug, PartialEq)]
pub enum Stmt {
    Let {
        name: String,
        name_span: Span,
        ty: Option<Type>,
        mutable: bool,
        value: Expr,
        span: Span,
    },
    Expr(Expr),
    Function(Function),
    Struct(StructDef),
    Enum(EnumDef),
    Use {
        path: String,
        span: Span,
    },
    If {
        condition: Expr,
        then_branch: Vec<Stmt>,
        else_branch: Option<Vec<Stmt>>,
        span: Span,
    },
    While {
        condition: Expr,
        body: Vec<Stmt>,
        span: Span,
    },
    For {
        var: String,
        var_span: Span,
        start: Box<Expr>,
        end: Box<Expr>,
        inclusive: bool,
        body: Vec<Stmt>,
        span: Span,
    },
    Foreach {
        var: String,
        var_span: Span,
        array: Box<Expr>,
        body: Vec<Stmt>,
        span: Span,
    },
    Return {
        value: Option<Expr>,
        span: Span,
    },
    Break {
        span: Span,
    },
    Continue {
        span: Span,
    },
}

impl Stmt {
    pub fn span(&self) -> Span {
        match self {
            Self::Let { span, .. }
            | Self::If { span, .. }
            | Self::While { span, .. }
            | Self::For { span, .. }
            | Self::Foreach { span, .. }
            | Self::Return { span, .. }
            | Self::Break { span }
            | Self::Continue { span } => *span,
            Self::Struct(definition) => definition.span,
            Self::Enum(definition) => definition.span,
            Self::Use { span, .. } => *span,
            Self::Expr(expr) => expr.span(),
            Self::Function(function) => function.span,
        }
    }
}

#[derive(Clone, Debug, PartialEq)]
pub struct Function {
    pub name: String,
    pub params: Vec<Param>,
    pub return_type: Option<Type>,
    pub body: Vec<Stmt>,
    pub span: Span,
}

#[derive(Clone, Debug, PartialEq)]
pub struct Param {
    pub name: String,
    pub ty: Type,
    pub span: Span,
}

#[derive(Clone, Debug, PartialEq)]
pub struct StructField {
    pub name: String,
    pub ty: Type,
    pub span: Span,
}

#[derive(Clone, Debug, PartialEq)]
pub struct StructDef {
    pub name: String,
    pub fields: Vec<StructField>,
    pub span: Span,
}

#[derive(Clone, Debug, PartialEq)]
pub struct EnumVariant {
    pub name: String,
    /// Tuple payload types; `None` for a unit variant.
    pub payload: Option<Vec<Type>>,
    pub span: Span,
}

#[derive(Clone, Debug, PartialEq)]
pub struct EnumDef {
    pub name: String,
    pub variants: Vec<EnumVariant>,
    pub span: Span,
}

/// Owned type syntax in the AST. It intentionally is not `Copy`: structured
/// types such as `Array(Box<Type>)` and generics must be representable without
/// weakening ownership. A compact `TypeId` interning table can be added later
/// at the MIR boundary when needed.
#[derive(Clone, Debug, PartialEq, Eq, Hash)]
pub enum Type {
    I32,
    I64,
    U8,
    F64,
    Bool,
    String,
    /// A reference to a user-defined struct or enum type by name.
    Named(String),
}

impl Type {
    pub fn from_name(name: &str) -> Option<Self> {
        match name {
            "i32" => Some(Self::I32),
            "i64" => Some(Self::I64),
            "u8" => Some(Self::U8),
            "f64" => Some(Self::F64),
            "bool" => Some(Self::Bool),
            "string" | "String" => Some(Self::String),
            _ => None,
        }
    }

    pub fn name(&self) -> &str {
        match self {
            Self::I32 => "i32",
            Self::I64 => "i64",
            Self::U8 => "u8",
            Self::F64 => "f64",
            Self::Bool => "bool",
            Self::String => "string",
            Self::Named(name) => name.as_str(),
        }
    }
}

#[derive(Clone, Debug, PartialEq)]
pub enum Pattern {
    Wildcard { span: Span },
    /// Matches a literal value: `1 => ...`, `"x" => ...`, `true => ...`, `-1 => ...`.
    Literal { value: Literal, span: Span },
    /// Binds the whole scrutinee to `name` (catch-all fallback).
    Binding { name: String, span: Span },
    /// Matches `Type.Variant`, optionally binding payload elements to names.
    EnumVariant {
        type_name: String,
        variant: String,
        bindings: Vec<String>,
        span: Span,
    },
}

#[derive(Clone, Debug, PartialEq)]
pub struct MatchArm {
    pub pattern: Pattern,
    pub body: Box<Expr>,
    pub span: Span,
}

#[derive(Clone, Debug, PartialEq)]
pub enum Expr {
    Literal {
        value: Literal,
        span: Span,
    },
    Variable {
        name: String,
        span: Span,
    },
    Array {
        elements: Vec<Expr>,
        span: Span,
    },
    Unary {
        op: UnaryOp,
        expr: Box<Expr>,
        span: Span,
    },
    Binary {
        op: BinaryOp,
        left: Box<Expr>,
        right: Box<Expr>,
        span: Span,
    },
    Call {
        callee: Box<Expr>,
        args: Vec<Expr>,
        span: Span,
    },
    Index {
        target: Box<Expr>,
        index: Box<Expr>,
        span: Span,
    },
    Assign {
        target: Box<Expr>,
        value: Box<Expr>,
        span: Span,
    },
    StructLit {
        type_name: String,
        fields: Vec<(String, Expr)>,
        span: Span,
    },
    Field {
        target: Box<Expr>,
        field: String,
        span: Span,
    },
    Match {
        scrutinee: Box<Expr>,
        arms: Vec<MatchArm>,
        span: Span,
    },
    Cast {
        expr: Box<Expr>,
        ty: Type,
        span: Span,
    },
}

impl Expr {
    pub fn span(&self) -> Span {
        match self {
            Self::Literal { span, .. }
            | Self::Variable { span, .. }
            | Self::Array { span, .. }
            | Self::Unary { span, .. }
            | Self::Binary { span, .. }
            | Self::Call { span, .. }
            | Self::Index { span, .. }
            | Self::Assign { span, .. }
            | Self::StructLit { span, .. }
            | Self::Field { span, .. }
            | Self::Match { span, .. }
            | Self::Cast { span, .. } => *span,
        }
    }
}

#[derive(Clone, Debug, PartialEq)]
pub enum Literal {
    Integer(i64),
    Float(f64),
    Bool(bool),
    String(String),
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum UnaryOp {
    Negate,
    Not,
    Plus,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum BinaryOp {
    Add,
    Subtract,
    Multiply,
    Divide,
    Remainder,
    Equal,
    NotEqual,
    Less,
    LessEqual,
    Greater,
    GreaterEqual,
    And,
    Or,
}
