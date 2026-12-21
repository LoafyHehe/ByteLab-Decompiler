#include "native_bridge.h"

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM*, void*) {
    return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT jstring JNICALL
Java_org_sample_ndk_NativeBridge_describeEngine(JNIEnv* env, jobject) {
    return env->NewStringUTF("ByteLab Native C++ Fixture");
}
