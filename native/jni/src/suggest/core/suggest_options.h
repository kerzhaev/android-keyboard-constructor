/*
 * Copyright (C) 2013 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

#ifndef LATINIME_SUGGEST_OPTIONS_H
#define LATINIME_SUGGEST_OPTIONS_H

#include "defines.h"

namespace latinime {

class SuggestOptions{
 public:
    SuggestOptions(const int *const options, const int length)
            : mOptions(options), mLength(length) {}

    AK_FORCE_INLINE bool isGesture() const {
        return getBoolOption(IS_GESTURE);
    }

    AK_FORCE_INLINE bool useFullEditDistance() const {
        return getBoolOption(USE_FULL_EDIT_DISTANCE);
    }

    AK_FORCE_INLINE bool blockOffensiveWords() const {
        return getBoolOption(BLOCK_OFFENSIVE_WORDS);
    }

    AK_FORCE_INLINE bool enableSpaceAwareGesture() const {
        return getBoolOption(SPACE_AWARE_GESTURE_ENABLED);
    }

    AK_FORCE_INLINE float weightForLocale() const {
        // The weight is in thousands and we want the real value, so we divide by 1000.
        // NativeSuggestOptions#setWeightForLocale does the opposite processing in Java.
        return static_cast<float>(getIntOption(WEIGHT_FOR_LOCALE_IN_THOUSANDS)) / 1000.0f;
    }

    AK_FORCE_INLINE bool getAdditionalFeaturesBoolOption(const int key) const {
        return getBoolOption(key + ADDITIONAL_FEATURES_OPTIONS);
    }

    // The policy options. The values of the floating point ones are in thousandths, the Java
    // side multiplies them by 1000 before it puts them into the option vector.
    AK_FORCE_INLINE float policyAutocorrectThreshold() const {
        // The threshold is in thousands and we want the real value, so we divide by 1000.
        // NativeSuggestOptions#setPolicyAutocorrectThreshold does the opposite in Java.
        return static_cast<float>(
                getIntOption(POLICY_AUTOCORRECT_THRESHOLD_MILLI + ADDITIONAL_FEATURES_OPTIONS))
                / 1000.0f;
    }

    AK_FORCE_INLINE float policyRelativeRatio() const {
        // The ratio is in thousands and we want the real value, so we divide by 1000.
        // NativeSuggestOptions#setPolicyRelativeRatio does the opposite in Java.
        return static_cast<float>(
                getIntOption(POLICY_RELATIVE_RATIO_MILLI + ADDITIONAL_FEATURES_OPTIONS))
                / 1000.0f;
    }

    AK_FORCE_INLINE int policyMinContextLen() const {
        return getIntOption(POLICY_MIN_CONTEXT_LEN + ADDITIONAL_FEATURES_OPTIONS);
    }

    AK_FORCE_INLINE float policyPersonalWeight() const {
        // The weight is in thousands and we want the real value, so we divide by 1000.
        // NativeSuggestOptions#setPolicyPersonalWeight does the opposite in Java.
        return static_cast<float>(
                getIntOption(POLICY_PERSONAL_WEIGHT_MILLI + ADDITIONAL_FEATURES_OPTIONS))
                / 1000.0f;
    }

    AK_FORCE_INLINE bool policyEnableLocalLm() const {
        return getBoolOption(POLICY_ENABLE_LOCAL_LM + ADDITIONAL_FEATURES_OPTIONS);
    }

 private:
    DISALLOW_IMPLICIT_CONSTRUCTORS(SuggestOptions);

    // Need to update org.futo.inputmethod.latin.NativeSuggestOptions when you add, remove or
    // reorder options.
    static const int IS_GESTURE = 0;
    static const int USE_FULL_EDIT_DISTANCE = 1;
    static const int BLOCK_OFFENSIVE_WORDS = 2;
    static const int SPACE_AWARE_GESTURE_ENABLED = 3;
    static const int WEIGHT_FOR_LOCALE_IN_THOUSANDS = 4;
    // Additional features options are stored after the other options and used as setting values of
    // experimental features.
    static const int ADDITIONAL_FEATURES_OPTIONS = 5;
    // The policy options live in the additional features region, so they are relative to
    // ADDITIONAL_FEATURES_OPTIONS. getAdditionalFeaturesBoolOption() reads the same region and
    // must not be used with the keys of the policy options.
    static const int POLICY_AUTOCORRECT_THRESHOLD_MILLI = 0;
    static const int POLICY_RELATIVE_RATIO_MILLI = 1;
    static const int POLICY_MIN_CONTEXT_LEN = 2;
    static const int POLICY_PERSONAL_WEIGHT_MILLI = 3;
    static const int POLICY_ENABLE_LOCAL_LM = 4;

    const int *const mOptions;
    const int mLength;

    AK_FORCE_INLINE bool isValidKey(const int key) const {
        return 0 <= key && key < mLength;
    }

    AK_FORCE_INLINE bool getBoolOption(const int key) const {
        if (isValidKey(key)) {
            return mOptions[key] != 0;
        }
        return false;
    }

    AK_FORCE_INLINE int getIntOption(const int key) const {
        if (isValidKey(key)) {
            return mOptions[key];
        }
        return 0;
    }
};
} // namespace latinime
#endif // LATINIME_SUGGEST_OPTIONS_H
