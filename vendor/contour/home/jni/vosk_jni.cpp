#include <jni.h>
#include <dlfcn.h>
#include <android/log.h>
#include <stdint.h>
#include <string>

#define LOG_TAG "glitchos_vosk"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

using FnSetLogLevel = void (*)(int);
using FnModelNew = void* (*)(const char*);
using FnModelFree = void (*)(void*);
using FnRecNew = void* (*)(void*, float);
using FnRecNewGrm = void* (*)(void*, float, const char*);
using FnRecAcceptS = int (*)(void*, const short*, int);
using FnRecResult = const char* (*)(void*);
using FnRecPartial = const char* (*)(void*);
using FnRecReset = void (*)(void*);
using FnRecFree = void (*)(void*);

struct VoskApi {
    void* handle = nullptr;
    FnSetLogLevel set_log_level = nullptr;
    FnModelNew model_new = nullptr;
    FnModelFree model_free = nullptr;
    FnRecNew rec_new = nullptr;
    FnRecNewGrm rec_new_grm = nullptr;
    FnRecAcceptS rec_accept_s = nullptr;
    FnRecResult rec_result = nullptr;
    FnRecPartial rec_partial = nullptr;
    FnRecReset rec_reset = nullptr;
    FnRecFree rec_free = nullptr;

    bool ensureLoaded() {
        if (handle != nullptr) return true;
        handle = dlopen("libvosk.so", RTLD_NOW);
        if (!handle) {
            LOGE("dlopen(libvosk.so) failed: %s", dlerror());
            return false;
        }
        set_log_level = reinterpret_cast<FnSetLogLevel>(dlsym(handle, "vosk_set_log_level"));
        model_new = reinterpret_cast<FnModelNew>(dlsym(handle, "vosk_model_new"));
        model_free = reinterpret_cast<FnModelFree>(dlsym(handle, "vosk_model_free"));
        rec_new = reinterpret_cast<FnRecNew>(dlsym(handle, "vosk_recognizer_new"));
        rec_new_grm = reinterpret_cast<FnRecNewGrm>(dlsym(handle, "vosk_recognizer_new_grm"));
        rec_accept_s = reinterpret_cast<FnRecAcceptS>(dlsym(handle, "vosk_recognizer_accept_waveform_s"));
        rec_result = reinterpret_cast<FnRecResult>(dlsym(handle, "vosk_recognizer_result"));
        rec_partial = reinterpret_cast<FnRecPartial>(dlsym(handle, "vosk_recognizer_partial_result"));
        rec_reset = reinterpret_cast<FnRecReset>(dlsym(handle, "vosk_recognizer_reset"));
        rec_free = reinterpret_cast<FnRecFree>(dlsym(handle, "vosk_recognizer_free"));
        if (!model_new || !model_free || !rec_new || !rec_accept_s || !rec_result || !rec_partial || !rec_free) {
            LOGE("Missing required vosk symbols");
            dlclose(handle);
            handle = nullptr;
            return false;
        }
        if (set_log_level) set_log_level(-1);
        return true;
    }
};

VoskApi gApi;

} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_app_contouros_home_VoskBridge_nativeInit(JNIEnv*, jclass) {
    return gApi.ensureLoaded() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_app_contouros_home_VoskBridge_nativeCreateModel(JNIEnv* env, jclass, jstring pathStr) {
    if (!gApi.ensureLoaded() || pathStr == nullptr) return 0;
    const char* path = env->GetStringUTFChars(pathStr, nullptr);
    if (!path) return 0;
    void* model = gApi.model_new(path);
    env->ReleaseStringUTFChars(pathStr, path);
    return reinterpret_cast<jlong>(model);
}

JNIEXPORT void JNICALL
Java_app_contouros_home_VoskBridge_nativeFreeModel(JNIEnv*, jclass, jlong modelPtr) {
    if (modelPtr != 0 && gApi.model_free) {
        gApi.model_free(reinterpret_cast<void*>(modelPtr));
    }
}

JNIEXPORT jlong JNICALL
Java_app_contouros_home_VoskBridge_nativeCreateRecognizer(
        JNIEnv* env, jclass, jlong modelPtr, jfloat sampleRate, jstring grammarStr) {
    if (!gApi.ensureLoaded() || modelPtr == 0) return 0;
    void* model = reinterpret_cast<void*>(modelPtr);
    void* rec = nullptr;
    if (grammarStr != nullptr && gApi.rec_new_grm != nullptr) {
        const char* grm = env->GetStringUTFChars(grammarStr, nullptr);
        if (grm) {
            rec = gApi.rec_new_grm(model, sampleRate, grm);
            env->ReleaseStringUTFChars(grammarStr, grm);
        }
    }
    if (!rec) {
        rec = gApi.rec_new(model, sampleRate);
    }
    return reinterpret_cast<jlong>(rec);
}

JNIEXPORT jint JNICALL
Java_app_contouros_home_VoskBridge_nativeAcceptWaveform(
        JNIEnv* env, jclass, jlong recPtr, jshortArray pcm, jint length) {
    if (recPtr == 0 || pcm == nullptr || length <= 0 || !gApi.rec_accept_s) return 0;
    jshort* buf = env->GetShortArrayElements(pcm, nullptr);
    if (!buf) return 0;
    int res = gApi.rec_accept_s(reinterpret_cast<void*>(recPtr), buf, length);
    env->ReleaseShortArrayElements(pcm, buf, JNI_ABORT);
    return res;
}

JNIEXPORT jstring JNICALL
Java_app_contouros_home_VoskBridge_nativeResult(JNIEnv* env, jclass, jlong recPtr) {
    if (recPtr == 0 || !gApi.rec_result) return env->NewStringUTF("");
    const char* s = gApi.rec_result(reinterpret_cast<void*>(recPtr));
    return env->NewStringUTF(s ? s : "");
}

JNIEXPORT jstring JNICALL
Java_app_contouros_home_VoskBridge_nativePartialResult(JNIEnv* env, jclass, jlong recPtr) {
    if (recPtr == 0 || !gApi.rec_partial) return env->NewStringUTF("");
    const char* s = gApi.rec_partial(reinterpret_cast<void*>(recPtr));
    return env->NewStringUTF(s ? s : "");
}

JNIEXPORT void JNICALL
Java_app_contouros_home_VoskBridge_nativeReset(JNIEnv*, jclass, jlong recPtr) {
    if (recPtr != 0 && gApi.rec_reset) {
        gApi.rec_reset(reinterpret_cast<void*>(recPtr));
    }
}

JNIEXPORT void JNICALL
Java_app_contouros_home_VoskBridge_nativeFreeRecognizer(JNIEnv*, jclass, jlong recPtr) {
    if (recPtr != 0 && gApi.rec_free) {
        gApi.rec_free(reinterpret_cast<void*>(recPtr));
    }
}

} // extern "C"
