//! Compatibility facade for the A1 module.
//!
//! The implementation lives in `crate::foundation::a1`; this module re-exports
//! its public surface so the historical path `mathlog::a1::...` keeps working
//! unchanged (the 15 public items). The private helpers are not re-exported.

pub use crate::foundation::a1::{
    characteristic_polynomial, nullity, rank, verify, compute_gram, determinant,
    gram_determinant, gram_trace, A1, A1_COLS, A1_ROWS, CHARACTERISTIC_POLYNOMIAL,
    GRAM, GRAM_DETERMINANT, GRAM_TRACE,
};

#[cfg(test)]
mod tests {
    use super::*;

    /// The legacy path `mathlog::a1::...` must keep working unchanged after
    /// the move to `foundation::a1` (the facade re-exports the same 15 items).
    #[test]
    fn old_facade_path_works() {
        assert!(verify().is_ok());
        assert_eq!(rank().unwrap(), 6);
        assert_eq!(nullity().unwrap(), 13);
        assert_eq!(compute_gram(), GRAM);
        assert_eq!(gram_trace(), GRAM_TRACE);
        assert_eq!(gram_determinant().unwrap(), GRAM_DETERMINANT);
        assert_eq!(characteristic_polynomial().unwrap(), CHARACTERISTIC_POLYNOMIAL);
        assert_eq!(determinant(&GRAM.iter().map(|r| r.to_vec()).collect::<Vec<_>>()).unwrap(), GRAM_DETERMINANT);
    }
}
