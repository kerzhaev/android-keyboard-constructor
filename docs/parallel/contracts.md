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