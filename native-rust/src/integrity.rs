use sha2::{Digest, Sha256};
use std::fs::File;
use std::io::Read;

const IO_BUF_SIZE: usize = 256 * 1024;
const HEX_DIGITS: &[u8; 16] = b"0123456789abcdef";

fn encode_hex_lower(bytes: &[u8]) -> String {
    let mut out = String::with_capacity(bytes.len() * 2);
    for &b in bytes {
        out.push(HEX_DIGITS[(b >> 4) as usize] as char);
        out.push(HEX_DIGITS[(b & 0x0f) as usize] as char);
    }
    out
}

pub fn sha256_file(path: &str) -> Result<String, String> {
    let mut file = File::open(path).map_err(|e| format!("open failed: {e}"))?;
    let mut hasher = Sha256::new();
    let mut buf = vec![0u8; IO_BUF_SIZE];

    loop {
        let n = file.read(&mut buf).map_err(|e| format!("read failed: {e}"))?;
        if n == 0 {
            break;
        }
        hasher.update(&buf[..n]);
    }

    Ok(encode_hex_lower(&hasher.finalize()))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn computes_expected_sha256_for_abc() {
        let p = std::env::temp_dir().join(format!("bytelab_rust_sha_{}.txt", std::process::id()));
        std::fs::write(&p, b"abc").unwrap();
        let digest = sha256_file(p.to_str().unwrap()).unwrap();
        let _ = std::fs::remove_file(&p);
        assert_eq!(
            digest,
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        );
    }

    #[test]
    fn returns_err_on_missing_file() {
        assert!(sha256_file("/nonexistent/bytelab_missing_file.bin").is_err());
    }
}
