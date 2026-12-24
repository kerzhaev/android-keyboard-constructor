#include <sstream>
#include "ModelMeta.h"
#include "ggml.h"
#include "../defines.h"

// The largest tokenizer model the loader accepts. A SentencePiece model is far below this
// bound; a count above it comes from a corrupt header (ggml hands the count out as an int).
static const int MAX_TOKENIZER_DATA_BYTES = 64 * 1024 * 1024;

// The name of a type of the GGUF format, or a placeholder when the type is out of the range
// of the format: the table of ggml holds GGUF_TYPE_COUNT names and nothing else.
static const char *ggufSafeTypeName(enum gguf_type type) {
    if (static_cast<unsigned>(type) >= GGUF_TYPE_COUNT) {
        return "unknown";
    }
    return gguf_type_name(type);
}

// Every refusal of loadModelMetadata ends here: the context of the file is released before
// the metadata is returned, so that a refused load leaks nothing.
static struct ModelMetadata loadRefused(struct gguf_context *ctx_gguf, struct ModelMetadata result) {
    result.error = true;
    gguf_free(ctx_gguf);
    return result;
}

// The getters of ggml abort the whole process (GGML_ASSERT, SIGABRT) when the type of the key
// is not the one they expect. A key of another type is therefore logged and NEVER read: the
// destination keeps its value. A required key that is missing or of a wrong type refuses the
// load (see the check that follows the keys).
#define GGUF_GET_KEY(ctx, dst, func, type, req, key) \
do { \
    const std::string skey(key); \
    const int kid = gguf_find_key(ctx, skey.c_str()); \
    if (kid >= 0) { \
        enum gguf_type ktype = gguf_get_kv_type(ctx, kid); \
        if (ktype == (type)) { \
            (dst) = func(ctx, kid); \
        } else { \
            AKLOGE("key %s has wrong type: %s, expected %s (the key is skipped)", \
                   skey.c_str(), ggufSafeTypeName(ktype), ggufSafeTypeName(type)); \
            if (req) { \
                result.error = true; \
            } \
        } \
    } else if (req) { \
        AKLOGE("key not found in model: %s", skey.c_str()); \
        result.error = true; \
    } \
} while (0)

// Reads a key that holds a small count. The writers of GGUF do not agree on the type of such a
// key: third-party converters write keyboardlm.finetuning_count as INT32, UINT64 or INT64
// instead of UINT32. Every integer type is read with its own getter; a value that does not fit
// into an uint32_t, and a key of any other type, are logged and give 0. Nothing here aborts.
static uint32_t readOptionalU32(struct gguf_context *ctx_gguf, const char *key, uint32_t defaultValue) {
    const int kid = gguf_find_key(ctx_gguf, key);
    if (kid < 0) {
        return defaultValue;
    }

    const enum gguf_type ktype = gguf_get_kv_type(ctx_gguf, kid);
    switch (ktype) {
        case GGUF_TYPE_UINT32:
            return gguf_get_val_u32(ctx_gguf, kid);
        case GGUF_TYPE_INT32: {
            const int32_t value = gguf_get_val_i32(ctx_gguf, kid);
            if (value < 0) {
                AKLOGE("key %s is negative (%d), using 0 instead", key, value);
                return 0;
            }
            return (uint32_t) value;
        }
        case GGUF_TYPE_UINT64: {
            const uint64_t value = gguf_get_val_u64(ctx_gguf, kid);
            if (value > UINT32_MAX) {
                AKLOGE("key %s is too big for a 32 bit count (%llu), using 0 instead", key, (unsigned long long) value);
                return 0;
            }
            return (uint32_t) value;
        }
        case GGUF_TYPE_INT64: {
            const int64_t value = gguf_get_val_i64(ctx_gguf, kid);
            if (value < 0 || value > (int64_t) UINT32_MAX) {
                AKLOGE("key %s is out of the range of a 32 bit count (%lld), using 0 instead", key, (long long) value);
                return 0;
            }
            return (uint32_t) value;
        }
        default:
            AKLOGE("key %s has wrong type: %s, expected one of u32, i32, u64, i64 (the key is skipped)",
                   key, ggufSafeTypeName(ktype));
            return 0;
    }
}

struct ModelMetadata loadModelMetadata(const std::string &modelPath) {
    struct ModelMetadata result;
    // The flag is set before anything is read: the checks below look at it, and the struct
    // leaves it undetermined until a load says otherwise.
    result.error = false;

    struct gguf_init_params params = {
            /*.no_alloc = */ true,
            /*.ctx      = */ nullptr,
    };

    struct gguf_context *ctx_gguf = gguf_init_from_file(modelPath.c_str(), params);
    if(ctx_gguf == NULL) {
        result.error = true;
        return result;
    }

    std::string languages;
    std::string features;
    std::string ext_tokenizer_type;

    GGUF_GET_KEY(ctx_gguf, result.name, gguf_get_val_str, GGUF_TYPE_STRING, false, "general.name");
    GGUF_GET_KEY(ctx_gguf, result.author, gguf_get_val_str, GGUF_TYPE_STRING, false, "general.author");
    GGUF_GET_KEY(ctx_gguf, result.description, gguf_get_val_str, GGUF_TYPE_STRING, false, "general.description");
    GGUF_GET_KEY(ctx_gguf, result.license, gguf_get_val_str, GGUF_TYPE_STRING, false, "general.license");
    GGUF_GET_KEY(ctx_gguf, result.url, gguf_get_val_str, GGUF_TYPE_STRING, false, "general.url");


    GGUF_GET_KEY(ctx_gguf, languages, gguf_get_val_str, GGUF_TYPE_STRING, false, META_KEY_LANGUAGES_STR);
    result.finetuning_count = readOptionalU32(ctx_gguf, META_KEY_FINETUNING_COUNT_U32, 0);
    GGUF_GET_KEY(ctx_gguf, result.history, gguf_get_val_str, GGUF_TYPE_STRING, false, META_KEY_HISTORY_STR);
    GGUF_GET_KEY(ctx_gguf, features, gguf_get_val_str, GGUF_TYPE_STRING, false, META_KEY_FEATURES_STR);
    GGUF_GET_KEY(ctx_gguf, ext_tokenizer_type, gguf_get_val_str, GGUF_TYPE_STRING, false, META_KEY_TOKENIZER_TYPE_STR);

    if(result.error) {
        return loadRefused(ctx_gguf, result);
    }

    // Get tokenizer data
    const int kid = gguf_find_key(ctx_gguf, META_KEY_TOKENIZER_DATA_ARR);
    if (kid >= 0) {
        const enum gguf_type ktype = gguf_get_kv_type(ctx_gguf, kid);
        if (ktype != GGUF_TYPE_ARRAY) {
            AKLOGE("key %s has wrong type: %s, expected arr", META_KEY_TOKENIZER_DATA_ARR,
                   ggufSafeTypeName(ktype));
            return loadRefused(ctx_gguf, result);
        }

        // The two getters below assert that the value is an array, so they come after the
        // check of the type only. The type of the ELEMENTS is checked as well: third-party
        // converters store the tokenizer as an array of a wider type (an array of int32 was
        // seen in the field), and read as bytes it is not a SentencePiece model but garbage.
        const enum gguf_type arr_type = gguf_get_arr_type(ctx_gguf, kid);
        if (arr_type != GGUF_TYPE_UINT8 && arr_type != GGUF_TYPE_INT8) {
            AKLOGE("key %s is an array of %s, expected an array of u8 or i8", META_KEY_TOKENIZER_DATA_ARR,
                   ggufSafeTypeName(arr_type));
            return loadRefused(ctx_gguf, result);
        }

        const char *data = (const char*)gguf_get_arr_data(ctx_gguf, kid);
        const int len = gguf_get_arr_n(ctx_gguf, kid);

        if (data == NULL || len <= 0 || len > MAX_TOKENIZER_DATA_BYTES) {
            AKLOGE("key %s holds %d bytes of tokenizer data, expected between 1 and %d",
                   META_KEY_TOKENIZER_DATA_ARR, len, MAX_TOKENIZER_DATA_BYTES);
            return loadRefused(ctx_gguf, result);
        }

        // sentencepiece library wants string_view, so we'll just store it as string. The copy
        // is the one allocation whose size comes from the file: its failure is a refusal and
        // not an uncaught exception.
        try {
            result.ext_tokenizer_data = std::string(data, len);
        } catch (const std::exception &e) {
            AKLOGE("key %s could not be copied: %s", META_KEY_TOKENIZER_DATA_ARR, e.what());
            return loadRefused(ctx_gguf, result);
        }
    } else {
        AKLOGE("key not found in model: %s", META_KEY_TOKENIZER_DATA_ARR);
    }

    gguf_free(ctx_gguf);


    std::istringstream languages_iss(languages);
    std::string temp;
    while (languages_iss >> temp) {
        result.languages.insert(temp);
    }

    std::istringstream features_iss(features);
    while (features_iss >> temp) {
        result.features.insert(temp);
    }

    if(ext_tokenizer_type.empty()) {
        result.ext_tokenizer_type = ExternalTokenizerType::None;
    } else if(ext_tokenizer_type == META_TOKENIZER_SENTENCEPIECE) {
        result.ext_tokenizer_type = ExternalTokenizerType::SentencePiece;
    } else {
        result.ext_tokenizer_type = ExternalTokenizerType::Unknown;
    }

    result.error = false;
    return result;
}

int writeModelMetadata(gguf_context *fctx, const ModelMetadata &metadata) {
    gguf_set_val_str(fctx, "general.name", metadata.name.c_str());
    gguf_set_val_str(fctx, "general.author", metadata.author.c_str());
    gguf_set_val_str(fctx, "general.description", metadata.description.c_str());
    gguf_set_val_str(fctx, "general.license", metadata.license.c_str());
    gguf_set_val_str(fctx, "general.url", metadata.url.c_str());

    size_t idx = 0;
    std::string languages_combined;
    std::string features_combined;

    idx = 0;
    for (const auto& elem : metadata.languages) {
        if(idx != 0) languages_combined.append(" ");
        languages_combined.append(elem);
        ++idx;
    }

    idx = 0;
    for (const auto& elem : metadata.features) {
        if(idx != 0) features_combined.append(" ");
        features_combined.append(elem);
        ++idx;
    }

    gguf_set_val_str(fctx, META_KEY_LANGUAGES_STR, languages_combined.c_str());
    gguf_set_val_u32(fctx, META_KEY_FINETUNING_COUNT_U32, metadata.finetuning_count);
    gguf_set_val_str(fctx, META_KEY_HISTORY_STR, metadata.history.c_str());
    gguf_set_val_str(fctx, META_KEY_FEATURES_STR, features_combined.c_str());

    const char *tokenizer_type;
    switch(metadata.ext_tokenizer_type) {
        case ExternalTokenizerType::None:
            tokenizer_type = "";
            break;
        case ExternalTokenizerType::SentencePiece:
            tokenizer_type = META_TOKENIZER_SENTENCEPIECE;
            break;
        case ExternalTokenizerType::Unknown:
            AKLOGE("ModelMeta: Unknown tokenizer type, refusing to export!");
            gguf_free(fctx);
            return 9;
    }

    gguf_set_val_str(fctx, META_KEY_TOKENIZER_TYPE_STR, tokenizer_type);
    gguf_set_arr_data(fctx, META_KEY_TOKENIZER_DATA_ARR, GGUF_TYPE_UINT8,
                      metadata.ext_tokenizer_data.c_str(),
                      metadata.ext_tokenizer_data.length());

    return 0;
}