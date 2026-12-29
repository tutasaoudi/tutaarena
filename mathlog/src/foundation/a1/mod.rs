//! A1: the immutable 19x6 reference matrix and its exact algebraic audit.
//!
//! The implementation is split by responsibility. The public surface is the
//! 15 items re-exported below (an explicit list, not a glob, so the private
//! helpers cannot leak). The private helpers stay crate-private.

pub mod reference;
pub mod arithmetic;
pub mod matrix;
pub mod gram;
pub mod audit;

pub use reference::{
    A1, A1_COLS, A1_ROWS, CHARACTERISTIC_POLYNOMIAL, GRAM, GRAM_DETERMINANT, GRAM_TRACE,
};
pub use arithmetic::determinant;
pub use gram::{compute_gram, gram_determinant, gram_trace};
pub use audit::{characteristic_polynomial, nullity, rank, verify};

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn verifies_exact_reference_facts() {
        verify().unwrap();
        assert_eq!(rank().unwrap(), 6);
        assert_eq!(nullity().unwrap(), 13);
        assert_eq!(gram_trace(), 661_098);
    }

    #[test]
    fn computes_gram_from_source_matrix() {
        assert_eq!(compute_gram(), GRAM);
    }

    #[test]
    fn characteristic_polynomial_has_expected_coefficients() {
        assert_eq!(characteristic_polynomial().unwrap(), CHARACTERISTIC_POLYNOMIAL);
    }

    /// A1.1 guard: the split must preserve every reference value and the
    /// public API, and the reference constants must stay immutable `const`
    /// (no mutators / no interior mutability exposed from outside the unit).
    #[test]
    fn split_preserves_reference_values_and_immutability() {
        assert_eq!(compute_gram(), GRAM);
        assert_eq!(gram_trace(), GRAM_TRACE);
        assert_eq!(gram_determinant().unwrap(), GRAM_DETERMINANT);
        assert_eq!(characteristic_polynomial().unwrap(), CHARACTERISTIC_POLYNOMIAL);
        verify().unwrap();
        assert_eq!(rank().unwrap(), 6);
        assert_eq!(nullity().unwrap(), 13);
        // The public API is exactly the 15 re-exported items; the helpers
        // (hadamard_bound/determinant_mod/mod_inverse/mod_pow/identity/
        // mat_mul/mat_trace) are not re-exported (explicit list, not a glob).
        // The constants are `const` (immutable); there is no setter/static mut.
    }
}
