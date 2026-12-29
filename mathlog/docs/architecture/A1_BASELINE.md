# A1 Baseline — frozen reference

Status: **frozen**. This document is the reproducibility reference for the A1
module before and after the `a1/` architectural split (A1.1). The acceptance
rule: no change in program behaviour, in any A1 value, or in test results.

- Baseline commit: `fd21f4c` (`feat: self-contained wasm page ...`)
- Branch: `feature/a1-foundation-v1`
- Toolchain: `rustc 1.101.0` / `cargo 1.101.0`
- SHA-256 of `src/a1.rs` at baseline:
  `6738d2f5ef0f73451f5602c1c6ae40de23bec5822d05310111fd6a4106bb8b93`

After the split, `src/a1.rs` becomes a compatibility facade and the real
implementation moves under `src/foundation/a1/`. The SHA-256 of the *behaviour*
is pinned by the test suite below, not by the file hash (the file will change;
the values and the public API must not).

---

## 1. The immutable reference matrix (`A1`)

- Dimensions: **19 × 6** (`A1_ROWS = 19`, `A1_COLS = 6`).
- Storage: `[[u16; 6]; 19]` (fixed at compile time, no allocation).
- Arithmetic promotes to `i128` on use.

```
A1 (19×6, row-major):
[  7, 286, 200, 176, 120, 165]
[206,  75, 129, 109, 123, 111]
[ 43,  52,  99, 128, 111, 110]
[ 98, 135, 112,  78, 118,  64]
[ 77, 227,  93,  88,  69,  60]
[ 34,  30,  73,  54,  45,  83]
[182,  88,  75,  85,  54,  53]
[ 89,  59,  37,  35,  38,  29]
[ 18,  45,  60,  49,  62,  55]
[ 78,  96,  29,  22,  24,  13]
[ 14,  11,  11,  18,  12,  12]
[ 30,  52,  52,  44,  28,  28]
[ 20,  56,  40,  31,  50,  40]
[ 46,  42,  29,  19,  36,  25]
[ 22,  17,  19,  26,  30,  20]
[ 15,  21,  11,   8,   8,  19]
[  5,   8,   8,  11,  11,   8]
[  3,   9,   5,   4,   7,   3]
[  6,   3,   5,   4,   5,   6]
```

## 2. Reference constants

### 2.1 Gram matrix (`GRAM`) — stored reference, 6×6, `i128`

```
GRAM (6×6, row-major):
[112867,  86522,  77651,  70478,  70106,  60464]
[ 86522, 191854, 131672, 116921, 101092, 101809]
[ 77651, 131672, 110261,  99030,  89084,  90352]
[ 70478, 116921,  99030,  91795,  80622,  82433]
[ 70106, 101092,  89084,  80622,  77223,  73495]
[ 60464, 101809,  90352,  82433,  73495,  77098]
```

### 2.2 Derived constants (must equal the recomputed values)

- `GRAM_TRACE = 661_098`
- `GRAM_DETERMINANT = 2_791_565_409_721_962_556_837_460`
- `CHARACTERISTIC_POLYNOMIAL` (degree 6, λ⁶ → constant, `i128`, 7 coefficients):

```
[ 1,
 -661_098,
 54_256_837_231,
 -1_199_302_766_307_317,
 5_371_625_075_593_074_358,
 -7_367_101_492_493_774_899_610,
 2_791_565_409_721_962_556_837_460 ]
```

### 2.3 Stored vs derived (the precise wording)

`GRAM` is a **stored reference constant**. `compute_gram()` **re-derives** the
Gram matrix from `A1` and is used to verify that the stored `GRAM` matches the
source data. `GRAM` is **not** computed at build time by the program; it is a
constant that `verify()` compares against the recomputation.

## 3. Public and private API (`mathlog::a1`)

Public (re-exported, stable path `mathlog::a1::*`):

| Item | Kind | Purpose |
| ---- | ---- | ----- |
| `A1_ROWS`, `A1_COLS` | const | dimensions |
| `A1` | const | the 19×6 source matrix |
| `GRAM` | const | the stored 6×6 Gram reference |
| `GRAM_TRACE` | const | trace reference |
| `GRAM_DETERMINANT` | const | determinant reference |
| `CHARACTERISTIC_POLYNOMIAL` | const | characteristic polynomial reference |
| `compute_gram()` | fn | re-derive Gram from `A1` |
| `gram_trace()` | fn | trace of `GRAM` |
| `determinant(&[[i128]])` | fn | exact determinant (CRT) |
| `gram_determinant()` | fn | determinant of `GRAM` |
| `characteristic_polynomial()` | fn | Faddeev–LeVerrier char poly |
| `verify()` | fn | audit: all facts vs references |
| `rank()` | fn | rank from nonzero Gram determinant |
| `nullity()` | fn | 19 − rank |

Private (module-only, not part of the public API):
`hadamard_bound`, `determinant_mod`, `mod_inverse`, `mod_pow`, `identity`,
`mat_mul`, `mat_trace`.

## 4. Independence from the language execution path

`mathlog::a1` is a standalone public module. It is **not called** by
`run_source` / `run_program` / `analyze_program`, by the interpreter, by the
MIR/lowering, by the type checker/semantic, or by any backend/bin. The only
caller of `a1::verify()` in the baseline is the in-file test
`verifies_exact_reference_facts`. (Verified with
`grep -rn "a1::" src/ examples/ stdlib/ tests/` → 0 hits outside `src/a1.rs`.)

## 5. Reference test results (fresh, at baseline)

```
cargo build        -> Finished dev profile (ok)
cargo test         -> 67 passed; 0 failed (lib)
                     8 passed; 0 failed (tests/backends.rs)
                     (per-bin: 0/0) — total 75 passed, 0 failed
```

A1-specific (`cargo test --lib a1`):

```
test a1::tests::verifies_exact_reference_facts ... ok
test a1::tests::computes_gram_from_source_matrix ... ok
test a1::tests::characteristic_polynomial_has_expected_coefficients ... ok
test result: ok. 3 passed; 0 failed
```

## 6. How to reproduce (copy-paste)

```sh
rustc --version                       # rustc 1.101.0
sha256sum src/a1.rs                   # must print 6738d2f5...bb8b93
cargo build                           # must finish ok
cargo test                            # 67 + 8 passed, 0 failed
cargo test --lib a1                   # 3 passed, 0 failed
```

Expected `cargo test` summary lines (lib / integration):

```
test result: ok. 67 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out
test result: ok. 8 passed; 0 failed; 0 ignored; 0 measured; 0 filtered out
```

## 7. Acceptance rule for the split (A1.1)

The split may move code and add modules, but it must not change:

1. any A1 value (the matrix / `GRAM` / the constants / the polynomial);
2. the results of `verify()`, `rank()`, `nullity()`, `compute_gram()`,
   `gram_determinant()`, `characteristic_polynomial()`;
3. the public API surface (`mathlog::a1::*` — the same 15 items);
4. the existing tests (no weakening/removal; the 3 A1 tests still pass);
5. the behaviour of the rest of the project (the full suite stays green).

Additional guard for the split: the private helpers must stay non-public (the
explicit `pub use` of the 15, not a glob that leaks them), and the reference
constants must remain immutable `const` (no mutators / no interior mutability
exposed from outside the unit).
