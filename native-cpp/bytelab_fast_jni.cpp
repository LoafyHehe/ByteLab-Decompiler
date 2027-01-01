#include <jni.h>
#include <cstdio>
#include <ctime>
#include <string>

#include "bytelab_fast.hpp"

namespace {

int64_t monotonic_nanos() noexcept {
    struct timespec ts {};
    if (clock_gettime(CLOCK_MONOTONIC, &ts) != 0) {
        return 0;
    }
    return static_cast<int64_t>(ts.tv_sec) * 1000000000LL + static_cast<int64_t>(ts.tv_nsec);
}

std::string jstring_to_std(JNIEnv* env, jstring s) {
    if (!s) return {};
    const char* utf = env->GetStringUTFChars(s, nullptr);
    if (!utf) return {};
    std::string out(utf);
    env->ReleaseStringUTFChars(s, utf);
    return out;
}

}  // namespace

extern "C" {

JNIEXPORT jint JNICALL
Java_com_example_core_nativecore_FastCppBridge_nativeAbiVersion(JNIEnv*, jclass) {
    return 1;
}

JNIEXPORT jstring JNICALL
Java_com_example_core_nativecore_FastCppBridge_nativeRunScanBenchmark(
    JNIEnv* env,
    jclass,
    jlong iterations
) {
    uint64_t iters = iterations > 0 ? static_cast<uint64_t>(iterations) : 16000000ULL;
    if (iters > 200000000ULL) iters = 200000000ULL;

    const int64_t t0 = monotonic_nanos();
    const auto res = bytelab::fast::run_scan_bench(iters);
    const int64_t t1 = monotonic_nanos();
    const double elapsed_ms = (t1 >= t0) ? (static_cast<double>(t1 - t0) / 1000000.0) : 0.0;

#if defined(__aarch64__) || defined(_M_ARM64)
    const char* simd = "neon";
#else
    const char* simd = "scalar";
#endif

    char buf[320];
    std::snprintf(
        buf,
        sizeof(buf),
        "{\"engine\":\"cpp20\",\"simd\":\"%s\",\"abiVersion\":1,\"iterations\":%llu,\"checksum\":%llu,\"hits\":%llu,\"sampleCode\":%llu,\"elapsedMs\":%.2f}",
        simd,
        static_cast<unsigned long long>(res.iterations),
        static_cast<unsigned long long>(res.checksum),
        static_cast<unsigned long long>(res.hits),
        static_cast<unsigned long long>(res.sample_code),
        elapsed_ms
    );
    return env->NewStringUTF(buf);
}

JNIEXPORT jstring JNICALL
Java_com_example_core_nativecore_FastCppBridge_nativeEntropyHeatmapFile(
    JNIEnv* env,
    jclass,
    jstring path,
    jint blockSize
) {
    const std::string p = jstring_to_std(env, path);
    const std::string json = bytelab::fast::entropy_heatmap_json(p.c_str(), static_cast<int>(blockSize));
    return env->NewStringUTF(json.c_str());
}

JNIEXPORT jstring JNICALL
Java_com_example_core_nativecore_FastCppBridge_nativeXorSweepFile(
    JNIEnv* env,
    jclass,
    jstring path,
    jint minPrintableLen
) {
    const std::string p = jstring_to_std(env, path);
    const std::string json = bytelab::fast::xor_sweep_file_json(p.c_str(), static_cast<int>(minPrintableLen));
    return env->NewStringUTF(json.c_str());
}

}  // extern "C"
