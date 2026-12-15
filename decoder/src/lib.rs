use std::slice;
/// Caller provides separate valid buffers with the given lengths.
#[no_mangle]
pub unsafe extern "C" fn decode(src: *const u8, len: usize, dst: *mut u8, size: usize) -> bool {
    std::panic::catch_unwind(|| {
        let mut decoder = oozextract::Extractor::new();
        matches!(decoder.read_from_slice(slice::from_raw_parts(src, len),
                 slice::from_raw_parts_mut(dst, size)), Ok(n) if n == size)
    }).unwrap_or(false)
}
