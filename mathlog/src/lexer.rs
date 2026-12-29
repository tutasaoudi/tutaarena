use crate::error::{MathlogError, Result};
use crate::span::Span;

#[derive(Clone, Debug, PartialEq)]
pub enum TokenKind {
    Ident(String),
    Integer(i64),
    Float(f64),
    String(String),

    Module,
    Use,
    Fn,
    Let,
    Mut,
    Struct,
    Enum,
    If,
    Else,
    While,
    For,
    Foreach,
    Return,
    Break,
    Continue,
    As,
    Match,
    In,
    True,
    False,

    Plus,
    PlusEq,
    Minus,
    MinusEq,
    Star,
    StarEq,
    Slash,
    SlashEq,
    Percent,
    PercentEq,
    Bang,
    Equal,
    EqualEqual,
    BangEqual,
    Less,
    LessEqual,
    Greater,
    GreaterEqual,
    AmpAmp,
    PipePipe,
    Arrow,
    FatArrow,
    Dot,
    DotDot,
    DotDotEq,

    LeftParen,
    RightParen,
    LeftBrace,
    RightBrace,
    LeftBracket,
    RightBracket,
    Comma,
    Semicolon,
    Colon,
    Eof,
}

#[derive(Clone, Debug, PartialEq)]
pub struct Token {
    pub kind: TokenKind,
    pub span: Span,
}

pub fn lex(source: &str) -> Result<Vec<Token>> {
    Lexer::new(source).tokenize()
}

struct Lexer<'a> {
    source: &'a str,
    pos: usize,
}

impl<'a> Lexer<'a> {
    fn new(source: &'a str) -> Self {
        Self { source, pos: 0 }
    }

    fn tokenize(mut self) -> Result<Vec<Token>> {
        let mut tokens = Vec::new();
        while self.pos < self.source.len() {
            self.skip_whitespace_and_comments()?;
            if self.pos >= self.source.len() {
                break;
            }
            let start = self.pos;
            let ch = self.peek_char().expect("position is in bounds");
            let kind = match ch {
                'a'..='z' | 'A'..='Z' | '_' => self.identifier(),
                '0'..='9' => self.number()?,
                '"' => self.string()?,
                '(' => self.single(TokenKind::LeftParen),
                ')' => self.single(TokenKind::RightParen),
                '{' => self.single(TokenKind::LeftBrace),
                '}' => self.single(TokenKind::RightBrace),
                '[' => self.single(TokenKind::LeftBracket),
                ']' => self.single(TokenKind::RightBracket),
                ',' => self.single(TokenKind::Comma),
                ';' => self.single(TokenKind::Semicolon),
                ':' => self.single(TokenKind::Colon),
                '.' => {
                    self.pos += 1;
                    if self.peek_byte() == Some(b'.') {
                        self.pos += 1;
                        if self.peek_byte() == Some(b'=') {
                            self.pos += 1;
                            TokenKind::DotDotEq
                        } else {
                            TokenKind::DotDot
                        }
                    } else {
                        TokenKind::Dot
                    }
                }
                '+' => {
                    self.pos += 1;
                    if self.peek_byte() == Some(b'=') { self.pos += 1; TokenKind::PlusEq } else { TokenKind::Plus }
                }
                '*' => {
                    self.pos += 1;
                    if self.peek_byte() == Some(b'=') { self.pos += 1; TokenKind::StarEq } else { TokenKind::Star }
                }
                '%' => {
                    self.pos += 1;
                    if self.peek_byte() == Some(b'=') { self.pos += 1; TokenKind::PercentEq } else { TokenKind::Percent }
                }
                '-' => {
                    self.pos += 1;
                    if self.peek_byte() == Some(b'>') {
                        self.pos += 1;
                        TokenKind::Arrow
                    } else if self.peek_byte() == Some(b'=') {
                        self.pos += 1;
                        TokenKind::MinusEq
                    } else {
                        TokenKind::Minus
                    }
                }
                '/' => {
                    // Comments were consumed above; this is division.
                    self.pos += 1;
                    if self.peek_byte() == Some(b'=') { self.pos += 1; TokenKind::SlashEq } else { TokenKind::Slash }
                }
                '!' => {
                    self.pos += 1;
                    if self.peek_byte() == Some(b'=') {
                        self.pos += 1;
                        TokenKind::BangEqual
                    } else {
                        TokenKind::Bang
                    }
                }
                '=' => {
                    self.pos += 1;
                    if self.peek_byte() == Some(b'>') {
                        self.pos += 1;
                        TokenKind::FatArrow
                    } else if self.peek_byte() == Some(b'=') {
                        self.pos += 1;
                        TokenKind::EqualEqual
                    } else {
                        TokenKind::Equal
                    }
                }
                '<' => {
                    self.pos += 1;
                    if self.peek_byte() == Some(b'=') {
                        self.pos += 1;
                        TokenKind::LessEqual
                    } else {
                        TokenKind::Less
                    }
                }
                '>' => {
                    self.pos += 1;
                    if self.peek_byte() == Some(b'=') {
                        self.pos += 1;
                        TokenKind::GreaterEqual
                    } else {
                        TokenKind::Greater
                    }
                }
                '&' => {
                    self.pos += 1;
                    if self.peek_byte() == Some(b'&') {
                        self.pos += 1;
                        TokenKind::AmpAmp
                    } else {
                        return Err(MathlogError::at(
                            "expected '&&' for logical AND",
                            Span::new(start, self.pos),
                        ));
                    }
                }
                '|' => {
                    self.pos += 1;
                    if self.peek_byte() == Some(b'|') {
                        self.pos += 1;
                        TokenKind::PipePipe
                    } else {
                        return Err(MathlogError::at(
                            "expected '||' for logical OR",
                            Span::new(start, self.pos),
                        ));
                    }
                }
                _ => {
                    self.pos += ch.len_utf8();
                    return Err(MathlogError::at(
                        format!("unexpected character '{ch}'"),
                        Span::new(start, self.pos),
                    ));
                }
            };
            tokens.push(Token {
                kind,
                span: Span::new(start, self.pos),
            });
        }
        tokens.push(Token {
            kind: TokenKind::Eof,
            span: Span::new(self.source.len(), self.source.len()),
        });
        Ok(tokens)
    }

    fn peek_char(&self) -> Option<char> {
        self.source[self.pos..].chars().next()
    }

    fn peek_byte(&self) -> Option<u8> {
        self.source.as_bytes().get(self.pos).copied()
    }

    fn peek_byte_at(&self, offset: usize) -> Option<u8> {
        self.source.as_bytes().get(self.pos + offset).copied()
    }

    fn single(&mut self, kind: TokenKind) -> TokenKind {
        self.pos += 1;
        kind
    }

    fn skip_whitespace_and_comments(&mut self) -> Result<()> {
        loop {
            let Some(ch) = self.peek_char() else {
                return Ok(());
            };
            if ch.is_whitespace() {
                self.pos += ch.len_utf8();
                continue;
            }
            if self.peek_byte() == Some(b'/') && self.peek_byte_at(1) == Some(b'/') {
                self.pos += 2;
                while let Some(byte) = self.peek_byte() {
                    if byte == b'\n' {
                        break;
                    }
                    self.pos += 1;
                }
                continue;
            }
            if self.peek_byte() == Some(b'/') && self.peek_byte_at(1) == Some(b'*') {
                let start = self.pos;
                self.pos += 2;
                let mut closed = false;
                while self.pos < self.source.len() {
                    if self.peek_byte() == Some(b'*') && self.peek_byte_at(1) == Some(b'/') {
                        self.pos += 2;
                        closed = true;
                        break;
                    }
                    let ch = self.peek_char().expect("position is in bounds");
                    self.pos += ch.len_utf8();
                }
                if !closed {
                    return Err(MathlogError::at(
                        "unterminated block comment",
                        Span::new(start, self.pos),
                    ));
                }
                continue;
            }
            return Ok(());
        }
    }

    fn identifier(&mut self) -> TokenKind {
        let start = self.pos;
        self.pos += 1;
        while let Some(byte) = self.peek_byte() {
            if byte.is_ascii_alphanumeric() || byte == b'_' {
                self.pos += 1;
            } else {
                break;
            }
        }
        let name = &self.source[start..self.pos];
        match name {
            "module" => TokenKind::Module,
            "use" => TokenKind::Use,
            "fn" => TokenKind::Fn,
            "let" => TokenKind::Let,
            "mut" => TokenKind::Mut,
            "struct" => TokenKind::Struct,
            "enum" => TokenKind::Enum,
            "if" => TokenKind::If,
            "else" => TokenKind::Else,
            "while" => TokenKind::While,
            "for" => TokenKind::For,
            "foreach" => TokenKind::Foreach,
            "in" => TokenKind::In,
            "return" => TokenKind::Return,
            "break" => TokenKind::Break,
            "continue" => TokenKind::Continue,
            "true" => TokenKind::True,
            "false" => TokenKind::False,
            "as" => TokenKind::As,
            "match" => TokenKind::Match,
            _ => TokenKind::Ident(name.to_string()),
        }
    }

    fn number(&mut self) -> Result<TokenKind> {
        let start = self.pos;
        while self.peek_byte().is_some_and(|byte| byte.is_ascii_digit()) {
            self.pos += 1;
        }
        let mut is_float = false;
        if self.peek_byte() == Some(b'.')
            && self.peek_byte_at(1).is_some_and(|byte| byte.is_ascii_digit())
        {
            is_float = true;
            self.pos += 1;
            while self.peek_byte().is_some_and(|byte| byte.is_ascii_digit()) {
                self.pos += 1;
            }
        }
        if matches!(self.peek_byte(), Some(b'e' | b'E')) {
            is_float = true;
            self.pos += 1;
            if matches!(self.peek_byte(), Some(b'+' | b'-')) {
                self.pos += 1;
            }
            let exponent_start = self.pos;
            while self.peek_byte().is_some_and(|byte| byte.is_ascii_digit()) {
                self.pos += 1;
            }
            if self.pos == exponent_start {
                return Err(MathlogError::at(
                    "invalid numeric literal: exponent has no digits",
                    Span::new(start, self.pos),
                ));
            }
        }
        let text = &self.source[start..self.pos];
        if is_float {
            match text.parse::<f64>() {
                Ok(value) if value.is_finite() => Ok(TokenKind::Float(value)),
                _ => Err(MathlogError::at(
                    "floating-point literal is out of range",
                    Span::new(start, self.pos),
                )),
            }
        } else {
            match text.parse::<i64>() {
                Ok(value) => Ok(TokenKind::Integer(value)),
                // 9223372036854775808 only makes sense as `-9223372036854775808`
                // (i64::MIN); the parser rejects it when it is not negated.
                Err(_) if text.parse::<u64>() == Ok(1u64 << 63) => Ok(TokenKind::Integer(i64::MIN)),
                Err(_) => Err(MathlogError::at(
                    "integer literal does not fit in i64",
                    Span::new(start, self.pos),
                )),
            }
        }
    }

    fn string(&mut self) -> Result<TokenKind> {
        let start = self.pos;
        self.pos += 1; // opening quote
        let mut value = String::new();
        while self.pos < self.source.len() {
            let ch = self.peek_char().expect("position is in bounds");
            match ch {
                '"' => {
                    self.pos += 1;
                    return Ok(TokenKind::String(value));
                }
                '\\' => {
                    self.pos += 1;
                    let Some(escaped) = self.peek_char() else {
                        return Err(MathlogError::at(
                            "unterminated string escape",
                            Span::new(start, self.pos),
                        ));
                    };
                    self.pos += escaped.len_utf8();
                    match escaped {
                        'n' => value.push('\n'),
                        'r' => value.push('\r'),
                        't' => value.push('\t'),
                        '0' => value.push('\0'),
                        '\\' => value.push('\\'),
                        '"' => value.push('"'),
                        other => {
                            return Err(MathlogError::at(
                                format!("unknown string escape '\\{other}'"),
                                Span::new(start, self.pos),
                            ))
                        }
                    }
                }
                '\n' | '\r' => {
                    return Err(MathlogError::at(
                        "unterminated string literal",
                        Span::new(start, self.pos),
                    ));
                }
                other => {
                    value.push(other);
                    self.pos += other.len_utf8();
                }
            }
        }
        Err(MathlogError::at(
            "unterminated string literal",
            Span::new(start, self.pos),
        ))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn lexes_numbers_strings_and_operators() {
        let tokens = lex("let x: f64 = 25.5; print(\"hi\\n\"); x >= 2;").unwrap();
        assert!(matches!(tokens[0].kind, TokenKind::Let));
        assert!(tokens.iter().any(|token| matches!(token.kind, TokenKind::Float(25.5))));
        assert!(tokens.iter().any(|token| matches!(token.kind, TokenKind::String(ref s) if s == "hi\n")));
        assert!(tokens.iter().any(|token| matches!(token.kind, TokenKind::GreaterEqual)));
        assert_eq!(tokens.last().unwrap().kind, TokenKind::Eof);
    }

    #[test]
    fn skips_comments_and_tracks_byte_spans() {
        let source = "// comment\nlet x = 1; /* block */ x + 2";
        let tokens = lex(source).unwrap();
        let plus = tokens.iter().find(|token| token.kind == TokenKind::Plus).unwrap();
        assert_eq!(&source[plus.span.start..plus.span.end], "+");
    }

    #[test]
    fn rejects_unterminated_comments() {
        assert!(lex("/* no end").is_err());
    }

    #[test]
    fn rejects_malformed_literals() {
        assert!(lex("1e+").is_err());
        assert!(lex("\"unterminated").is_err());
        assert!(lex("\"bad\\q\"").is_err());
        // 2^63 est accepté comme i64::MIN (utile pour -9223372036854775808) ;
        // au-delà de i64, c'est bien une erreur.
        assert!(lex("9223372036854775808").is_ok());
        assert!(lex("9223372036854775809").is_err());
    }
}
