// Deterministic property-based fuzz tests across ByteLab Rust core parsers (#7).

#[cfg(test)]
mod fuzz_tests {
    use crate::{
        collab_patch, deobf_entropy, encrypted_export, il2cpp, lua_asar, macho_ios, media_demux,
        pe_dotnet, rules_scanner, sandbox, swf_hermes, wasm_lifter,
    };

    fn lcg(state: &mut u64) -> u64 {
        *state = state
            .wrapping_mul(6364136223846793005)
            .wrapping_add(1442695040888963407);
        *state
    }

    #[test]
    fn fuzz_all_parsers_never_panic_on_random_bytes() {
        let mut seed = 0xB17E_1AB0_2026_0004u64;
        for _ in 0..256 {
            let len = (lcg(&mut seed) as usize) % 256;
            let buf: Vec<u8> = (0..len).map(|_| (lcg(&mut seed) >> 32) as u8).collect();

            let _ = pe_dotnet::parse_pe_dotnet_bytes(&buf);
            let _ = wasm_lifter::parse_wasm_bytes(&buf);
            let _ = macho_ios::parse_macho_bytes(&buf);
            let _ = macho_ios::parse_bplist_bytes(&buf);
            let _ = lua_asar::parse_luau_bytes(&buf);
            let _ = lua_asar::parse_asar_header_bytes(&buf);
            let _ = il2cpp::parse_il2cpp_bytes(&buf);
            let _ = media_demux::parse_media_demux_bytes(&buf);
            let _ = swf_hermes::parse_swf_bytes(&buf);
            let _ = swf_hermes::parse_hermes_bytes(&buf);
            let _ = encrypted_export::parse_blenc_header(&buf);
            let _ = deobf_entropy::analyze_bytes(&buf, 64);

            let rules = vec![rules_scanner::YaraLiteRule {
                id: "fuzz".to_string(),
                severity: "HIGH".to_string(),
                hex_pattern: "4D 5A ?? 00".to_string(),
            }];
            let rep = rules_scanner::scan_bytes_with_rules(&buf, &rules, 8);
            assert!(rep.risk_score <= 100);
        }
    }

    #[test]
    fn fuzz_guard_slice_and_involutions() {
        let mut seed = 0xCAFE_BABEu64;
        for _ in 0..1024 {
            let total = (lcg(&mut seed) >> 16) as usize % 65_536;
            let off = (lcg(&mut seed) >> 16) as usize % 131_072;
            let req = (lcg(&mut seed) >> 16) as usize % 65_536;
            let sl = sandbox::guard_slice(off, req, total);
            assert!(sl.offset + sl.length <= sl.total_size);
        }
        let alpha: Vec<u8> = (0u8..=255).collect();
        assert_eq!(deobf_entropy::rot13_bytes(&deobf_entropy::rot13_bytes(&alpha)), alpha);
        assert_eq!(deobf_entropy::xor_bytes(&deobf_entropy::xor_bytes(&alpha, 0xA7), 0xA7), alpha);
        let code = collab_patch::format_room_code(42);
        assert!(code.starts_with("BL-"));
    }
}
