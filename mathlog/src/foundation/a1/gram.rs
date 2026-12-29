//! Gram matrix operations: the recomputation, the trace, the determinant.

use super::arithmetic::determinant;
use super::reference::{A1, A1_COLS, A1_ROWS, GRAM};

pub fn compute_gram() -> [[i128; A1_COLS]; A1_COLS] {
    let mut gram = [[0_i128; A1_COLS]; A1_COLS];
    for left in 0..A1_COLS {
        for right in 0..A1_COLS {
            let mut sum = 0_i128;
            for row in 0..A1_ROWS {
                sum += i128::from(A1[row][left]) * i128::from(A1[row][right]);
            }
            gram[left][right] = sum;
        }
    }
    gram
}

pub fn gram_trace() -> i128 {
    (0..A1_COLS).map(|index| GRAM[index][index]).sum()
}

pub fn gram_determinant() -> Result<i128, String> {
    let matrix = GRAM.iter().map(|row| row.to_vec()).collect::<Vec<_>>();
    determinant(&matrix)
}
