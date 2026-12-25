/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

#define LOG_TAG "LatinIME: jni: LocalInstructNative"

#include "org_futo_inputmethod_latin_engine_voicepostprocess_LocalInstructNative.h"

#include <new>
#include <string>

#include "defines.h"
#include "ggml/LocalInstructModel.h"
#include "jni_common.h"
#include "jni_utils.h"

namespace latinime {

// The reply of a native method is a pair of strings: the status and the text or
// the reason. A status is never an exception and never a null: the JVM side reads
// the pair and decides.
#define STATUS_OK "ok"
#define STATUS_DEADLINE "deadline"
#define STATUS_ERROR "error"
#define STATUS_EXCEPTION "exception"

/**
 * The pair of the reply, or null when the pair itself could not be made (the
 * heap of the JVM is full): the JVM side treats a null as a failure.
 */
static jobjectArray replyOf(JNIEnv *env, const char *status, const std::string & value) {
    jclass stringClass = env->FindClass("java/lang/String");
    if (stringClass == nullptr) {
        env->ExceptionClear();
        return nullptr;
    }
    jobjectArray reply = env->NewObjectArray(2, stringClass, nullptr);
    if (reply == nullptr) {
        env->ExceptionClear();
        env->DeleteLocalRef(stringClass);
        return nullptr;
    }
    jstring statusString = string2jstring(env, status);
    jstring valueString = string2jstring(env, value.c_str());
    if (statusString == nullptr || valueString == nullptr) {
        env->ExceptionClear();
        env->DeleteLocalRef(reply);
        env->DeleteLocalRef(stringClass);
        return nullptr;
    }
    env->SetObjectArrayElement(reply, 0, statusString);
    env->SetObjectArrayElement(reply, 1, valueString);
    env->DeleteLocalRef(statusString);
    env->DeleteLocalRef(valueString);
    env->DeleteLocalRef(stringClass);
    return reply;
}

// (Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;II)[Ljava/lang/String;
static jobjectArray LocalInstructNative_generateNative(
        JNIEnv *env, jclass clazz,
        jstring modelPath, jstring systemPrompt, jstring userText,
        jint maxTokens, jint timeoutMs) {
    (void) clazz;

    if (modelPath == nullptr || systemPrompt == nullptr || userText == nullptr) {
        AKLOGE("LocalInstructNative: an argument is null, nothing is generated");
        return replyOf(env, STATUS_ERROR, "argument_null");
    }

    try {
        const LocalInstructModel::Reply reply = LocalInstructModel::complete(
                jstring2string(env, modelPath),
                jstring2string(env, systemPrompt),
                jstring2string(env, userText),
                static_cast<int>(maxTokens),
                static_cast<int>(timeoutMs));
        switch (reply.status) {
            case LocalInstructModel::Status::Ok:
                return replyOf(env, STATUS_OK, reply.text);
            case LocalInstructModel::Status::Deadline:
                AKLOGI("LocalInstructNative: the deadline came, prompt %d tokens, %d generated",
                       reply.promptTokens, reply.generatedTokens);
                return replyOf(env, STATUS_DEADLINE, reply.reason);
            case LocalInstructModel::Status::Error:
                AKLOGE("LocalInstructNative: the model did not answer (%s)", reply.reason.c_str());
                return replyOf(env, STATUS_ERROR, reply.reason);
        }
    } catch (const std::bad_alloc &) {
        AKLOGE("LocalInstructNative: out of memory, nothing is generated");
    } catch (const std::exception & e) {
        AKLOGE("LocalInstructNative: the native code failed (%s)", e.what());
    } catch (...) {
        AKLOGE("LocalInstructNative: the native code failed (an unknown error)");
    }
    // Nothing crosses the JNI boundary as an exception of C++: the dictated
    // text is the caller's to keep.
    LocalInstructModel::release();
    return replyOf(env, STATUS_EXCEPTION, "native_exception");
}

// ()V
static void LocalInstructNative_releaseNative(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;

    try {
        LocalInstructModel::release();
    } catch (...) {
        AKLOGE("LocalInstructNative: the release of the model failed");
    }
}

// ()Z
static jboolean LocalInstructNative_isLoadedNative(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;

    try {
        return LocalInstructModel::isLoaded() ? JNI_TRUE : JNI_FALSE;
    } catch (...) {
        return JNI_FALSE;
    }
}

static const JNINativeMethod sMethods[] = {
        {
                const_cast<char *>("generateNative"),
                const_cast<char *>("(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;II)[Ljava/lang/String;"),
                reinterpret_cast<void *>(LocalInstructNative_generateNative)
        },
        {
                const_cast<char *>("releaseNative"),
                const_cast<char *>("()V"),
                reinterpret_cast<void *>(LocalInstructNative_releaseNative)
        },
        {
                const_cast<char *>("isLoadedNative"),
                const_cast<char *>("()Z"),
                reinterpret_cast<void *>(LocalInstructNative_isLoadedNative)
        }
};

int register_LocalInstructNative(JNIEnv *env) {
    // The backend of the engine is initialized by the registration of the
    // language model of the keyboard (register_LanguageModel); nothing is done
    // here: this module owns no state until the first dictation asks for it.
    const char *const kClassPathName =
            "org/futo/inputmethod/latin/engine/voicepostprocess/LocalInstructNativeJni";
    return registerNativeMethods(env, kClassPathName, sMethods, NELEMS(sMethods));
}

} // namespace latinime
