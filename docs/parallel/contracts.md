# Frozen contracts

These shapes are frozen. Parallel agents implement them; they do not redesign them.
Any change to a shape must land here first, as its own task, before dependent tasks start.

## Kotlin engine API (package `org.futo.inputmethod.latin.engine`)

```kotlin
interface SuggestEngine {
    val id: String
    val requiresNetwork: Boolean
    suspend fun suggest(request: SuggestRequest): List<SuggestionCandidate>
}

data class SuggestRequest(
    val text: String,
    val cursorPosition: Int,
    val language: String,
    val ngramContext: NgramContext,
    val proximityInfoHandle: Long,
    val limit: Int,
    val deadlineMs: Long,
)

enum class CandidateSource { LOCAL_DICTIONARY, LOCAL_LM, REMOTE }

data class SuggestionCandidate(
    val word: String,
    val score: Float,
    val source: CandidateSource,
    val confidence: Float = 0f,
)

object EngineRegistry {
    fun register(engine: SuggestEngine)
    fun unregister(id: String)
    fun all(): List<SuggestEngine>
    fun get(id: String): SuggestEngine?
}
```

## Settings keys (all in `ProviderSettings`)

| Key | Type | Default |
|---|---|---|
| `ai_provider_type` | string | `off` |
| `ai_provider_base_url` | string | empty |
| `ai_provider_api_key` | string | empty |
| `ai_provider_model` | string | empty |
| `ai_provider_max_context_tokens` | int | 32 |
| `ai_provider_timeout_ms` | int | 1500 |
| `ai_provider_enabled` | boolean | false |
| `offline_only` | boolean | false |
| `policy_autocorrect_threshold` | float | 4.0 |
| `policy_autocorrect_overrides` | string (JSON) | `{}` |
| `policy_relative_ratio` | float | 2.5 |
| `policy_min_context_len` | int | 1 |

## Model package manifest (JSON)

```json
{
  "name": "ml4_q6_k-en",
  "version": 3,
  "url": "https://example.org/models/ml4_q6_k-en.gguf",
  "sha256": "<64 hex>",
  "size": 123456789,
  "license": "MIT",
  "author": "someone",
  "languages": ["en"],
  "features": ["base_v1"],
  "tokenizer": "SentencePiece",
  "base_model": "ml4_q6_k",
  "adapter": null,
  "min_app_version": 1
}
```

## Native option indices

`common/src/org/futo/inputmethod/latin/common/NativeSuggestOptions.java` and
`native/jni/src/suggest/core/suggest_options.h` continue the existing option vector
(`ADDITIONAL_FEATURES_OPTIONS = 5`):

| Index | Name | Type |
|---|---|---|
| 5 | `POLICY_AUTOCORRECT_THRESHOLD_MILLI` | int |
| 6 | `POLICY_RELATIVE_RATIO_MILLI` | int |
| 7 | `POLICY_MIN_CONTEXT_LEN` | int |
| 8 | `POLICY_PERSONAL_WEIGHT_MILLI` | int |
| 9 | `POLICY_ENABLE_LOCAL_LM` | bool |

These two files are owned by exactly one task for the whole project (T17).

## Semantics that the shapes alone do not carry

### Score scale

`SuggestionCandidate.score` is a **source-specific** score. The scales are not comparable across
sources: the local dictionary reports `SuggestedWordInfo.mScore` (order 1e2), the local language model
reports `p * 500000 + 100000` (order 1e5-6e5), and the remote provider reports its own ranked values.

The comparison is therefore made in the fusion layer, not in the engines: before merging, the scores of
each source are normalized against the maximum score of that source in the current request, giving a
value between 0 and 1 per candidate. The best candidate of a source gets 1, the order inside a source is
preserved, and an engine that already reports values between 0 and 1 whose maximum is 1 is not affected. The merged score of a duplicated word is the sum of the normalized scores of its
contributors, so it may exceed 1.0: it is a ranking signal, not a probability.

Source priority at equal score: `REMOTE` > `LOCAL_LM` > `LOCAL_DICTIONARY`.

### Deadline

`SuggestRequest.deadlineMs` is a **relative** budget in milliseconds. A value of `0` or less means
"no deadline given": the engine applies its own internal limit and does not fail immediately. A positive
value is the maximum time the engine may spend; exceeding it degrades to an empty result, never to an
exception thrown at the caller.

### Provider base URL

`ai_provider_base_url` may be given with or without the `/v1` segment. The engine appends
`/v1/chat/completions` only when the base does not already end with `/v1`. Plain `http://` is accepted
only for loopback hosts (`localhost`, `127.0.0.1`, `::1`); for any other host the request is refused and
the API key is never sent in cleartext.

### Model packages

- Private storage root: `<context.filesDir>/model-packages`.
- Layout: `<root>/<name@version>/manifest.json` plus the payload file. The storage key is
  `manifest.name + "@" + manifest.version`.
- The value stored in `lmModelsByLanguage` keeps the existing format `<lang>:<modelName>`, where
  `modelName` is `manifest.name` (not the storage key).
- The sha256 check must pass before the payload gets its final name and before the package counts as
  installed.