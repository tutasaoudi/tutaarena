//! Exact integer arithmetic and the CRT determinant (with its helpers).
//!
//! The determinant itself is exact integer arithmetic; the only floating point
//! is the (conservative) Hadamard bound check, tracked as a precision
//! improvement. No automatic fallback to f64 for the result.

/// Exact determinant for matrices whose Hadamard bound fits the CRT modulus.
///
/// Bareiss intermediates for the A1 Gram matrix exceed i128 even though the
/// final determinant fits. We therefore evaluate the determinant modulo four
/// primes and reconstruct it with CRT. The Hadamard bound is checked first;
/// unsupported larger matrices return an error instead of a wrapped result.
pub fn determinant(matrix: &[Vec<i128>]) -> Result<i128, String> {
    const MODULI: [i128; 4] = [1_000_000_007, 1_000_000_009, 998_244_353, 999_999_937];
    let n = matrix.len();
    if n == 0 || matrix.iter().any(|row| row.len() != n) {
        return Err("determinant requires a non-empty square matrix".to_string());
    }

    let modulus_product = MODULI.iter().try_fold(1_i128, |product, modulus| {
        product.checked_mul(*modulus)
    }).ok_or_else(|| "CRT modulus overflow".to_string())?;
    let bound = hadamard_bound(matrix);
    // A factor of four gives conservative room for floating-point rounding
    // in this bound check; the determinant itself never uses floating point.
    if !bound.is_finite() || bound >= (modulus_product as f64) / 4.0 {
        return Err("determinant exceeds the supported exact CRT range".to_string());
    }

    let residues = MODULI
        .iter()
        .map(|modulus| determinant_mod(matrix, *modulus))
        .collect::<Result<Vec<_>, _>>()?;
    let mut value = 0_i128;
    let mut modulus = 1_i128;
    for (prime, residue) in MODULI.iter().zip(residues) {
        let current = value.rem_euclid(*prime);
        let correction = (residue - current).rem_euclid(*prime);
        let inverse = mod_inverse(modulus.rem_euclid(*prime), *prime)
            .ok_or_else(|| "CRT modulus is not coprime".to_string())?;
        let factor = correction
            .checked_mul(inverse)
            .map(|item| item.rem_euclid(*prime))
            .ok_or_else(|| "integer overflow in CRT".to_string())?;
        value = value
            .checked_add(modulus.checked_mul(factor).ok_or_else(|| {
                "integer overflow in CRT reconstruction".to_string()
            })?)
            .ok_or_else(|| "integer overflow in CRT reconstruction".to_string())?;
        modulus = modulus
            .checked_mul(*prime)
            .ok_or_else(|| "integer overflow in CRT modulus".to_string())?;
        value = value.rem_euclid(modulus);
    }
    debug_assert_eq!(modulus, modulus_product);
    // Convert the non-negative CRT representative to a signed determinant.
    if value > modulus / 2 {
        value.checked_sub(modulus)
    } else {
        Some(value)
    }
    .ok_or_else(|| "integer overflow in signed determinant".to_string())
}

fn hadamard_bound(matrix: &[Vec<i128>]) -> f64 {
    matrix.iter().fold(1.0_f64, |bound, row| {
        let squared_norm = row.iter().fold(0.0_f64, |sum, value| {
            let value = *value as f64;
            sum + value * value
        });
        bound * squared_norm.sqrt()
    })
}

fn determinant_mod(matrix: &[Vec<i128>], modulus: i128) -> Result<i128, String> {
    let n = matrix.len();
    let mut a = matrix
        .iter()
        .map(|row| row.iter().map(|value| value.rem_euclid(modulus)).collect::<Vec<_>>())
        .collect::<Vec<_>>();
    let mut determinant = 1_i128;
    for column in 0..n {
        let Some(pivot) = (column..n).find(|row| a[*row][column] != 0) else {
            return Ok(0);
        };
        if pivot != column {
            a.swap(column, pivot);
            determinant = (-determinant).rem_euclid(modulus);
        }
        let pivot_value = a[column][column];
        determinant = determinant
            .checked_mul(pivot_value)
            .map(|value| value.rem_euclid(modulus))
            .ok_or_else(|| "integer overflow in modular determinant".to_string())?;
        let inverse = mod_inverse(pivot_value, modulus)
            .ok_or_else(|| "modular inverse does not exist".to_string())?;
        for row in column + 1..n {
            let factor = a[row][column]
                .checked_mul(inverse)
                .map(|value| value.rem_euclid(modulus))
                .ok_or_else(|| "integer overflow in modular determinant".to_string())?;
            for j in column + 1..n {
                let product = factor
                    .checked_mul(a[column][j])
                    .map(|value| value.rem_euclid(modulus))
                    .ok_or_else(|| "integer overflow in modular determinant".to_string())?;
                a[row][j] = (a[row][j] - product).rem_euclid(modulus);
            }
        }
    }
    Ok(determinant.rem_euclid(modulus))
}

fn mod_inverse(value: i128, modulus: i128) -> Option<i128> {
    // All CRT moduli are prime; Fermat inversion avoids a general BigInt
    // dependency while remaining exact for these small residues.
    let base = value.rem_euclid(modulus);
    if base == 0 {
        return None;
    }
    let inverse = mod_pow(base, modulus - 2, modulus)?;
    if inverse == 0 { None } else { Some(inverse) }
}

fn mod_pow(mut base: i128, mut exponent: i128, modulus: i128) -> Option<i128> {
    if modulus <= 1 || (base == 0 && exponent == 0) {
        return None;
    }
    let mut result = 1_i128;
    base = base.rem_euclid(modulus);
    while exponent > 0 {
        if exponent & 1 == 1 {
            result = result.checked_mul(base)?.rem_euclid(modulus);
        }
        base = base.checked_mul(base)?.rem_euclid(modulus);
        exponent >>= 1;
    }
    Some(result)
}
