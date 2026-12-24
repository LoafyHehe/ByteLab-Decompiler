use serde::Serialize;
use std::fs::File;
use std::io::Read;

const IO_BUF_SIZE: usize = 256 * 1024;
const MAX_ENTROPY_BYTES: u64 = 128 * 1024 * 1024;

#[derive(Serialize)]
pub struct EntropyReport {
    pub ok: bool,
    pub bytes_analyzed: u64,
    pub truncated: bool,
    pub shannon_entropy: f64,
    pub null_ratio: f64,
    pub printable_ascii_ratio: f64,
    pub packed_likely: bool,
    pub error: Option<String>,
}

fn finish_entropy(counts: &[u64; 256], total: u64) -> (f64, f64, f64) {
    if total == 0 {
        return (0.0, 0.0, 0.0);
    }
    let total_f = total as f64;
    let mut entropy = 0.0f64;
    for &c in counts.iter() {
        if c > 0 {
            let p = (c as f64) / total_f;
            entropy -= p * p.log2();
        }
    }
    let null_ratio = (counts[0] as f64) / total_f;
    let mut printable = counts[b'\t' as usize] + counts[b'\n' as usize] + counts[b'\r' as usize];
    for b in 0x20usize..=0x7eusize {
        printable += counts[b];
    }
    let printable_ratio = (printable as f64) / total_f;
    let rounded_entropy = (entropy * 10000.0).round() / 10000.0;
    let rounded_null = (null_ratio * 10000.0).round() / 10000.0;
    let rounded_print = (printable_ratio * 10000.0).round() / 10000.0;
    (rounded_entropy, rounded_null, rounded_print)
}

/// Computes Shannon entropy (0.0..=8.0 bits/byte) of an in-memory byte slice.
pub fn compute_slice_entropy(data: &[u8]) -> f64 {
    if data.is_empty() {
        return 0.0;
    }
    let mut counts = [0u64; 256];
    for &b in data {
        counts[b as usize] += 1;
    }
    finish_entropy(&counts, data.len() as u64).0
}

/// Streams a file with a 256 KB buffer to calculate exact Shannon entropy and byte composition.
pub fn analyze_file_entropy(path: &str) -> EntropyReport {
    let mut file = match File::open(path) {
        Ok(f) => f,
        Err(e) => {
            return EntropyReport {
                ok: false,
                bytes_analyzed: 0,
                truncated: false,
                shannon_entropy: 0.0,
                null_ratio: 0.0,
                printable_ascii_ratio: 0.0,
                packed_likely: false,
                error: Some(format!("open error: {e}")),
            }
        }
    };

    let mut counts = [0u64; 256];
    let mut buf = vec![0u8; IO_BUF_SIZE];
    let mut total = 0u64;
    let mut truncated = false;

    loop {
        if total >= MAX_ENTROPY_BYTES {
            truncated = true;
            break;
        }
        let max_read = ((MAX_ENTROPY_BYTES - total) as usize).min(IO_BUF_SIZE);
        match file.read(&mut buf[..max_read]) {
            Ok(0) => break,
            Ok(n) => {
                for &b in &buf[..n] {
                    counts[b as usize] += 1;
                }
                total += n as u64;
            }
            Err(e) => {
                return EntropyReport {
                    ok: false,
                    bytes_analyzed: total,
                    truncated: false,
                    shannon_entropy: 0.0,
                    null_ratio: 0.0,
                    printable_ascii_ratio: 0.0,
                    packed_likely: false,
                    error: Some(format!("read error: {e}")),
                }
            }
        }
    }

    let (shannon_entropy, null_ratio, printable_ascii_ratio) = finish_entropy(&counts, total);
    let packed_likely = total >= 4096 && shannon_entropy >= 7.2;

    EntropyReport {
        ok: true,
        bytes_analyzed: total,
        truncated,
        shannon_entropy,
        null_ratio,
        printable_ascii_ratio,
        packed_likely,
        error: None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn computes_zero_and_max_entropy() {
        assert_eq!(compute_slice_entropy(&[]), 0.0);
        assert_eq!(compute_slice_entropy(&[0u8; 1024]), 0.0);
        let full: Vec<u8> = (0u8..=255u8).collect();
        let e = compute_slice_entropy(&full);
        assert!((e - 8.0).abs() < 0.001, "expected ~8.0 got {e}");
    }

    #[test]
    fn analyzes_file_and_handles_missing() {
        let p = std::env::temp_dir().join(format!(
            "bytelab_rust_entropy_{}.bin",
            std::process::id()
        ));
        let mut data = Vec::with_capacity(4096);
        for _ in 0..16 {
            for b in 0u8..=255u8 {
                data.push(b);
            }
        }
        std::fs::write(&p, &data).unwrap();
        let rep = analyze_file_entropy(p.to_str().unwrap());
        let _ = std::fs::remove_file(&p);
        assert!(rep.ok);
        assert_eq!(rep.bytes_analyzed, 4096);
        assert!(rep.packed_likely);
        assert!(!rep.truncated);

        assert!(!analyze_file_entropy("/nonexistent/bytelab_no_entropy.bin").ok);
    }
}
