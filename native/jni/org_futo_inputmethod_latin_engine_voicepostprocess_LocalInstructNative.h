/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

#ifndef LATINIME_ORG_FUTO_INPUTMETHOD_LATIN_ENGINE_VOICEPOSTPROCESS_LOCALINSTRUCTNATIVE_H
#define LATINIME_ORG_FUTO_INPUTMETHOD_LATIN_ENGINE_VOICEPOSTPROCESS_LOCALINSTRUCTNATIVE_H

#include "jni.h"

namespace latinime {
    int register_LocalInstructNative(JNIEnv *env);
} // namespace latinime

#endif // LATINIME_ORG_FUTO_INPUTMETHOD_LATIN_ENGINE_VOICEPOSTPROCESS_LOCALINSTRUCTNATIVE_H
