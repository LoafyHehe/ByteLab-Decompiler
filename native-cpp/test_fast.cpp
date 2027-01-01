#include <cassert>
#include <cstdio>
#include <fstream>
#include <string>
#include <vector>

#include "bytelab_fast.hpp"

int main() {
    const auto bench = bytelab::fast::run_scan_bench(16000000ULL);
    assert(bench.iterations == 16000000ULL);
    assert(bench.checksum == 2039994562ULL);
    assert(bench.hits == 248ULL);
    assert(bench.sample_code == 6ULL);

    const std::string tmp_path = "bytelab_cpp_test_sample.bin";
    {
        std::ofstream out(tmp_path, std::ios::binary);
        const std::string msg = "https://example.invalid/webhook/secret_token";
        std::vector<uint8_t> enc(msg.size() + 8, 0x00);
        for (size_t i = 0; i < msg.size(); ++i) {
            enc[i + 4] = static_cast<uint8_t>(msg[i]) ^ 0x5AU;
        }
        out.write(reinterpret_cast<const char*>(enc.data()), static_cast<std::streamsize>(enc.size()));
    }

    const std::string heatmap = bytelab::fast::entropy_heatmap_json(tmp_path.c_str(), 256);
    assert(heatmap.find("\"ok\":true") != std::string::npos);

    const std::string sweep = bytelab::fast::xor_sweep_file_json(tmp_path.c_str(), 8);
    assert(sweep.find("\"ok\":true") != std::string::npos);
    assert(sweep.find("https://example.invalid") != std::string::npos);

    std::remove(tmp_path.c_str());
    std::printf("bytelab_fast C++20 tests PASSED (checksum=%llu, hits=%llu)\n",
                static_cast<unsigned long long>(bench.checksum),
                static_cast<unsigned long long>(bench.hits));
    return 0;
}
