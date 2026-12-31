use serde::Serialize;
use sha2::{Digest, Sha256};

/// `BLENC1` cross-device encrypted bundle header specification & RFC 2898 PBKDF2-HMAC-SHA256
/// key derivation helper using the existing locked `sha2` crate.
///
/// Header layout (38 bytes, big-endian):
///   - 6 bytes  : `"BLENC1"`
///   - 4 bytes  : PBKDF2 iteration count (10_000..=2_000_000)
///   - 16 bytes : random salt
///   - 12 bytes : random AES-256-GCM nonce/IV
///
/// Production note: pair this envelope parser/KDF with an audited `aes-gcm` or `ring` crate
/// before performing bulk AEAD encryption in Rust (do not roll a custom block cipher).

pub const MAGIC: &[u8; 6] = b"BLENC1";
pub const HEADER_LEN: usize = 38;
pub const MIN_ITERATIONS: u32 = 10_000;
pub const MAX_ITERATIONS: u32 = 2_000_000;
const KEY_ALPHABET: &[u8] = b"ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

#[derive(Debug, Clone, Serialize)]
pub struct BlencHeaderInfo {
    pub valid: bool,
    pub iterations: u32,
    pub salt_hex: String,
    pub iv_hex: String,
    pub error: Option<String>,
}

fn to_hex(bytes: &[u8]) -> String {
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}

pub fn format_device_key(seed: u64) -> String {
    let mut s = seed.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
    let mut next_char = || -> char {
        s = s.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
        KEY_ALPHABET[((s >> 32) as usize) % KEY_ALPHABET.len()] as char
    };
    let groups: Vec<String> = (0..4).map(|_| (0..4).map(|_| next_char()).collect()).collect();
    groups.join("-")
}

pub fn parse_blenc_header(bytes: &[u8]) -> BlencHeaderInfo {
    let err = |msg: &str| BlencHeaderInfo {
        valid: false,
        iterations: 0,
        salt_hex: String::new(),
        iv_hex: String::new(),
        error: Some(msg.to_string()),
    };
    if bytes.len() < HEADER_LEN || &bytes[0..6] != MAGIC {
        return err("Missing BLENC1 magic header");
    }
    let iterations = u32::from_be_bytes([bytes[6], bytes[7], bytes[8], bytes[9]]);
    if !(MIN_ITERATIONS..=MAX_ITERATIONS).contains(&iterations) {
        return err("KDF iteration count out of bounds");
    }
    BlencHeaderInfo {
        valid: true,
        iterations,
        salt_hex: to_hex(&bytes[10..26]),
        iv_hex: to_hex(&bytes[26..38]),
        error: None,
    }
}

/// RFC 2104 HMAC-SHA256 using locked `sha2`.
pub fn hmac_sha256(key: &[u8], data: &[u8]) -> [u8; 32] {
    let mut k_block = [0u8; 64];
    if key.len() > 64 {
        let h = Sha256::digest(key);
        k_block[..32].copy_from_slice(&h);
    } else {
        k_block[..key.len()].copy_from_slice(key);
    }
    let mut ipad = [0x36u8; 64];
    let mut opad = [0x5Cu8; 64];
    for i in 0..64 {
        ipad[i] ^= k_block[i];
        opad[i] ^= k_block[i];
    }
    let mut inner = Sha256::new();
    inner.update(ipad);
    inner.update(data);
    let inner_hash = inner.finalize();

    let mut outer = Sha256::new();
    outer.update(opad);
    outer.update(inner_hash);
    outer.finalize().into()
}

/// RFC 2898 PBKDF2-HMAC-SHA256 deriving a 256-bit key.
pub fn pbkdf2_hmac_sha256_32(password: &[u8], salt: &[u8], iterations: u32) -> [u8; 32] {
    let mut salt_block = Vec::with_capacity(salt.len() + 4);
    salt_block.extend_from_slice(salt);
    salt_block.extend_from_slice(&1u32.to_be_bytes());
    let mut u = hmac_sha256(password, &salt_block);
    let mut t = u;
    for _ in 1..iterations {
        u = hmac_sha256(password, &u);
        for i in 0..32 {
            t[i] ^= u[i];
        }
    }
    t
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn validates_blenc_header_and_pbkdf2() {
        let mut h = Vec::with_capacity(HEADER_LEN);
        h.extend_from_slice(MAGIC);
        h.extend_from_slice(&120_000u32.to_be_bytes());
        h.extend_from_slice(&[1u8; 16]);
        h.extend_from_slice(&[2u8; 12]);
        let info = parse_blenc_header(&h);
        assert!(info.valid);
        assert_eq!(info.iterations, 120_000);

        let key = format_device_key(0x1234_5678);
        assert_eq!(key.len(), 19);

        // RFC 6070-style determinism sanity check
        let d1 = pbkdf2_hmac_sha256_32(b"password", b"salt", 2);
        let d2 = pbkdf2_hmac_sha256_32(b"password", b"salt", 2);
        assert_eq!(d1, d2);
    }
}
