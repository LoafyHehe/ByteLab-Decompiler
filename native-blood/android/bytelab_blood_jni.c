#include <jni.h>
#include <stdint.h>
#include <stdio.h>
#include <time.h>

extern uint64_t bytelab_blood_abi_version(void);
extern uint64_t bytelab_blood_classify_magic(uint64_t b0, uint64_t b1, uint64_t b2, uint64_t b3);
extern uint64_t bytelab_blood_scan_packed(uint64_t iterations);

static int64_t monotonic_nanos(void) {
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts) != 0) {
        return 0;
    }
    return ((int64_t)ts.tv_sec * 1000000000LL) + (int64_t)ts.tv_nsec;
}

JNIEXPORT jint JNICALL
Java_com_example_core_nativecore_BloodBridge_nativeAbiVersion(
    JNIEnv *env,
    jclass clazz
) {
    (void)env;
    (void)clazz;
    return (jint)bytelab_blood_abi_version();
}

JNIEXPORT jint JNICALL
Java_com_example_core_nativecore_BloodBridge_nativeClassifyMagic(
    JNIEnv *env,
    jclass clazz,
    jint b0,
    jint b1,
    jint b2,
    jint b3
) {
    (void)env;
    (void)clazz;
    return (jint)bytelab_blood_classify_magic(
        (uint64_t)(b0 & 0xFF),
        (uint64_t)(b1 & 0xFF),
        (uint64_t)(b2 & 0xFF),
        (uint64_t)(b3 & 0xFF)
    );
}

JNIEXPORT jstring JNICALL
Java_com_example_core_nativecore_BloodBridge_nativeRunScanBenchmark(
    JNIEnv *env,
    jclass clazz,
    jlong iterations
) {
    (void)clazz;
    uint64_t iters = iterations > 0 ? (uint64_t)iterations : 16000000ULL;
    if (iters > 200000000ULL) {
        iters = 200000000ULL;
    }

    int64_t start_ns = monotonic_nanos();
    uint64_t packed = bytelab_blood_scan_packed(iters);
    int64_t end_ns = monotonic_nanos();

    uint64_t checksum = packed & 0xFFFFFFFFULL;
    uint64_t hits = (packed >> 32ULL) & 0xFFFFFFFFULL;
    double elapsed_ms = (end_ns >= start_ns) ? ((double)(end_ns - start_ns) / 1000000.0) : 0.0;
    uint64_t sample_code = bytelab_blood_classify_magic(0x47ULL, 0x44ULL, 0x50ULL, 0x43ULL);

    char buf[256];
    snprintf(
        buf,
        sizeof(buf),
        "{\"engine\":\"blood\",\"abiVersion\":%llu,\"iterations\":%llu,\"checksum\":%llu,\"hits\":%llu,\"sampleCode\":%llu,\"elapsedMs\":%.2f}",
        (unsigned long long)bytelab_blood_abi_version(),
        (unsigned long long)iters,
        (unsigned long long)checksum,
        (unsigned long long)hits,
        (unsigned long long)sample_code,
        elapsed_ms
    );

    return (*env)->NewStringUTF(env, buf);
}
