#include "bytelab_fast.hpp"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <sstream>
#include <vector>

#if defined(__aarch64__) || defined(_M_ARM64)
#include <arm_neon.h>
#define BYTELAB_HAS_NEON 1
#else
#define BYTELAB_HAS_NEON 0
#endif

namespace bytelab::fast {

namespace {

inline uint32_t lcg_next(uint32_t state) noexcept {
    return static_cast<uint32_t>((static_cast<uint64_t>(state) * 1664525ULL + 1013904223ULL) & 0xFFFFFFFFULL);
}

std::string json_escape(const std::string& input) {
    std::string out;
    out.reserve(input.size() + 8);
    for (unsigned char c : input) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20 || c > 0x7E) {
                    out += '?';
                } else {
                    out.push_back(static_cast<char>(c));
                }
                break;
        }
    }
    return out;
}

inline bool is_printable_ascii(uint8_t c) noexcept {
    return (c >= 0x20 && c <= 0x7E) || c == '\t';
}

bool has_interesting_indicator(const std::string& s) {
    static constexpr const char* kNeedles[] = {
        "http://", "https://", "discord", "webhook", "DEX", "ELF",
        "token", "secret", "apikey", "api_key", "password", "://",
        "com.", "org.", "lib/", "assets/"
    };
    for (const char* needle : kNeedles) {
        if (s.find(needle) != std::string::npos) return true;
    }
    return false;
}

void xor_buffer_range(const uint8_t* src, uint8_t* dst, size_t n, uint8_t key) noexcept {
#if BYTELAB_HAS_NEON
    const uint8x16_t kvec = vdupq_n_u8(key);
    size_t i = 0;
    for (; i + 16 <= n; i += 16) {
        uint8x16_t v = vld1q_u8(src + i);
        vst1q_u8(dst + i, veorq_u8(v, kvec));
    }
    for (; i < n; ++i) {
        dst[i] = src[i] ^ key;
    }
#else
    for (size_t i = 0; i < n; ++i) {
        dst[i] = src[i] ^ key;
    }
#endif
}

}  // namespace

uint32_t classify_magic(uint8_t b0, uint8_t b1, uint8_t b2, uint8_t b3) noexcept {
    if (b0 == 0x64 && b1 == 0x65 && b2 == 0x78 && b3 == 0x0A) return 1;  // DEX
    if (b0 == 0x7F && b1 == 0x45 && b2 == 0x4C && b3 == 0x46) return 2;  // ELF
    if (b0 == 0x4D && b1 == 0x5A) return 3;                              // PE
    if (b0 == 0xCF && b1 == 0xFA && b2 == 0xED && b3 == 0xFE) return 4;  // MACH-O64
    if (b0 == 0x50 && b1 == 0x4B && b2 == 0x03 && b3 == 0x04) return 5;  // ZIP/APK
    if (b0 == 0x47 && b1 == 0x44 && b2 == 0x50 && b3 == 0x43) return 6;  // GDPC
    if (b0 == 0x47 && b1 == 0x44 && b2 == 0x53 && b3 == 0x43) return 7;  // GDSC
    if (b0 == 0x52 && b1 == 0x53 && b2 == 0x52 && b3 == 0x43) return 8;  // RSRC
    if (b0 == 0x47 && b1 == 0x53 && b2 == 0x54 && b3 == 0x32) return 9;  // GST2
    if (b0 == 0x00 && b1 == 0x61 && b2 == 0x73 && b3 == 0x6D) return 10; // WASM
    if (b0 == 0x1B && b1 == 0x4C && b2 == 0x75 && b3 == 0x61) return 11; // LUA
    if (b0 == 0x43 && b1 == 0x57 && b2 == 0x53) return 12;               // SWF-CWS
    if (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) return 13; // PNG
    if (b0 == 0x4F && b1 == 0x67 && b2 == 0x67 && b3 == 0x53) return 14; // OGG
    return 0;
}

ScanBenchResult run_scan_bench(uint64_t iterations) noexcept {
    uint32_t state = 0x1AB00004U;
    uint32_t checksum = 0U;
    uint64_t hits = 0ULL;
    uint8_t b0 = 0, b1 = 0, b2 = 0, b3 = 0;

    for (uint64_t i = 0; i < iterations; ++i) {
        state = lcg_next(state);
        const uint8_t byte_val = static_cast<uint8_t>((state >> 16) & 0xFFU);
        b0 = b1;
        b1 = b2;
        b2 = b3;
        b3 = byte_val;
        checksum = (checksum + byte_val) & 0xFFFFFFFFU;
        if (classify_magic(b0, b1, b2, b3) != 0U) {
            ++hits;
        }
    }

    return ScanBenchResult{
        iterations,
        static_cast<uint64_t>(checksum),
        hits,
        static_cast<uint64_t>(classify_magic(0x47, 0x44, 0x50, 0x43))
    };
}

std::string entropy_heatmap_json(const char* path, int block_size) {
    if (!path || !*path) {
        return R"({"ok":false,"error":"empty path"})";
    }
    FILE* f = std::fopen(path, "rb");
    if (!f) {
        return R"({"ok":false,"error":"unable to open file"})";
    }

    const size_t bs = static_cast<size_t>(std::clamp(block_size, 256, 65536));
    std::vector<uint8_t> buf(bs);
    std::array<uint64_t, 256> total_hist{};
    uint64_t total_bytes = 0;
    uint64_t block_count = 0;
    uint64_t high_entropy_blocks = 0;
    double max_block_entropy = 0.0;

    while (true) {
        const size_t n = std::fread(buf.data(), 1, bs, f);
        if (n == 0) break;
        ++block_count;
        total_bytes += n;

        std::array<uint32_t, 256> hist{};
        for (size_t i = 0; i < n; ++i) {
            const uint8_t v = buf[i];
            ++hist[v];
            ++total_hist[v];
        }

        double ent = 0.0;
        const double inv_n = 1.0 / static_cast<double>(n);
        for (uint32_t count : hist) {
            if (count == 0) continue;
            const double p = static_cast<double>(count) * inv_n;
            ent -= p * std::log2(p);
        }
        if (ent > max_block_entropy) max_block_entropy = ent;
        if (ent >= 7.2) ++high_entropy_blocks;

        // Cap file scan at 32 MiB to guarantee bounded mobile latency
        if (total_bytes >= 32ULL * 1024ULL * 1024ULL) break;
    }
    std::fclose(f);

    double overall_entropy = 0.0;
    if (total_bytes > 0) {
        const double inv_total = 1.0 / static_cast<double>(total_bytes);
        for (uint64_t count : total_hist) {
            if (count == 0) continue;
            const double p = static_cast<double>(count) * inv_total;
            overall_entropy -= p * std::log2(p);
        }
    }

    std::ostringstream oss;
    oss << "{\"ok\":true"
        << ",\"engine\":\"cpp20\""
        << ",\"neon\":" << (BYTELAB_HAS_NEON ? "true" : "false")
        << ",\"bytesScanned\":" << total_bytes
        << ",\"blockSize\":" << bs
        << ",\"blockCount\":" << block_count
        << ",\"highEntropyBlocks\":" << high_entropy_blocks
        << ",\"overallEntropy\":" << overall_entropy
        << ",\"maxBlockEntropy\":" << max_block_entropy
        << "}";
    return oss.str();
}

std::string xor_sweep_file_json(const char* path, int min_printable_len) {
    if (!path || !*path) {
        return R"({"ok":false,"error":"empty path"})";
    }
    FILE* f = std::fopen(path, "rb");
    if (!f) {
        return R"({"ok":false,"error":"unable to open file"})";
    }

    constexpr size_t kMaxProbeBytes = 1024U * 1024U;
    std::vector<uint8_t> raw(kMaxProbeBytes);
    const size_t n = std::fread(raw.data(), 1, kMaxProbeBytes, f);
    std::fclose(f);
    raw.resize(n);

    const size_t min_len = static_cast<size_t>(std::clamp(min_printable_len, 4, 64));
    std::vector<uint8_t> decoded(n);

    struct XorHit {
        uint8_t key;
        size_t offset;
        std::string preview;
        bool high_signal;
    };
    std::vector<XorHit> high_hits;
    std::vector<XorHit> low_hits;
    high_hits.reserve(32);
    low_hits.reserve(32);

    for (uint16_t key = 1; key <= 255; ++key) {
        xor_buffer_range(raw.data(), decoded.data(), n, static_cast<uint8_t>(key));
        size_t run_start = 0;
        size_t run_len = 0;
        size_t per_key_hits = 0;
        auto flush_run = [&]() {
            if (run_len >= min_len && per_key_hits < 4) {
                const size_t take = std::min<size_t>(run_len, 96);
                std::string text(reinterpret_cast<const char*>(decoded.data() + run_start), take);
                const bool sig = has_interesting_indicator(text);
                if (sig && high_hits.size() < 128) {
                    high_hits.push_back(XorHit{static_cast<uint8_t>(key), run_start, std::move(text), true});
                    ++per_key_hits;
                } else if (!sig && run_len >= min_len + 8 && low_hits.size() < 64) {
                    low_hits.push_back(XorHit{static_cast<uint8_t>(key), run_start, std::move(text), false});
                    ++per_key_hits;
                }
            }
            run_len = 0;
        };
        for (size_t i = 0; i < n; ++i) {
            if (is_printable_ascii(decoded[i])) {
                if (run_len == 0) run_start = i;
                ++run_len;
            } else {
                flush_run();
                if (per_key_hits >= 4) break;
            }
        }
        if (per_key_hits < 4) {
            flush_run();
        }
        if (high_hits.size() >= 128) break;
    }

    std::vector<XorHit> hits;
    hits.reserve(high_hits.size() + low_hits.size());
    for (auto& h : high_hits) hits.push_back(std::move(h));
    for (auto& h : low_hits) hits.push_back(std::move(h));

    std::sort(hits.begin(), hits.end(), [](const XorHit& a, const XorHit& b) {
        if (a.high_signal != b.high_signal) return a.high_signal > b.high_signal;
        return a.preview.size() > b.preview.size();
    });
    if (hits.size() > 16) hits.resize(16);

    std::ostringstream oss;
    oss << "{\"ok\":true"
        << ",\"engine\":\"cpp20\""
        << ",\"neon\":" << (BYTELAB_HAS_NEON ? "true" : "false")
        << ",\"bytesProbed\":" << n
        << ",\"hitCount\":" << hits.size()
        << ",\"hits\":[";
    for (size_t i = 0; i < hits.size(); ++i) {
        if (i > 0) oss << ',';
        oss << "{\"key\":" << static_cast<int>(hits[i].key)
            << ",\"offset\":" << hits[i].offset
            << ",\"highSignal\":" << (hits[i].high_signal ? "true" : "false")
            << ",\"preview\":\"" << json_escape(hits[i].preview) << "\"}";
    }
    oss << "]}";
    return oss.str();
}

}  // namespace bytelab::fast
