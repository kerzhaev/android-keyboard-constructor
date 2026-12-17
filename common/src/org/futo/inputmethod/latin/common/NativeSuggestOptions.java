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

package org.futo.inputmethod.latin.common;

public class NativeSuggestOptions {
    // Need to update suggest_options.h when you add, remove or reorder options.
    // The indices are public: the test of the contract with the native code reads them and
    // compares them with the ones of suggest_options.h.
    public static final int IS_GESTURE = 0;
    public static final int USE_FULL_EDIT_DISTANCE = 1;
    public static final int BLOCK_OFFENSIVE_WORDS = 2;
    public static final int SPACE_AWARE_GESTURE_ENABLED = 3;
    public static final int WEIGHT_FOR_LOCALE_IN_THOUSANDS = 4;
    // The policy options live in their own region of the vector, after the options above.
    // suggest_options.h addresses them relatively to POLICY_OPTIONS, so the absolute indices
    // are the ones written here.
    public static final int POLICY_OPTIONS = 5;
    public static final int POLICY_AUTOCORRECT_THRESHOLD_MILLI = 5;
    public static final int POLICY_RELATIVE_RATIO_MILLI = 6;
    public static final int POLICY_MIN_CONTEXT_LEN = 7;
    public static final int POLICY_PERSONAL_WEIGHT_MILLI = 8;
    public static final int POLICY_ENABLE_LOCAL_LM = 9;
    public static final int OPTIONS_SIZE = 10;

    private final int[] mOptions;

    public NativeSuggestOptions() {
        mOptions = new int[OPTIONS_SIZE];
    }

    public void setIsGesture(final boolean value) {
        setBooleanOption(IS_GESTURE, value);
    }

    public void setUseFullEditDistance(final boolean value) {
        setBooleanOption(USE_FULL_EDIT_DISTANCE, value);
    }

    public void setBlockOffensiveWords(final boolean value) {
        setBooleanOption(BLOCK_OFFENSIVE_WORDS, value);
    }

    public void setWeightForLocale(final float value) {
        // We're passing this option as a fixed point value, in thousands. This is decoded in
        // native code by SuggestOptions#weightForLocale().
        setIntegerOption(WEIGHT_FOR_LOCALE_IN_THOUSANDS, (int) (value * 1000));
    }

    /**
     * The confidence threshold of the autocorrection. The value is passed as a fixed point
     * value, in thousandths.
     */
    public void setPolicyAutocorrectThreshold(final float value) {
        setIntegerOption(POLICY_AUTOCORRECT_THRESHOLD_MILLI, (int) (value * 1000));
    }

    /**
     * The relative ratio of the policy. The value is passed as a fixed point value, in
     * thousandths.
     */
    public void setPolicyRelativeRatio(final float value) {
        setIntegerOption(POLICY_RELATIVE_RATIO_MILLI, (int) (value * 1000));
    }

    /** The minimum length of the context the language model uses. */
    public void setPolicyMinContextLen(final int value) {
        setIntegerOption(POLICY_MIN_CONTEXT_LEN, value);
    }

    /**
     * The weight of the personal statistics. The value is passed as a fixed point value, in
     * thousandths.
     */
    public void setPolicyPersonalWeight(final float value) {
        setIntegerOption(POLICY_PERSONAL_WEIGHT_MILLI, (int) (value * 1000));
    }

    /** Whether the local language model contributes to the suggestions. */
    public void setPolicyEnableLocalLm(final boolean value) {
        setBooleanOption(POLICY_ENABLE_LOCAL_LM, value);
    }

    public int[] getOptions() {
        return mOptions;
    }

    private void setBooleanOption(final int key, final boolean value) {
        mOptions[key] = value ? 1 : 0;
    }

    private void setIntegerOption(final int key, final int value) {
        mOptions[key] = value;
    }
}
