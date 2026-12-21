#pragma once
#include <jni.h>

extern "C" {
JNIEXPORT jstring JNICALL
Java_org_sample_ndk_NativeBridge_describeEngine(JNIEnv* env, jobject thiz);
}
