use crate::ast::{
    BinaryOp, EnumDef, EnumVariant, Expr, Function, Literal, MatchArm, Param, Pattern, Program, Stmt, StructDef,
    StructField, Type, UnaryOp,
};
use crate::error::{MathlogError, Result};
use crate::lexer::{lex, Token, TokenKind};
use crate::span::Span;
use std::mem::discriminant;

pub fn parse(source: &str) -> Result<Program> {
    Parser::new(lex(source)?).parse_program()
}

pub fn parse_expression_source(source: &str) -> Result<Expr> {
    let mut parser = Parser::new(lex(source)?);
    let expression = parser.parse_expression()?;
    parser.expect(TokenKind::Eof, "end of expression")?;
    Ok(expression)
}

pub struct Parser {
    allow_struct_lit: bool,
    tokens: Vec<Token>,
    current: usize,
}

impl Parser {
    pub fn new(tokens: Vec<Token>) -> Self {
        Self {
            allow_struct_lit: true,
            tokens,
            current: 0,
        }
    }

    pub fn parse_program(mut self) -> Result<Program> {
        let start = self.peek().span.start;
        let mut module = None;
        if self.consume(&TokenKind::Module) {
            let name = self.expect_identifier("module name")?;
            module = Some(name.0);
            self.expect(TokenKind::Semicolon, "';' after module declaration")?;
        }

        let mut statements = Vec::new();
        while !self.check(&TokenKind::Eof) {
            statements.push(self.parse_statement()?);
        }
        let end = self.peek().span.end;
        Ok(Program {
            module,
            statements,
            span: Span::new(start, end),
        })
    }

    fn parse_statement(&mut self) -> Result<Stmt> {
        if self.check(&TokenKind::Fn) {
            return self.parse_function().map(Stmt::Function);
        }
        if self.check(&TokenKind::Struct) {
            return self.parse_struct().map(Stmt::Struct);
        }
        if self.check(&TokenKind::Enum) {
            return self.parse_enum().map(Stmt::Enum);
        }
        if self.check(&TokenKind::Use) {
            return self.parse_use();
        }
        if self.check(&TokenKind::Let) {
            return self.parse_let();
        }
        if self.check(&TokenKind::If) {
            return self.parse_if();
        }
        if self.check(&TokenKind::While) {
            return self.parse_while();
        }
        if self.check(&TokenKind::For) {
            return self.parse_for();
        }
        if self.check(&TokenKind::Foreach) {
            return self.parse_foreach();
        }
        if self.check(&TokenKind::Return) {
            return self.parse_return();
        }
        if self.check(&TokenKind::Break) {
            let token = self.advance();
            self.expect(TokenKind::Semicolon, "';' after break")?;
            return Ok(Stmt::Break {
                span: token.span.merge(self.previous().span),
            });
        }
        if self.check(&TokenKind::Continue) {
            let token = self.advance();
            self.expect(TokenKind::Semicolon, "';' after continue")?;
            return Ok(Stmt::Continue {
                span: token.span.merge(self.previous().span),
            });
        }
        if self.check(&TokenKind::Mut) {
            return Err(self.error_here("'mut' is only allowed after 'let'"));
        }

        let expression = self.parse_expression()?;
        // A `match` used as a statement ends with its closing brace; the
        // semicolon is optional (like `if`/`while` blocks).
        if matches!(expression, Expr::Match { .. }) {
            self.consume(&TokenKind::Semicolon);
        } else {
            self.expect(TokenKind::Semicolon, "';' after expression")?;
        }
        Ok(Stmt::Expr(expression))
    }

    fn parse_function(&mut self) -> Result<Function> {
        let fn_token = self.expect(TokenKind::Fn, "'fn'")?;
        let (name, name_span) = self.expect_identifier("function name")?;
        self.expect(TokenKind::LeftParen, "'(' after function name")?;
        let mut params = Vec::new();
        if !self.check(&TokenKind::RightParen) {
            loop {
                let (param_name, param_name_span) =
                    self.expect_identifier("parameter name")?;
                self.expect(TokenKind::Colon, "':' after parameter name")?;
                let ty = self.parse_type()?;
                let span = param_name_span.merge(self.previous().span);
                params.push(Param {
                    name: param_name,
                    ty,
                    span,
                });
                if !self.consume(&TokenKind::Comma) {
                    break;
                }
                if self.check(&TokenKind::RightParen) {
                    break;
                }
            }
        }
        self.expect(TokenKind::RightParen, "')' after parameters")?;
        let return_type = if self.consume(&TokenKind::Arrow) {
            Some(self.parse_type()?)
        } else {
            None
        };
        let (body, body_span) = self.parse_block()?;
        let span = fn_token.span.merge(body_span);
        // Keep the name span in the function's diagnostic context without
        // adding another field to the public AST.
        let _ = name_span;
        Ok(Function {
            name,
            params,
            return_type,
            body,
            span,
        })
    }

    fn parse_let(&mut self) -> Result<Stmt> {
        let let_token = self.expect(TokenKind::Let, "'let'")?;
        let mutable = self.consume(&TokenKind::Mut);
        let (name, name_span) = self.expect_identifier("variable name")?;
        let ty = if self.consume(&TokenKind::Colon) {
            Some(self.parse_type()?)
        } else {
            None
        };
        self.expect(TokenKind::Equal, "'=' in let declaration")?;
        let value = self.parse_expression()?;
        self.expect(TokenKind::Semicolon, "';' after let declaration")?;
        let span = let_token.span.merge(self.previous().span);
        Ok(Stmt::Let {
            name,
            name_span,
            ty,
            mutable,
            value,
            span,
        })
    }

    fn parse_use(&mut self) -> Result<Stmt> {
        let use_token = self.expect(TokenKind::Use, "'use'")?;
        let path_token = self.advance();
        let path = match path_token.kind {
            TokenKind::String(value) => value,
            _ => {
                return Err(MathlogError::at(
                    "expected string path after 'use'",
                    path_token.span,
                ))
            }
        };
        let end = self.expect(TokenKind::Semicolon, "';' after use path")?.span;
        Ok(Stmt::Use {
            path,
            span: use_token.span.merge(end),
        })
    }

    fn parse_struct(&mut self) -> Result<StructDef> {
        let struct_token = self.expect(TokenKind::Struct, "'struct'")?;
        let (name, name_span) = self.expect_identifier("struct name")?;
        self.expect(TokenKind::LeftBrace, "'{' after struct name")?;
        let mut fields = Vec::new();
        while !self.check(&TokenKind::RightBrace) {
            let (field_name, field_name_span) = self.expect_identifier("struct field name")?;
            self.expect(TokenKind::Colon, "':' after struct field name")?;
            let ty = self.parse_type()?;
            let span = field_name_span.merge(self.previous().span);
            fields.push(StructField {
                name: field_name,
                ty,
                span,
            });
            if !self.consume(&TokenKind::Comma) {
                break;
            }
            if self.check(&TokenKind::RightBrace) {
                break;
            }
        }
        let close = self.expect(TokenKind::RightBrace, "'}' after struct fields")?;
        let _ = name_span;
        Ok(StructDef {
            name,
            fields,
            span: struct_token.span.merge(close.span),
        })
    }

    fn parse_enum(&mut self) -> Result<EnumDef> {
        let enum_token = self.expect(TokenKind::Enum, "'enum'")?;
        let (name, _) = self.expect_identifier("enum name")?;
        self.expect(TokenKind::LeftBrace, "'{' after enum name")?;
        let mut variants = Vec::new();
        while !self.check(&TokenKind::RightBrace) {
            let (variant_name, variant_span) = self.expect_identifier("enum variant name")?;
            let payload = if self.consume(&TokenKind::LeftParen) {
                let mut types = Vec::new();
                loop {
                    types.push(self.parse_type()?);
                    if !self.consume(&TokenKind::Comma) {
                        break;
                    }
                    if self.check(&TokenKind::RightParen) {
                        break;
                    }
                }
                self.expect(TokenKind::RightParen, "')' after variant payload")?;
                Some(types)
            } else {
                None
            };
            let span = variant_span.merge(self.previous().span);
            variants.push(EnumVariant {
                name: variant_name,
                payload,
                span,
            });
            if !self.consume(&TokenKind::Comma) {
                break;
            }
            if self.check(&TokenKind::RightBrace) {
                break;
            }
        }
        let close = self.expect(TokenKind::RightBrace, "'}' after enum variants")?;
        Ok(EnumDef {
            name,
            variants,
            span: enum_token.span.merge(close.span),
        })
    }

    fn parse_if(&mut self) -> Result<Stmt> {
        let if_token = self.expect(TokenKind::If, "'if'")?;
        // Parentheses are ordinary grouping handled by parse_primary, so
        // `if (a % b) == 0 {` keeps the whole comparison as the condition.
        let condition = self.parse_expression()?;
        let (then_branch, then_span) = self.parse_block()?;
        let mut end_span = then_span;
        let else_branch = if self.consume(&TokenKind::Else) {
            if self.check(&TokenKind::If) {
                let else_if = self.parse_if()?;
                end_span = else_if.span();
                Some(vec![else_if])
            } else {
                let (branch, branch_span) = self.parse_block()?;
                end_span = branch_span;
                Some(branch)
            }
        } else {
            None
        };
        Ok(Stmt::If {
            condition,
            then_branch,
            else_branch,
            span: if_token.span.merge(end_span),
        })
    }

    fn parse_while(&mut self) -> Result<Stmt> {
        let while_token = self.expect(TokenKind::While, "'while'")?;
        // Parentheses are ordinary grouping handled by parse_primary, so
        // `if (a % b) == 0 {` keeps the whole comparison as the condition.
        let condition = self.parse_expression()?;
        let (body, body_span) = self.parse_block()?;
        Ok(Stmt::While {
            condition,
            body,
            span: while_token.span.merge(body_span),
        })
    }

    fn parse_for(&mut self) -> Result<Stmt> {
        let for_token = self.expect(TokenKind::For, "'for'")?;
        let var = self.expect_identifier("loop variable")?;
        self.expect(TokenKind::In, "'in' after loop variable")?;
        let start = self.parse_expression()?;
        let inclusive = if self.consume(&TokenKind::DotDotEq) {
            true
        } else {
            self.expect(TokenKind::DotDot, "'..' or '..=' after start expression")?;
            false
        };
        let end = self.parse_expression()?;
        let (body, body_span) = self.parse_block()?;
        Ok(Stmt::For {
            var: var.0,
            var_span: var.1,
            start: Box::new(start),
            end: Box::new(end),
            inclusive,
            body,
            span: for_token.span.merge(body_span),
        })
    }

    fn parse_foreach(&mut self) -> Result<Stmt> {
        let foreach_token = self.expect(TokenKind::Foreach, "'foreach'")?;
        let var = self.expect_identifier("loop variable")?;
        self.expect(TokenKind::In, "'in' after loop variable")?;
        let array = self.parse_expression()?;
        let (body, body_span) = self.parse_block()?;
        Ok(Stmt::Foreach {
            var: var.0,
            var_span: var.1,
            array: Box::new(array),
            body,
            span: foreach_token.span.merge(body_span),
        })
    }

    fn parse_return(&mut self) -> Result<Stmt> {
        let return_token = self.expect(TokenKind::Return, "'return'")?;
        let value = if self.check(&TokenKind::Semicolon) || self.check(&TokenKind::RightBrace) {
            None
        } else {
            Some(self.parse_expression()?)
        };
        self.expect(TokenKind::Semicolon, "';' after return statement")?;
        Ok(Stmt::Return {
            value,
            span: return_token.span.merge(self.previous().span),
        })
    }

    fn parse_block(&mut self) -> Result<(Vec<Stmt>, Span)> {
        let open = self.expect(TokenKind::LeftBrace, "'{' to start block")?;
        let mut statements = Vec::new();
        while !self.check(&TokenKind::RightBrace) {
            if self.check(&TokenKind::Eof) {
                return Err(self.error_here("unterminated block; expected '}'"));
            }
            statements.push(self.parse_statement()?);
        }
        let close = self.expect(TokenKind::RightBrace, "'}' to end block")?;
        Ok((statements, open.span.merge(close.span)))
    }

    fn parse_type(&mut self) -> Result<Type> {
        let token = self.advance();
        if let TokenKind::Ident(name) = token.kind {
            if let Some(ty) = Type::from_name(&name) {
                return Ok(ty);
            }
            // User-defined struct/enum type reference; resolved by the type
            // checker against the declared type registry.
            return Ok(Type::Named(name));
        }
        Err(MathlogError::at("expected a type name", token.span))
    }

    fn parse_expression(&mut self) -> Result<Expr> {
        self.parse_assignment()
    }

    fn parse_assignment(&mut self) -> Result<Expr> {
        let target = self.parse_or()?;
        let compound = match self.peek().kind {
            TokenKind::PlusEq => Some(BinaryOp::Add),
            TokenKind::MinusEq => Some(BinaryOp::Subtract),
            TokenKind::StarEq => Some(BinaryOp::Multiply),
            TokenKind::SlashEq => Some(BinaryOp::Divide),
            TokenKind::PercentEq => Some(BinaryOp::Remainder),
            _ => None,
        };
        if let Some(op) = compound {
            // `x op= v`, `a[i] op= v` and `s.f op= v` desugar to
            // `target = target op v` (the index/field expression is evaluated
            // twice, like in the bootstrap interpreter's plain assignment).
            if !matches!(target, Expr::Variable { .. } | Expr::Index { .. } | Expr::Field { .. }) {
                return Err(self.error_here(
                    "compound assignment target must be a variable, an array element or a field",
                ));
            }
            self.advance(); // consume the compound operator
            let value = self.parse_assignment()?;
            let span = target.span().merge(value.span());
            let rhs = Expr::Binary {
                op,
                left: Box::new(target.clone()),
                right: Box::new(value),
                span,
            };
            return Ok(Expr::Assign {
                target: Box::new(target),
                value: Box::new(rhs),
                span,
            });
        }
        if self.consume(&TokenKind::Equal) {
            let value = self.parse_assignment()?;
            let span = target.span().merge(value.span());
            Ok(Expr::Assign {
                target: Box::new(target),
                value: Box::new(value),
                span,
            })
        } else {
            Ok(target)
        }
    }

    fn parse_or(&mut self) -> Result<Expr> {
        self.parse_left_associative(Self::parse_and, &[TokenKind::PipePipe], |op| {
            if op == TokenKind::PipePipe {
                BinaryOp::Or
            } else {
                unreachable!()
            }
        })
    }

    fn parse_and(&mut self) -> Result<Expr> {
        self.parse_left_associative(Self::parse_equality, &[TokenKind::AmpAmp], |op| {
            if op == TokenKind::AmpAmp {
                BinaryOp::And
            } else {
                unreachable!()
            }
        })
    }

    fn parse_equality(&mut self) -> Result<Expr> {
        self.parse_left_associative(
            Self::parse_comparison,
            &[TokenKind::EqualEqual, TokenKind::BangEqual],
            |op| match op {
                TokenKind::EqualEqual => BinaryOp::Equal,
                TokenKind::BangEqual => BinaryOp::NotEqual,
                _ => unreachable!(),
            },
        )
    }

    fn parse_comparison(&mut self) -> Result<Expr> {
        self.parse_left_associative(
            Self::parse_term,
            &[
                TokenKind::Less,
                TokenKind::LessEqual,
                TokenKind::Greater,
                TokenKind::GreaterEqual,
            ],
            |op| match op {
                TokenKind::Less => BinaryOp::Less,
                TokenKind::LessEqual => BinaryOp::LessEqual,
                TokenKind::Greater => BinaryOp::Greater,
                TokenKind::GreaterEqual => BinaryOp::GreaterEqual,
                _ => unreachable!(),
            },
        )
    }

    fn parse_term(&mut self) -> Result<Expr> {
        self.parse_left_associative(
            Self::parse_factor,
            &[TokenKind::Plus, TokenKind::Minus],
            |op| match op {
                TokenKind::Plus => BinaryOp::Add,
                TokenKind::Minus => BinaryOp::Subtract,
                _ => unreachable!(),
            },
        )
    }

    fn parse_factor(&mut self) -> Result<Expr> {
        self.parse_left_associative(
            Self::parse_cast,
            &[TokenKind::Star, TokenKind::Slash, TokenKind::Percent],
            |op| match op {
                TokenKind::Star => BinaryOp::Multiply,
                TokenKind::Slash => BinaryOp::Divide,
                TokenKind::Percent => BinaryOp::Remainder,
                _ => unreachable!(),
            },
        )
    }

    fn parse_cast(&mut self) -> Result<Expr> {
        let mut expression = self.parse_unary()?;
        while matches!(self.peek().kind, TokenKind::As) {
            self.advance();
            let ty = self.parse_type()?;
            let span = expression.span().merge(self.previous().span);
            expression = Expr::Cast {
                expr: Box::new(expression),
                ty,
                span,
            };
        }
        Ok(expression)
    }

    fn parse_left_associative(
        &mut self,
        next: fn(&mut Self) -> Result<Expr>,
        operators: &[TokenKind],
        map_operator: fn(TokenKind) -> BinaryOp,
    ) -> Result<Expr> {
        let mut expression = next(self)?;
        loop {
            let operator = self.peek().kind.clone();
            if !operators.iter().any(|candidate| discriminant(candidate) == discriminant(&operator)) {
                break;
            }
            self.advance();
            let right = next(self)?;
            let span = expression.span().merge(right.span());
            expression = Expr::Binary {
                op: map_operator(operator),
                left: Box::new(expression),
                right: Box::new(right),
                span,
            };
        }
        Ok(expression)
    }

    fn parse_unary(&mut self) -> Result<Expr> {
        let operator = self.peek().kind.clone();
        let op = match operator {
            TokenKind::Bang => Some(UnaryOp::Not),
            TokenKind::Minus => Some(UnaryOp::Negate),
            TokenKind::Plus => Some(UnaryOp::Plus),
            _ => None,
        };
        if let Some(op) = op {
            let token = self.advance();
            let expression = self.parse_unary()?;
            let span = token.span.merge(expression.span());
            // `-<integer literal>` is folded into the literal so that the most
            // negative i64 (whose magnitude does not fit in i64) is writable.
            if op == UnaryOp::Negate {
                if let Expr::Literal { value: Literal::Integer(value), .. } = &expression {
                    return Ok(Expr::Literal {
                        value: Literal::Integer(value.wrapping_neg()),
                        span,
                    });
                }
            }
            Ok(Expr::Unary {
                op,
                expr: Box::new(expression),
                span,
            })
        } else {
            self.parse_postfix()
        }
    }

    fn parse_postfix(&mut self) -> Result<Expr> {
        let mut expression = self.parse_primary()?;
        loop {
            if self.consume(&TokenKind::LeftParen) {
                let mut args = Vec::new();
                if !self.check(&TokenKind::RightParen) {
                    loop {
                        args.push(self.parse_expression()?);
                        if !self.consume(&TokenKind::Comma) {
                            break;
                        }
                        if self.check(&TokenKind::RightParen) {
                            break;
                        }
                    }
                }
                let close = self.expect(TokenKind::RightParen, "')' after arguments")?;
                let span = expression.span().merge(close.span);
                expression = Expr::Call {
                    callee: Box::new(expression),
                    args,
                    span,
                };
            } else if self.consume(&TokenKind::LeftBracket) {
                let index = self.parse_expression()?;
                let close = self.expect(TokenKind::RightBracket, "']' after index")?;
                let span = expression.span().merge(close.span);
                expression = Expr::Index {
                    target: Box::new(expression),
                    index: Box::new(index),
                    span,
                };
            } else if self.consume(&TokenKind::Colon) && self.check(&TokenKind::Colon) {
                // Enum variant construction: Shape::Circle(1.5) / Color.Red
                self.advance(); // second ':'
                let (field, field_span) = self.expect_identifier("variant name")?;
                let span = expression.span().merge(field_span);
                expression = Expr::Field {
                    target: Box::new(expression),
                    field,
                    span,
                };
            } else if self.consume(&TokenKind::Dot) {
                let (field, field_span) = self.expect_identifier("field name")?;
                let span = expression.span().merge(field_span);
                expression = Expr::Field {
                    target: Box::new(expression),
                    field,
                    span,
                };
            } else {
                break;
            }
        }
        Ok(expression)
    }

    /// `match <expr> { Pattern => <expr>, ... }` — an expression; all arms must
    /// share a type (checked by the type checker).
    fn parse_match_expression(&mut self) -> Result<Expr> {
        let match_token = self.advance(); // 'match'
        // Le scrutinee ne peut pas être interprété comme un littéral de struct :
        // sinon `match s { ... }` fond le `{` en champ de struct.
        let saved_struct_lit = self.allow_struct_lit;
        self.allow_struct_lit = false;
        let scrutinee = self.parse_expression()?;
        self.allow_struct_lit = saved_struct_lit;
        self.expect(TokenKind::LeftBrace, "'{' after match scrutinee")?;
        let mut arms = Vec::new();
        if !self.check(&TokenKind::RightBrace) {
            loop {
                let arm_start = self.peek().span;
                let pattern = self.parse_pattern()?;
                self.expect(TokenKind::FatArrow, "'=>' in match arm")?;
                let body = self.parse_expression()?;
                let body_span = body.span();
                arms.push(MatchArm {
                    pattern,
                    body: Box::new(body),
                    span: arm_start.merge(body_span),
                });
                if self.consume(&TokenKind::Comma) {
                    // virgule finale tolérée avant '}'
                    if self.check(&TokenKind::RightBrace) {
                        break;
                    }
                    continue;
                }
                if self.check(&TokenKind::RightBrace) {
                    break;
                }
                return Err(MathlogError::at(
                    "expected ',' or '}' in match arms",
                    self.peek().span,
                ));
            }
        }
        let close = self.expect(TokenKind::RightBrace, "'}' after match arms")?;
        Ok(Expr::Match {
            scrutinee: Box::new(scrutinee),
            arms,
            span: match_token.span.merge(close.span),
        })
    }

    fn parse_pattern(&mut self) -> Result<Pattern> {
        let token = self.peek().clone();
        match &token.kind {
            // literal patterns: integers, floats, strings, booleans, `-n`
            TokenKind::Integer(value) => {
                self.advance();
                Ok(Pattern::Literal { value: Literal::Integer(*value), span: token.span })
            }
            TokenKind::Float(value) => {
                self.advance();
                Ok(Pattern::Literal { value: Literal::Float(*value), span: token.span })
            }
            TokenKind::String(value) => {
                self.advance();
                Ok(Pattern::Literal { value: Literal::String(value.clone()), span: token.span })
            }
            TokenKind::True => {
                self.advance();
                Ok(Pattern::Literal { value: Literal::Bool(true), span: token.span })
            }
            TokenKind::False => {
                self.advance();
                Ok(Pattern::Literal { value: Literal::Bool(false), span: token.span })
            }
            TokenKind::Minus => {
                self.advance();
                let number = self.advance();
                let span = token.span.merge(number.span);
                match number.kind {
                    TokenKind::Integer(value) => Ok(Pattern::Literal {
                        value: Literal::Integer(value.wrapping_neg()),
                        span,
                    }),
                    TokenKind::Float(value) => Ok(Pattern::Literal {
                        value: Literal::Float(-value),
                        span,
                    }),
                    _ => Err(MathlogError::at("expected a number after '-' in pattern", number.span)),
                }
            }
            TokenKind::Ident(name) if name == "_" => {
                self.advance();
                Ok(Pattern::Wildcard { span: token.span })
            }
            TokenKind::Ident(name) => {
                    // `Type.Variant( bindings )?`, `Type::Variant( bindings )?`
                    // ou une simple binding (catch-all).
                    let next_is_dot = self
                        .tokens
                        .get(self.current + 1)
                        .map(|t| t.kind.clone()) == Some(TokenKind::Dot);
                    let next_is_double_colon = self.tokens.get(self.current + 1).map(|t| t.kind.clone())
                        == Some(TokenKind::Colon)
                        && self.tokens.get(self.current + 2).map(|t| t.kind.clone())
                            == Some(TokenKind::Colon);
                    let is_variant = next_is_dot || next_is_double_colon;
                    if is_variant {
                        let type_name = match &token.kind {
                            TokenKind::Ident(n) => n.clone(),
                            _ => unreachable!(),
                        };
                        self.advance(); // type name
                        // `::` lexes as two ':' tokens; accept both spellings.
                        if self.check(&TokenKind::Colon)
                            && self.tokens.get(self.current + 1).map(|t| t.kind.clone()) == Some(TokenKind::Colon)
                        {
                            self.advance();
                            self.advance();
                        } else {
                            self.advance(); // '.'
                        }
                    let variant_token = self.advance();
                    let variant = match variant_token.kind {
                        TokenKind::Ident(v) => v,
                        _ => {
                            return Err(MathlogError::at(
                                "expected enum variant name",
                                variant_token.span,
                            ))
                        }
                    };
                    let mut bindings = Vec::new();
                    if self.check(&TokenKind::LeftParen) {
                        self.advance();
                        if !self.check(&TokenKind::RightParen) {
                            loop {
                                let (b, _) = self.expect_identifier("pattern binding name")?;
                                bindings.push(b);
                                if !self.consume(&TokenKind::Comma) {
                                    break;
                                }
                                if self.check(&TokenKind::RightParen) {
                                    break;
                                }
                            }
                        }
                        self.expect(TokenKind::RightParen, "')' after pattern bindings")?;
                    }
                    Ok(Pattern::EnumVariant {
                        type_name,
                        variant,
                        bindings,
                        span: token.span.merge(variant_token.span),
                    })
                } else {
                    self.advance();
                    Ok(Pattern::Binding {
                        name: name.clone(),
                        span: token.span,
                    })
                }
            }
            _ => Err(MathlogError::at(
                "expected a pattern: a literal (1, \"x\", true), `Type.Variant(..)`, a binding name or `_`",
                token.span,
            )),
        }
    }

    fn parse_primary(&mut self) -> Result<Expr> {
        if self.check(&TokenKind::Match) {
            return self.parse_match_expression();
        }
        let token = self.advance();
        let span = token.span;
        match token.kind {
            TokenKind::Integer(value) => {
                // the lexer encodes 9223372036854775808 as i64::MIN; it is
                // only legal right after a unary minus (see parse_unary)
                let negated = self.current >= 2
                    && matches!(self.tokens[self.current - 2].kind, TokenKind::Minus);
                if value == i64::MIN && !negated {
                    return Err(MathlogError::at("integer literal does not fit in i64", span));
                }
                Ok(Expr::Literal {
                    value: Literal::Integer(value),
                    span,
                })
            }
            TokenKind::Float(value) => Ok(Expr::Literal {
                value: Literal::Float(value),
                span,
            }),
            TokenKind::String(value) => Ok(Expr::Literal {
                value: Literal::String(value),
                span,
            }),
            TokenKind::True => Ok(Expr::Literal {
                value: Literal::Bool(true),
                span,
            }),
            TokenKind::False => Ok(Expr::Literal {
                value: Literal::Bool(false),
                span,
            }),
            TokenKind::Ident(name) => {
                if self.allow_struct_lit
                    && self.check(&TokenKind::LeftBrace)
                    && self.struct_literal_body_follows()
                {
                    // Struct literal: Point { x: 1, y: 2 }
                    self.advance(); // '{'
                    let mut fields = Vec::new();
                    if !self.check(&TokenKind::RightBrace) {
                        loop {
                            let (field_name, field_span) =
                                self.expect_identifier("struct field name")?;
                            self.expect(TokenKind::Colon, "':' after struct field name")?;
                            let value = self.parse_expression()?;
                            fields.push((field_name, value));
                            if !self.consume(&TokenKind::Comma) {
                                break;
                            }
                            if self.check(&TokenKind::RightBrace) {
                                break;
                            }
                            let _ = field_span;
                        }
                    }
                    let close = self.expect(TokenKind::RightBrace, "'}' after struct literal")?;
                    Ok(Expr::StructLit {
                        type_name: name,
                        fields,
                        span: span.merge(close.span),
                    })
                } else {
                    Ok(Expr::Variable { name, span })
                }
            }
            TokenKind::LeftParen => {
                let expression = self.parse_expression()?;
                self.expect(TokenKind::RightParen, "')' after expression")?;
                Ok(expression)
            }
            TokenKind::LeftBracket => {
                let mut elements = Vec::new();
                if !self.check(&TokenKind::RightBracket) {
                    loop {
                        elements.push(self.parse_expression()?);
                        if !self.consume(&TokenKind::Comma) {
                            break;
                        }
                        if self.check(&TokenKind::RightBracket) {
                            break;
                        }
                    }
                }
                let close = self.expect(TokenKind::RightBracket, "']' after array")?;
                Ok(Expr::Array {
                    elements,
                    span: span.merge(close.span),
                })
            }
            _ => Err(MathlogError::at("expected an expression", token.span)),
        }
    }

    fn peek(&self) -> &Token {
        &self.tokens[self.current]
    }

    fn previous(&self) -> &Token {
        &self.tokens[self.current.saturating_sub(1)]
    }

    fn advance(&mut self) -> Token {
        let token = self.tokens[self.current].clone();
        if self.current + 1 < self.tokens.len() {
            self.current += 1;
        }
        token
    }

    fn check(&self, kind: &TokenKind) -> bool {
        discriminant(&self.peek().kind) == discriminant(kind)
    }

    /// Current token is `{`; true when the body begins with `ident :`, i.e. it
    /// is a struct literal field rather than a control-flow block body
    /// (foreach/for/if/while), which must not be swallowed as fields.
    fn struct_literal_body_follows(&self) -> bool {
        if self.current + 2 >= self.tokens.len() {
            return false;
        }
        matches!(&self.tokens[self.current + 1].kind, TokenKind::Ident(_))
            && matches!(&self.tokens[self.current + 2].kind, TokenKind::Colon)
    }

    fn consume(&mut self, kind: &TokenKind) -> bool {
        if self.check(kind) {
            self.advance();
            true
        } else {
            false
        }
    }

    fn expect(&mut self, kind: TokenKind, message: &str) -> Result<Token> {
        if self.check(&kind) {
            Ok(self.advance())
        } else {
            Err(self.error_here(message))
        }
    }

    fn expect_identifier(&mut self, message: &str) -> Result<(String, Span)> {
        let token = self.advance();
        match token.kind {
            TokenKind::Ident(name) => Ok((name, token.span)),
            _ => Err(MathlogError::at(message, token.span)),
        }
    }

    fn error_here(&self, message: &str) -> MathlogError {
        MathlogError::at(message, self.peek().span)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_function_and_control_flow() {
        let program = parse(
            "fn main() -> i32 { let mut x: i64 = 1; while x < 3 { x = x + 1; } if x == 3 { return 0; } return 1; }",
        )
        .unwrap();
        assert_eq!(program.statements.len(), 1);
        assert!(matches!(program.statements[0], Stmt::Function(_)));
    }

    #[test]
    fn respects_operator_precedence() {
        let expression = parse_expression_source("1 + 2 * 3 == 7").unwrap();
        assert!(matches!(expression, Expr::Binary { op: BinaryOp::Equal, .. }));
    }

    #[test]
    fn reports_missing_semicolon_with_a_span() {
        let error = parse("let x = 1").unwrap_err();
        assert!(error.span.is_some());
    }
}
