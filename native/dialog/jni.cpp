#include "dialog.h"

#include <jni.h>
#include <memory>
#include <unistd.h>

extern "C" JNIEXPORT jint JNICALL
Java_app_contouros_home_DialogService_generate(JNIEnv *env, jclass, jint model_fd,
                                                jbyteArray bytes, jint output_fd) {
    if (!bytes) return DIALOG_INPUT_TOO_LONG;
    const auto length = env->GetArrayLength(bytes);
    if (length <= 0 || length > 16384) return DIALOG_INPUT_TOO_LONG;
    const int fd = dup(model_fd);
    if (fd < 0) return DIALOG_MODEL_ERROR;
    std::unique_ptr<FILE, decltype(&fclose)> model(fdopen(fd, "rb"), fclose);
    if (!model) {
        close(fd);
        return DIALOG_MODEL_ERROR;
    }
    try {
        std::string prompt(length, '\0');
        env->GetByteArrayRegion(bytes, 0, length, reinterpret_cast<jbyte *>(&prompt[0]));
        if (env->ExceptionCheck()) return DIALOG_IO_ERROR;
        DialogMetrics metrics;
        auto result = generate_reply(model.get(), prompt, output_fd, 128, metrics);
        if (result == DIALOG_OK && metrics.capped && write(output_fd, "…", 3) != 3)
            return DIALOG_IO_ERROR;
        return result;
    } catch (...) {
        return DIALOG_MODEL_ERROR;
    }
}
