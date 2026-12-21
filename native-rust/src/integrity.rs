use sha2::{Digest, Sha256};
use std::fs::File;
use std::io::{BufReader, Read};

pub fn sha256_file(path: &str) -> Result<String, String> {
    let file = File::open(path).map_err(|e| format!("open failed: {e}"))?;
    let mut reader = BufReader::with_capacity(8192, file);
    let mut hasher = Sha256::new();
    let mut buf = [0u8; 8192];

    loop {
        let n = reader.read(&mut buf).map_err(|e| format!("read failed: {e}"))?;
        if n == 0 {
            break;
        }
        hasher.update(&buf[..n]);
    }

    Ok(hasher
        .finalize()
        .iter()
        .map(|b| format!("{b:02x}"))
        .collect::<String>())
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
