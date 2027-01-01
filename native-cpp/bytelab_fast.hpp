#pragma once

#include <cstdint>
#include <string>

namespace bytelab::fast {

struct ScanBenchResult {
    uint64_t iterations;
    uint64_t checksum;
    uint64_t hits;
    uint64_t sample_code;
};

uint32_t classify_magic(uint8_t b0, uint8_t b1, uint8_t b2, uint8_t b3) noexcept;
ScanBenchResult run_scan_bench(uint64_t iterations) noexcept;
std::string entropy_heatmap_json(const char* path, int block_size);
std::string xor_sweep_file_json(const char* path, int min_printable_len);

}  // namespace bytelab::fast
