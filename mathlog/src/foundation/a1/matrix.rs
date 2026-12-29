//! Small dense matrix helpers (the A1 6x6 case).
//!
//! Crate-private (`pub(crate)`): used by the audit/gram modules, not part of
//! the public API.

use super::reference::A1_COLS;

pub(crate) fn identity() -> [[i128; A1_COLS]; A1_COLS] {
    let mut result = [[0_i128; A1_COLS]; A1_COLS];
    for index in 0..A1_COLS {
        result[index][index] = 1;
    }
    result
}

pub(crate) fn mat_mul(
    left: &[[i128; A1_COLS]; A1_COLS],
    right: &[[i128; A1_COLS]; A1_COLS],
) -> Result<[[i128; A1_COLS]; A1_COLS], String> {
    let mut result = [[0_i128; A1_COLS]; A1_COLS];
    for i in 0..A1_COLS {
        for j in 0..A1_COLS {
            for k in 0..A1_COLS {
                result[i][j] = result[i][j]
                    .checked_add(
                        left[i][k]
                            .checked_mul(right[k][j])
                            .ok_or_else(|| "integer overflow in matrix product".to_string())?,
                    )
                    .ok_or_else(|| "integer overflow in matrix product".to_string())?;
            }
        }
    }
    Ok(result)
}

pub(crate) fn mat_trace(matrix: &[[i128; A1_COLS]; A1_COLS]) -> i128 {
    (0..A1_COLS).map(|index| matrix[index][index]).sum()
}
