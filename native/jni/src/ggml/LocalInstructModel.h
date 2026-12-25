/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

#ifndef LATINIME_GGML_LOCAL_INSTRUCT_MODEL_H
#define LATINIME_GGML_LOCAL_INSTRUCT_MODEL_H

#include <string>

namespace latinime {

/**
 * One instruct model on the device, for the post-processing of a dictated text.
 *
 * The class is apart from the language model of the keyboard (LanguageModel.h):
 * it shares nothing with it but the engine (llama.cpp), it never touches the
 * context of the suggestions, and a failure here is a failure of the
 * post-processing only.
 *
 * THE PROMISES.
 *
 *  - Nothing here aborts the process: no assert of ggml is reachable with a
 *    file that the JVM guard (VoicePostProcessModelGuard, on top of
 *    GgufMetadataGuard) accepted, and every failure of the engine is an answer
 *    of the kind Error with a reason, never a thrown exception and never a
 *    null pointer dereference. The caller checks the file BEFORE calling in.
 *  - The deadline is kept: it is read before the model is loaded, after it is
 *    loaded, after every chunk of the prompt and after every generated token.
 *    A token of a model cannot be interrupted, so the deadline is kept within
 *    the time of one token.
 *  - One model at a time: the model and its context are kept in memory between
 *    two dictations (the load costs seconds) and are released after a few
 *    minutes without a dictation, so that the keyboard never holds the memory
 *    of a model in the background for good.
 *  - The generation is deterministic: the token with the greatest logit is
 *    taken, there is no sampling and no seed.
 *
 * Every method is thread safe: ONE call runs at a time, the others wait.
 */
class LocalInstructModel {
public:
    /** How a completion ended. */
    enum class Status {
        /** The model stopped by itself (an end token) or reached the limit of tokens. */
        Ok,
        /** The deadline came before the model was done: the text is NOT returned. */
        Deadline,
        /** The model could not be loaded, or the engine failed: [Reply.reason] says what. */
        Error,
    };

    /** The answer of a completion. */
    struct Reply {
        Status status = Status::Error;
        /** The text the model generated; empty unless the status is Ok. */
        std::string text;
        /** A short stable identifier of the failure; empty unless the status is Error. */
        std::string reason;
        /** The tokens of the prompt, for the logs. */
        int promptTokens = 0;
        /** The tokens the model generated, for the logs. */
        int generatedTokens = 0;
    };

    /**
     * Completes the prompt of an instruct model: the model answers the user
     * text as the system prompt tells it, and the answer is returned.
     *
     * The prompt is written in the format of a chat of the model: the format is
     * told from the special tokens the vocabulary of the model holds (ChatML,
     * the format of Zephyr, the format of Llama 2), and a model of no known
     * format gets the format of a plain instruction.
     *
     * @param modelPath the GGUF file of the model; its header must have been
     *        checked by the caller
     * @param systemPrompt the instruction the model follows
     * @param userText the text the user dictated
     * @param maxTokens the most tokens the model may generate, on top of the
     *        limit that follows from the length of the prompt
     * @param timeoutMs the deadline of the whole call, from the call on,
     *        including the load of the model; it is held between the least and
     *        the greatest deadline
     * @return the answer; the call throws nothing
     */
    static Reply complete(
        const std::string & modelPath,
        const std::string & systemPrompt,
        const std::string & userText,
        int maxTokens,
        int timeoutMs);

    /** Unloads the model, if one is loaded. */
    static void release();

    /** Whether a model is loaded right now. */
    static bool isLoaded();

    /** The path of the loaded model, or an empty string when there is none. */
    static std::string loadedPath();

    /** The milliseconds a model stays loaded after the last dictation. */
    static constexpr long long IDLE_MS = 3 * 60 * 1000;

    /** The context of the model, in tokens. */
    static constexpr int CONTEXT_TOKENS = 1024;

    /** The tokens of one chunk of the prompt: a chunk cannot be interrupted. */
    static constexpr int BATCH_TOKENS = 64;

    /** The most threads the generation runs on. */
    static constexpr int MAX_THREADS = 4;
};

} // namespace latinime

#endif // LATINIME_GGML_LOCAL_INSTRUCT_MODEL_H
