/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

#include "LocalInstructModel.h"

#include <algorithm>
#include <chrono>
#include <condition_variable>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <memory>
#include <mutex>
#include <thread>
#include <unordered_map>
#include <vector>

#include "llama.h"

#if defined(__ANDROID__)
#include <android/log.h>
#define LOCAL_INSTRUCT_LOG(...) __android_log_print(ANDROID_LOG_INFO, "LocalInstruct", __VA_ARGS__)
#define LOCAL_INSTRUCT_ERROR(...) __android_log_print(ANDROID_LOG_ERROR, "LocalInstruct", __VA_ARGS__)
#else
#define LOCAL_INSTRUCT_LOG(...) do { std::fprintf(stderr, __VA_ARGS__); std::fprintf(stderr, "\n"); } while (0)
#define LOCAL_INSTRUCT_ERROR(...) do { std::fprintf(stderr, __VA_ARGS__); std::fprintf(stderr, "\n"); } while (0)
#endif

namespace latinime {

namespace {

const int MIN_TIMEOUT_MS = 1000;
const int MAX_TIMEOUT_MS = 30000;

/** The least tokens a model may generate, whatever the length of the prompt. */
const int MIN_OUTPUT_TOKENS = 16;

/** The tokens a prompt must leave to the answer: a prompt that leaves less is refused. */
const int ROOM_FOR_ANSWER = MIN_OUTPUT_TOKENS + 1;

/**
 * The most bytes of a prompt the engine is asked to tokenize.
 *
 * The context holds [LocalInstructModel::CONTEXT_TOKENS] tokens, so a longer text
 * never fits: it is refused BEFORE the tokenizer reads it, whatever the tokenizer
 * does with a long text.
 */
const size_t MAX_PROMPT_BYTES = 32 * 1024;

using Clock = std::chrono::steady_clock;

/** The format of a chat the model was trained with. */
enum class ChatFormat {
    CHATML,
    ZEPHYR,
    LLAMA2,
    INSTRUCTION,
};

/** The special tokens of the vocabulary that tell the format and end a turn. */
struct Markers {
    int imStart = -1;      // <|im_start|>
    int imEnd = -1;        // <|im_end|>
    int system = -1;       // <|system|>
    int user = -1;         // <|user|>
    int assistant = -1;    // <|assistant|>
    int endTurn = -1;      // <|end|>
    int inst = -1;         // [INST]
    int instClose = -1;    // [/INST]
    int sysOpen = -1;      // <<SYS>>
    int sysClose = -1;     // <</SYS>>
    ChatFormat format = ChatFormat::INSTRUCTION;
};

/** A model and its context, kept between two dictations. */
struct Loaded {
    llama_model * model = nullptr;
    llama_context * context = nullptr;
    std::string path;
    llama_token bos = -1;
    llama_token eos = -1;
    bool addBos = false;
    Markers markers;
    /** Every token that ends the answer. */
    std::vector<llama_token> stop;
};

/**
 * The state of the process: the model that is loaded and the watch that
 * releases it after an idle time.
 *
 * The state is never destroyed: the watch waits on its condition variable for
 * the life of the process, and a destructor running under it at the end of the
 * process would be a race nobody needs.
 */
struct State {
    std::timed_mutex mutex;
    // The variable waits on the lock of a timed mutex: the variable of any lock
    // is the one that takes it.
    std::condition_variable_any idle;
    std::unique_ptr<Loaded> loaded;
    Clock::time_point lastUsed = Clock::now();
    bool watchStarted = false;
};

State & state() {
    static State * instance = new State();
    return *instance;
}

LocalInstructModel::Reply errorReply(const char * reason) {
    LocalInstructModel::Reply reply;
    reply.status = LocalInstructModel::Status::Error;
    reply.reason = reason;
    return reply;
}

LocalInstructModel::Reply deadlineReply() {
    LocalInstructModel::Reply reply;
    reply.status = LocalInstructModel::Status::Deadline;
    reply.reason = "deadline";
    return reply;
}

/** Frees the model and its context. The lock of the state is held. */
void unloadLocked() {
    State & s = state();
    if (!s.loaded) return;
    llama_free(s.loaded->context);
    llama_free_model(s.loaded->model);
    LOCAL_INSTRUCT_LOG("the instruct model is released");
    s.loaded.reset();
}

/**
 * The watch of the idle time: it releases the model after [LocalInstructModel::IDLE_MS]
 * without a dictation, and it waits for the next model ever after.
 */
void watchTheIdleTime() {
    State & s = state();
    std::unique_lock<std::timed_mutex> lock(s.mutex);
    const auto idleFor = std::chrono::milliseconds(LocalInstructModel::IDLE_MS);
    while (true) {
        if (!s.loaded) {
            s.idle.wait(lock);
            continue;
        }
        if (s.idle.wait_until(lock, s.lastUsed + idleFor) != std::cv_status::timeout) {
            // A dictation came, or the wait woke for nothing: the idle time is
            // told again by the last use.
            continue;
        }
        if (s.loaded && Clock::now() >= s.lastUsed + idleFor) {
            unloadLocked();
        }
    }
}

void startWatchLocked() {
    State & s = state();
    if (s.watchStarted) return;
    s.watchStarted = true;
    std::thread(watchTheIdleTime).detach();
}

void touchLocked() {
    State & s = state();
    s.lastUsed = Clock::now();
    s.idle.notify_all();
}

/** Finds the special tokens of the vocabulary and tells the format of the chat. */
void readMarkers(llama_model * model, Markers & markers) {
    std::unordered_map<std::string, int *> wanted = {
        {"<|im_start|>", &markers.imStart},
        {"<|im_end|>", &markers.imEnd},
        {"<|system|>", &markers.system},
        {"<|user|>", &markers.user},
        {"<|assistant|>", &markers.assistant},
        {"<|end|>", &markers.endTurn},
        {"[INST]", &markers.inst},
        {"[/INST]", &markers.instClose},
        {"<<SYS>>", &markers.sysOpen},
        {"<</SYS>>", &markers.sysClose},
    };
    const int nVocab = llama_n_vocab(model);
    for (int id = 0; id < nVocab; ++id) {
        const char * text = llama_token_get_text(model, id);
        if (text == nullptr) continue;
        const auto found = wanted.find(text);
        if (found != wanted.end() && *found->second < 0) {
            *found->second = id;
        }
    }
    // The format is told by the special tokens the vocabulary holds: a model
    // that was trained with a format has its tokens.
    if (markers.imStart >= 0 && markers.imEnd >= 0) {
        markers.format = ChatFormat::CHATML;
    } else if (markers.system >= 0 && markers.user >= 0 && markers.assistant >= 0) {
        markers.format = ChatFormat::ZEPHYR;
    } else if (markers.inst >= 0) {
        markers.format = ChatFormat::LLAMA2;
    } else {
        markers.format = ChatFormat::INSTRUCTION;
    }
}

/**
 * Loads the model of [path], unless it is loaded already.
 *
 * A failure is an answer of the kind Error; nothing is thrown.
 */
bool ensureLoadedLocked(const std::string & path, LocalInstructModel::Reply & reply) {
    State & s = state();
    if (s.loaded && s.loaded->path == path) return true;
    unloadLocked();

    llama_backend_init(false);
    llama_model_params modelParams = llama_model_default_params();
    modelParams.n_gpu_layers = 0;
    modelParams.use_mmap = true;
    modelParams.use_mlock = false;

    llama_model * model = llama_load_model_from_file(path.c_str(), modelParams);
    if (model == nullptr) {
        LOCAL_INSTRUCT_ERROR("the instruct model could not be loaded");
        reply = errorReply("model_load_failed");
        return false;
    }

    const int cores = static_cast<int>(std::thread::hardware_concurrency());
    const int threads = std::max(1, std::min(LocalInstructModel::MAX_THREADS, cores));
    llama_context_params contextParams = llama_context_default_params();
    contextParams.n_ctx = LocalInstructModel::CONTEXT_TOKENS;
    contextParams.n_batch = LocalInstructModel::BATCH_TOKENS;
    contextParams.n_threads = static_cast<uint32_t>(threads);
    contextParams.n_threads_batch = static_cast<uint32_t>(threads);
    contextParams.logits_all = false;

    llama_context * context = llama_new_context_with_model(model, contextParams);
    if (context == nullptr) {
        llama_free_model(model);
        LOCAL_INSTRUCT_ERROR("the context of the instruct model could not be created");
        reply = errorReply("context_failed");
        return false;
    }

    auto loaded = std::make_unique<Loaded>();
    loaded->model = model;
    loaded->context = context;
    loaded->path = path;
    loaded->bos = llama_token_bos(model);
    loaded->eos = llama_token_eos(model);
    // The tokenizer of a sentence piece model adds the beginning of a text
    // unless the file says it must not; the other tokenizers add nothing
    // unless the file says they must. A file that says nothing keeps the
    // custom of its tokenizer (-1).
    const int addBos = llama_add_bos_token(model);
    loaded->addBos = addBos == 1 || (addBos < 0 && llama_vocab_type(model) == LLAMA_VOCAB_TYPE_SPM);
    readMarkers(model, loaded->markers);
    const Markers & markers = loaded->markers;
    for (const int id : {loaded->eos, markers.imEnd, markers.endTurn, markers.inst,
                         markers.imStart, markers.system, markers.user, markers.assistant}) {
        if (id >= 0 && std::find(loaded->stop.begin(), loaded->stop.end(), id) == loaded->stop.end()) {
            loaded->stop.push_back(id);
        }
    }
    // The beginning of a text ends an answer as well, when the model does not
    // start with it: a model that emits it has left the answer.
    if (!loaded->addBos && loaded->bos >= 0 && loaded->bos != loaded->eos) {
        loaded->stop.push_back(loaded->bos);
    }
    LOCAL_INSTRUCT_LOG("the instruct model is loaded: %d tokens in the vocabulary, %d threads, format %d",
                       llama_n_vocab(model), threads, static_cast<int>(markers.format));
    s.loaded = std::move(loaded);
    startWatchLocked();
    return true;
}

/**
 * Tokenizes a piece of plain text and appends its tokens.
 *
 * The special tokens are NOT read from the text: they are appended by their id
 * by the caller, and a piece of the dictated text that happens to hold the
 * text of a special token stays the text of the user.
 */
bool tokenizePart(llama_model * model, const std::string & text, std::vector<llama_token> & out) {
    if (text.empty()) return true;
    const int length = static_cast<int>(text.size());
    int needed = llama_tokenize(model, text.data(), length, nullptr, 0, false, false);
    if (needed < 0) needed = -needed;
    if (needed == 0) return true;
    std::vector<llama_token> part(static_cast<size_t>(needed) + 1);
    const int count = llama_tokenize(model, text.data(), length, part.data(),
                                      static_cast<int>(part.size()), false, false);
    if (count <= 0) return false;
    out.insert(out.end(), part.begin(), part.begin() + count);
    return true;
}

/** Writes the prompt in the format of a chat of the model. */
bool buildPrompt(Loaded & loaded, const std::string & system, const std::string & user,
                 std::vector<llama_token> & out) {
    llama_model * model = loaded.model;
    const Markers & markers = loaded.markers;
    const auto add = [&out](int id) {
        if (id >= 0) out.push_back(static_cast<llama_token>(id));
    };
    const auto text = [&](const std::string & piece) {
        return tokenizePart(model, piece, out);
    };
    if (loaded.addBos) add(loaded.bos);
    switch (markers.format) {
        case ChatFormat::CHATML:
            // <|im_start|>system\n{system}<|im_end|>\n<|im_start|>user\n{user}<|im_end|>\n<|im_start|>assistant\n
            add(markers.imStart);
            if (!text("system\n" + system)) return false;
            add(markers.imEnd);
            if (!text("\n")) return false;
            add(markers.imStart);
            if (!text("user\n" + user)) return false;
            add(markers.imEnd);
            if (!text("\n")) return false;
            add(markers.imStart);
            return text("assistant\n");
        case ChatFormat::ZEPHYR:
            // <|system|>\n{system}</s><|user|>\n{user}</s><|assistant|>\n
            add(markers.system);
            if (!text("\n" + system)) return false;
            add(loaded.eos);
            add(markers.user);
            if (!text("\n" + user)) return false;
            add(loaded.eos);
            add(markers.assistant);
            return text("\n");
        case ChatFormat::LLAMA2:
            // [INST] <<SYS>>\n{system}\n<</SYS>>\n\n{user} [/INST]
            add(markers.inst);
            if (!system.empty() && markers.sysOpen >= 0 && markers.sysClose >= 0) {
                add(markers.sysOpen);
                if (!text("\n" + system)) return false;
                add(markers.sysClose);
                if (!text("\n\n" + user)) return false;
            } else if (!system.empty()) {
                // The model has no tokens of a system message: the instruction
                // travels inside the message of the user.
                if (!text(" " + system + "\n\n" + user)) return false;
            } else if (!text(" " + user)) {
                return false;
            }
            if (markers.instClose >= 0) {
                add(markers.instClose);
                return true;
            }
            return text(" [/INST]");
        case ChatFormat::INSTRUCTION:
            break;
    }
    // A model without the tokens of a chat is asked in the plain form of an
    // instruction.
    return text(system + "\n\n" + user + "\n\n### Response:\n");
}

/** The text of one token, as it is typed; the special tokens have none. */
std::string pieceOf(llama_model * model, llama_token token) {
    char buffer[512];
    const int length = llama_token_to_piece(model, token, buffer, sizeof(buffer));
    if (length > 0) return std::string(buffer, static_cast<size_t>(length));
    if (length < 0) {
        std::string larger(static_cast<size_t>(-length), '\0');
        const int written = llama_token_to_piece(model, token, &larger[0], -length);
        if (written > 0) {
            larger.resize(static_cast<size_t>(written));
            return larger;
        }
    }
    return "";
}

bool isStop(const Loaded & loaded, llama_token token) {
    return std::find(loaded.stop.begin(), loaded.stop.end(), token) != loaded.stop.end();
}

} // namespace

LocalInstructModel::Reply LocalInstructModel::complete(
        const std::string & modelPath,
        const std::string & systemPrompt,
        const std::string & userText,
        int maxTokens,
        int timeoutMs) {
    Reply reply;
    const Clock::time_point started = Clock::now();
    const Clock::time_point deadline =
            started + std::chrono::milliseconds(std::max(MIN_TIMEOUT_MS, std::min(MAX_TIMEOUT_MS, timeoutMs)));
    State & s = state();

    // A text that cannot fit the context is refused before anything is loaded
    // or tokenized: the caller keeps the text as it was dictated.
    if (systemPrompt.size() + userText.size() > MAX_PROMPT_BYTES) {
        return errorReply("text_too_long");
    }

    // Another dictation may be running: the wait for it is bounded by the deadline.
    std::unique_lock<std::timed_mutex> lock(s.mutex, std::defer_lock);
    if (!lock.try_lock_until(deadline)) {
        return deadlineReply();
    }

    try {
        if (!ensureLoadedLocked(modelPath, reply)) {
            return reply;
        }
        touchLocked();
        Loaded & loaded = *s.loaded;

        if (Clock::now() >= deadline) {
            return deadlineReply();
        }

        std::vector<llama_token> prompt;
        if (!buildPrompt(loaded, systemPrompt, userText, prompt)) {
            // The memory of the tokenizer is not trusted after a failure: the
            // model is released and the next dictation loads it again.
            unloadLocked();
            return errorReply("prompt_failed");
        }
        const int promptSize = static_cast<int>(prompt.size());
        reply.promptTokens = promptSize;
        LOCAL_INSTRUCT_LOG("the prompt is built: %d tokens", promptSize);
        const int contextSize = static_cast<int>(llama_n_ctx(loaded.context));
        if (promptSize <= 0 || promptSize > contextSize - ROOM_FOR_ANSWER) {
            // The dictated text does not fit: it is not cut, the caller keeps it.
            return errorReply("text_too_long");
        }
        // The answer may be about twice the text and a little more, never more
        // than the caller allows and never past the context.
        const int wanted = std::max(MIN_OUTPUT_TOKENS, promptSize * 2 + 32);
        const int limit = std::min(std::min(std::max(MIN_OUTPUT_TOKENS, maxTokens), wanted),
                                   contextSize - 1 - promptSize);

        // The dictation before is forgotten: its tokens would be attended to.
        llama_kv_cache_clear(loaded.context);

        // The engine computes the logits of the LAST token of a batch only
        // (`logits_all` is off): they are the one row of the context, at the
        // index 0, whatever the size of the batch was.
        int nPast = 0;
        for (int done = 0; done < promptSize; done += BATCH_TOKENS) {
            const int chunk = std::min(BATCH_TOKENS, promptSize - done);
            llama_batch batch = llama_batch_get_one(prompt.data() + done, chunk, nPast, 0);
            if (llama_decode(loaded.context, batch) != 0) {
                unloadLocked();
                return errorReply("decode_failed");
            }
            nPast += chunk;
            if (Clock::now() >= deadline) {
                return deadlineReply();
            }
        }

        const int nVocab = llama_n_vocab(loaded.model);
        std::string text;
        bool first = true;
        LOCAL_INSTRUCT_LOG("the prompt is read: %d tokens in the cache, the answer may hold %d tokens", nPast, limit);
        for (int i = 0; i < limit; ++i) {
            if (Clock::now() >= deadline) {
                return deadlineReply();
            }
            const float * logits = llama_get_logits_ith(loaded.context, 0);
            if (logits == nullptr) {
                unloadLocked();
                return errorReply("decode_failed");
            }
            // Deterministic: the token with the greatest logit, the first one at a tie.
            int best = 0;
            for (int v = 1; v < nVocab; ++v) {
                if (logits[v] > logits[best]) best = v;
            }
            const llama_token token = static_cast<llama_token>(best);
            if (isStop(loaded, token)) break;
            std::string piece = pieceOf(loaded.model, token);
            if (first && !piece.empty()) {
                // A sentence piece model starts the answer with the space of a
                // word: the answer is a text of its own.
                if (piece[0] == ' ') piece.erase(0, 1);
                first = false;
            }
            text += piece;
            ++reply.generatedTokens;
            if (i + 1 >= limit || nPast + 1 >= contextSize) break;
            llama_token next = token;
            llama_batch batch = llama_batch_get_one(&next, 1, nPast, 0);
            if (llama_decode(loaded.context, batch) != 0) {
                unloadLocked();
                return errorReply("decode_failed");
            }
            ++nPast;
        }

        reply.status = Status::Ok;
        reply.text = text;
        LOCAL_INSTRUCT_LOG("the instruct model answered: %d tokens of prompt, %d generated, %lld ms",
                           promptSize, reply.generatedTokens,
                           static_cast<long long>(std::chrono::duration_cast<std::chrono::milliseconds>(
                                   Clock::now() - started).count()));
        return reply;
    } catch (const std::exception & e) {
        // The memory of the model, or of the engine, is not trusted after a throw:
        // the model is released and the next dictation loads it again.
        LOCAL_INSTRUCT_ERROR("the instruct model failed: %s", e.what());
    } catch (...) {
        LOCAL_INSTRUCT_ERROR("the instruct model failed: an unknown error");
    }
    unloadLocked();
    return errorReply("engine_failed");
}

void LocalInstructModel::release() {
    State & s = state();
    std::lock_guard<std::timed_mutex> lock(s.mutex);
    unloadLocked();
}

bool LocalInstructModel::isLoaded() {
    State & s = state();
    std::lock_guard<std::timed_mutex> lock(s.mutex);
    return s.loaded != nullptr;
}

std::string LocalInstructModel::loadedPath() {
    State & s = state();
    std::lock_guard<std::timed_mutex> lock(s.mutex);
    return s.loaded ? s.loaded->path : std::string();
}

} // namespace latinime
