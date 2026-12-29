//! A1 audit: the characteristic polynomial, verification, rank/nullity.

use super::gram::{compute_gram, gram_determinant, gram_trace};
use super::matrix::{identity, mat_mul, mat_trace};
use super::reference::{
    A1_COLS, A1_ROWS, CHARACTERISTIC_POLYNOMIAL, GRAM, GRAM_DETERMINANT, GRAM_TRACE,
};

/// Faddeev–LeVerrier characteristic polynomial, using exact checked i128
/// matrix arithmetic. The result is ordered from lambda^6 to the constant.
pub fn characteristic_polynomial() -> Result<[i128; 7], String> {
    let gram = compute_gram();
    let mut b = identity();
    let mut coefficients = Vec::with_capacity(A1_COLS + 1);
    coefficients.push(1_i128);

    for k in 1..=A1_COLS {
        let gb = mat_mul(&gram, &b)?;
        let trace = mat_trace(&gb);
        if trace % k as i128 != 0 {
            return Err("non-integral characteristic coefficient".to_string());
        }
        let coefficient = trace
            .checked_div(k as i128)
            .and_then(|value| value.checked_neg())
            .ok_or_else(|| "integer overflow in characteristic polynomial".to_string())?;
        coefficients.push(coefficient);
        let mut next = gb;
        for index in 0..A1_COLS {
            next[index][index] = next[index][index]
                .checked_add(coefficient)
                .ok_or_else(|| "integer overflow in characteristic polynomial".to_string())?;
        }
        b = next;
    }

    coefficients
        .try_into()
        .map_err(|_| "internal characteristic polynomial size error".to_string())
}

pub fn verify() -> Result<(), String> {
    if compute_gram() != GRAM {
        return Err("A1 Gram matrix does not match the reference".to_string());
    }
    if gram_trace() != GRAM_TRACE {
        return Err("A1 Gram trace does not match the reference".to_string());
    }
    let determinant = gram_determinant()?;
    if determinant != GRAM_DETERMINANT {
        return Err("A1 Gram determinant does not match the reference".to_string());
    }
    // A nonzero 6x6 Gram determinant proves that the six columns are
    // independent; rank(A1) = 6 and nullity(A1) = 19 - 6 = 13.
    if determinant == 0 {
        return Err("A1 rank audit requires a nonzero Gram determinant".to_string());
    }
    if characteristic_polynomial()? != CHARACTERISTIC_POLYNOMIAL {
        return Err("A1 characteristic polynomial does not match the reference".to_string());
    }
    Ok(())
}

/// Rank is proved from the nonzero Gram determinant, not merely copied from
/// the specification. Nullity follows from rank-nullity for the 19-row matrix.
pub fn rank() -> Result<usize, String> {
    if gram_determinant()? == 0 {
        Err("A1 columns are linearly dependent".to_string())
    } else {
        Ok(A1_COLS)
    }
}

pub fn nullity() -> Result<usize, String> {
    Ok(A1_ROWS - rank()?)
}
