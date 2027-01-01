#include <jni.h>
#include <stdint.h>
#include <stdio.h>
#include <time.h>

extern uint32_t bytelab_zig_abi_version(void);
extern uint32_t bytelab_zig_triage_magic(uint8_t b0, uint8_t b1, uint8_t b2, uint8_t b3);
extern uint32_t bytelab_zig_decode_arm64_insn(uint32_t insn);
extern uint64_t bytelab_zig_scan_packed(uint64_t iterations);

static int64_t monotonic_nanos(void) {
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts) != 0) {
        return 0;
    }
    return ((int64_t)ts.tv_sec * 1000000000LL) + (int64_t)ts.tv_nsec;
}

static const char* arm64_mnemonic_for_code(uint32_t code) {
    switch (code) {
        case 1: return "NOP";
        case 2: return "RET";
        case 3: return "BL";
        case 4: return "B";
        case 5: return "B.COND";
        case 6: return "CBZ/CBNZ";
        case 7: return "SVC";
        case 8: return "BRK";
        case 9: return "ADRP";
        case 10: return "ADR";
        case 11: return "BR/BLR";
        case 12: return "STP/LDP";
        case 13: return "LDR/STR";
        case 14: return "ADD/SUB";
        case 15: return "MOVZ/MOVN";
        default: return "DATA";
    }
}

JNIEXPORT jint JNICALL
Java_com_example_core_nativecore_ZigBridge_nativeAbiVersion(JNIEnv* env, jclass clazz) {
    (void)env;
    (void)clazz;
    return (jint)bytelab_zig_abi_version();
}

JNIEXPORT jint JNICALL
Java_com_example_core_nativecore_ZigBridge_nativeClassifyMagic(
    JNIEnv* env,
    jclass clazz,
    jint b0,
    jint b1,
    jint b2,
    jint b3
) {
    (void)env;
    (void)clazz;
    return (jint)bytelab_zig_triage_magic(
        (uint8_t)(b0 & 0xFF),
        (uint8_t)(b1 & 0xFF),
        (uint8_t)(b2 & 0xFF),
        (uint8_t)(b3 & 0xFF)
    );
}

JNIEXPORT jstring JNICALL
Java_com_example_core_nativecore_ZigBridge_nativeDecodeArm64Opcode(
    JNIEnv* env,
    jclass clazz,
    jint opcode
) {
    (void)clazz;
    uint32_t code = bytelab_zig_decode_arm64_insn((uint32_t)opcode);
    const char* mnemonic = arm64_mnemonic_for_code(code);
    char buf[96];
    snprintf(buf, sizeof(buf), "{\"code\":%u,\"mnemonic\":\"%s\"}", code, mnemonic);
    return (*env)->NewStringUTF(env, buf);
}

JNIEXPORT jstring JNICALL
Java_com_example_core_nativecore_ZigBridge_nativeRunScanBenchmark(
    JNIEnv* env,
    jclass clazz,
    jlong iterations
) {
    (void)clazz;
    uint64_t iters = iterations > 0 ? (uint64_t)iterations : 16000000ULL;
    if (iters > 200000000ULL) iters = 200000000ULL;

    int64_t t0 = monotonic_nanos();
    uint64_t packed = bytelab_zig_scan_packed(iters);
    int64_t t1 = monotonic_nanos();

    uint64_t checksum = packed & 0xFFFFFFFFULL;
    uint64_t hits = (packed >> 32ULL) & 0xFFFFFFFFULL;
    double elapsed_ms = (t1 >= t0) ? ((double)(t1 - t0) / 1000000.0) : 0.0;
    uint32_t sample_code = bytelab_zig_triage_magic(0x47, 0x44, 0x50, 0x43);

    char buf[256];
    snprintf(
        buf,
        sizeof(buf),
        "{\"engine\":\"zig\",\"abiVersion\":%u,\"iterations\":%llu,\"checksum\":%llu,\"hits\":%llu,\"sampleCode\":%u,\"elapsedMs\":%.2f}",
        bytelab_zig_abi_version(),
        (unsigned long long)iters,
        (unsigned long long)checksum,
        (unsigned long long)hits,
        sample_code,
        elapsed_ms
    );
    return (*env)->NewStringUTF(env, buf);
}
