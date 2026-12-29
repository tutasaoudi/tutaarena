#![crate_type = "cdylib"]

// mathlog -> WebAssembly entry point.
// JS calls ml_run(source_ptr, source_len, out_ptr, out_cap) and reads the
// returned byte count (or -1 if the output buffer is too small, -2 on bad
// UTF-8). Output (and error text) is written into the caller's buffer.

use mathlog::run_source;

#[no_mangle]
pub extern "C" fn ml_run(
    src_ptr: *const u8,
    src_len: usize,
    out_ptr: *mut u8,
    out_cap: usize,
) -> i32 {
    let src = unsafe { std::slice::from_raw_parts(src_ptr, src_len) };
    let source = match std::str::from_utf8(src) {
        Ok(s) => s,
        Err(_) => return -2,
    };
    let text = match run_source(source) {
        Ok(r) => r.output,
        Err(e) => format!("error: {e}\n"),
    };
    let bytes = text.as_bytes();
    if bytes.len() > out_cap {
        return -1;
    }
    unsafe {
        std::ptr::copy_nonoverlapping(bytes.as_ptr(), out_ptr, bytes.len());
    }
    bytes.len() as i32
}

#[allow(dead_code)]
fn main() {}