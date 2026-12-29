use crate::span::Span;
use std::fmt;

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct MathlogError {
    pub message: String,
    pub span: Option<Span>,
}

impl MathlogError {
    pub fn new(message: impl Into<String>) -> Self {
        Self {
            message: message.into(),
            span: None,
        }
    }

    pub fn at(message: impl Into<String>, span: Span) -> Self {
        Self {
            message: message.into(),
            span: Some(span),
        }
    }

    /// Attach a source location when the error does not already have one.
    pub fn located(self, span: Span) -> Self {
        if self.span.is_some() {
            self
        } else {
            Self::at(self.message, span)
        }
    }
}

impl fmt::Display for MathlogError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self.span {
            Some(span) => write!(f, "{} at bytes {}..{}", self.message, span.start, span.end),
            None => f.write_str(&self.message),
        }
    }
}

impl std::error::Error for MathlogError {}

pub type Result<T> = std::result::Result<T, MathlogError>;
