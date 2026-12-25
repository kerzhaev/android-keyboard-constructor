<!--
SPDX-License-Identifier: Apache-2.0

Keyboard Constructor project - additions to FUTO Keyboard.
The upstream FUTO Keyboard code in this repository is licensed under the
FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
and are licensed under Apache-2.0.
-->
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
    val pointerCoordinates: PointerCoordinates? = null,
)

class PointerCoordinates(
    val xCoordinates: IntArray,
    val yCoordinates: IntArray,
    val times: IntArray,
    val pointerIds: IntArray,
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
| `ai_provider_log_write_content` | boolean | false |
| `ai_provider_log_content_prefix_only` | boolean | false |
| `policy_autocorrect_threshold` | float | 4.0 |
| `policy_autocorrect_overrides` | string (JSON) | `{}` |
| `policy_relative_ratio` | float | 2.5 |
| `policy_min_context_len` | int | 1 |
| `policy_personal_weight` | float | 1.0 |
| `policy_enable_local_lm` | boolean | true |
| `tts_engine` | string | system |
| `tts_server_base_url` | string | empty |
| `tts_server_api_key` | string | empty |
| `tts_server_model` | string | empty |
| `tts_voice_id` | string | empty |
| `asr_mode` | string | local |
| `asr_local_package_key` | string | empty |
| `asr_server_base_url` | string | empty |
| `asr_server_api_key` | string | empty |
| `asr_server_model` | string | empty |
| `asr_server_timeout_ms` | int | 20000 |
| `transform_kind` | string | fix |
| `transform_target_language` | string | empty |
| `transform_instruction` | string | empty |
| `voice_postprocess_mode` | string | `off` |
| `voice_postprocess_prompt` | string | empty |
| `voice_postprocess_local_package_key` | string | empty |
| `voice_postprocess_timeout_ms` | int | 8000 |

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

`FusionPolicy.minScore` is compared with the MERGED score of a word (the sum of the weighted
contributions of its contributors), not with the score of a single candidate. The default of 0 keeps
every candidate.

The normalization is computed over the candidates that are actually kept: the best KEPT candidate of a
source gets 1. A candidate with an empty word is dropped before the normalization, it must not lower the
score of the candidates that stay.

The source of the merged candidate is the source of the contributor with the greatest WEIGHTED
contribution (with the source priority as the tie-break), so that the source and the merged score agree
when the weights are not the default ones.

### Deadline

`SuggestRequest.deadlineMs` is a **relative** budget in milliseconds. A value of `0` or less means
"no deadline given": the engine applies its own internal limit and does not fail immediately. A positive
value is the maximum time the engine may spend; exceeding it degrades to an empty result, never to an
exception thrown at the caller.

### Provider base URL

`ai_provider_base_url` may be given with or without the `/v1` segment. The engine appends
`/v1/chat/completions` only when the base does not already end with `/v1`. Plain `http://` is accepted
only for loopback hosts (`localhost`, `127.0.0.1`, `::1` and the long form of the IPv6 loopback
`0:0:0:0:0:0:0:1`); for any other host the request is refused and
the API key is never sent in cleartext.

### Model packages

- Private storage root: `<context.filesDir>/model-packages`.
- Layout: `<root>/<name@version>/manifest.json` plus the payload file. The storage key is
  `manifest.name + "@" + manifest.version`.
- The value stored in `lmModelsByLanguage` keeps the existing format `<lang>:<modelName>`, where
  `modelName` is `manifest.name` (not the storage key).
- The sha256 check must pass before the payload gets its final name and before the package counts as
  installed.
- The value of `lmModelsByLanguage` is `<lang>:<modelName>`. It names a MODEL, not a file:
  - if an installed package with that `manifest.name` exists for the language, the PACKAGE wins over a
    file of the built-in model directory with the same name;
  - the result must not depend on the order of the values in the setting. When several values name the
    same language, the winner is the last one in the lexicographic order of the values;
  - a package whose payload is missing does not count as installed. If the payload disappears between
    the scan of the registry and the check of the file, the built-in file is used instead of dropping
    the language.

### The threshold of the autocorrection comes from the frozen key

The LM path of the product (`xlm/LanguageModelFacilitator.kt`) and the local LM engine of the
constructor (`engine/impl/LocalLmEngine.kt`) read the threshold from the frozen key
`policy_autocorrect_threshold` (with the per-language override `policy_autocorrect_overrides`), and
NOT from the upstream key `lm_autocorrect_threshold`. The default is 4.0f in both keys, so the
behaviour of the keyboard is unchanged for a user who never touched the setting.

The advanced slider of the fork (`uix/settings/pages/AdvancedParameters.kt`) writes the frozen key
`policy_autocorrect_threshold`, so the control the user sees keeps driving the threshold that the
keyboard really uses. The upstream key `lm_autocorrect_threshold` is not read any more; the upstream
declaration `AutocorrectThresholdSetting` stays in the upstream file, but no product path reads it.

### The geometry of the gesture (owner decision of 18.12.2026: expand `SuggestRequest` now)

`SuggestRequest` carries the optional field `pointerCoordinates`. The decision of the owner
(18.12.2026) is the variant A of the open question of 17.12.2026: the contract is expanded, and
the change is additive.

- The field is null when the request has no gesture (a word that was typed) or when the caller does
  not expose the pointers. Every existing call site keeps working: the parameter has a default.
- The four arrays of `PointerCoordinates` have the same length; the n-th element of each of them
  belongs to the same sample of a pointer. The times are in milliseconds. `PointerCoordinates.of`
  cuts the arrays to their common length, so a broken gesture never reaches the native code.
- The producer of the request fills the field with the real geometry. The integration layer
  (T22) builds the request from the composed data of the product, which holds the real pointers.
- The `composedDataProvider` seam of the local engines (`LocalDictionaryEngine`,
  `LocalLmEngine`) keeps working: the field is an ADDITIONAL carrier of the geometry, not a
  replacement of the seam.
- Why it matters: the native spatial mixing of the local language model needs a non-empty
  geometry. With an empty one the native `LanguageModel` returns NO candidate at all
  (`org_futo_inputmethod_latin_xlm_LanguageModel.cpp`: the length of the coordinates is 0, the
  mixes loop does not run, the empty-mixes branch fails and the call returns an empty result). The
  local LM engine therefore takes the coordinates from the request when they are there.

### Asynchronous delivery of the remote candidates (T22)

The network engine is a `suspend` function, while `DictionaryFacilitatorImpl.getSuggestionResults` is
synchronous. The decision: the network engine is consulted only when it is allowed (`ai_provider_enabled`
is true, `ai_provider_type` is not `off`, `offline_only` is false), it runs on the existing background
suggestion path, and the caller waits for it with a BOUNDED wait.

- The bound is `SuggestRequest.deadlineMs`. When that value is 0 or less, the bound is the provider timeout
  `ai_provider_timeout_ms` (default 1500 ms).
- The wait never blocks the UI thread: the whole suggestion computation runs on the background dispatcher of
  the product (`GeneralIME.dictionaryScope`), the same place where the local language model already runs.
- The result of the network engine either arrives inside the bound or is dropped. The local suggestions are
  never lost and never delayed by more than the bound.
- When the provider is disabled, or the offline mode is on, no network call is made at all: the refusal
  happens before the connection is opened (`OfflineGuard` / `NetworkPolicy`).

The product already has this shape for the local language model: the LM candidates are computed in a
coroutine, the caller waits for them with a bounded wait and merges the result with the dictionary result
(`LanguageModelFacilitator`, `GeneralIME`). The network engine follows the same pattern, it does not
introduce a new one.

### The local candidates are not counted twice

The native dictionary call and the native language-model path already produce the local candidates. The
fusion layer therefore merges the candidates of the engines with the local candidates of the facilitator
without adding the local candidates a second time: a word that both sides report appears once, with the
sum of the normalized scores of its contributors. The relative order of the local candidates is preserved,
and the `SuggestedWordInfo` of a local candidate is reused unchanged (the same `mScore` and the same
`mKindAndFlags`): the merged score is a ranking signal, it does not replace the original scores.

## The recognition on the server of the user

This section is frozen. The tasks of the wave 11 implement it; they do not redesign it.

### The endpoint and the body

- The request is `POST {ProviderEndpoint.v1Url(baseUrl)}/audio/transcriptions`: the OpenAI
  compatible transcription endpoint. The rule of the endpoint has ONE implementation, in
  `ProviderEndpoint`; the client asks it and never decides on its own.
- The body is `multipart/form-data` with the parts:
  - `file`: the recorded audio, a WAV file, 16 kHz, mono, 16 bit signed;
  - `model`: the model of the user (`asr_server_model`);
  - `language`: optional, the language of the speech.
- The answer is a JSON object with the field `text`. An answer without a `text`, or with an empty
  `text`, is a failure of the server.
- The API key of the user travels ONLY in the header `Authorization: Bearer <key>`: never in the
  body, never in the url, never in a message, never in the text of an exception.
- The deadline of the request is the frozen key `asr_server_timeout_ms` (default 20000): the upload
  of the audio needs more than the deadline of the LLM provider (`ai_provider_timeout_ms`). The
  probe of the server uses the same key.

### The transport

`ProviderHttpRequest` gains one optional field:

```kotlin
data class ProviderHttpRequest(
    val url: String,
    val method: String,
    val headers: Map<String, String>,
    val body: String?,
    val timeoutMs: Int,
    val bodyBytes: ByteArray? = null,   // mutually exclusive with `body`
)
```

- Exactly ONE of `body` and `bodyBytes` is not null; a request with both is a programming error and
  the transport refuses it.
- There is still ONE HTTP stack: the rules of the redirects, the timeouts and the lifecycle stay in
  `network/HttpTransportRules.kt`, and the offline guard is asked before the connection is opened.
  The ASR path does not open a second client.

### The outcome and the fallback

```kotlin
sealed class AsrTranscriptionOutcome {
    data class Transcribed(val text: String) : AsrTranscriptionOutcome()
    data class Refused(val reason: String) : AsrTranscriptionOutcome()
    data class Failed(val reason: String) : AsrTranscriptionOutcome()
}
```

- No exception escapes the client: the caller always gets an outcome.
- `Refused` means that the request was NOT sent (the rule of the endpoint, the offline mode, a
  missing model). `Failed` means that the request was sent and the server did not answer properly.
- The fallback: when the server cannot be used, the speech is recognized ON THE DEVICE when a local
  model exists. When there is no local model at all, the failure is reported to the listener of the
  voice input: the voice input NEVER stays silent.

### The seam of the voice input

```kotlin
interface RemoteTranscriber {
    suspend fun transcribe(samples: FloatArray, sampleRate: Int): RemoteTranscription
}

sealed class RemoteTranscription {
    data class Text(val text: String) : RemoteTranscription()
    data class Failed(val reason: String) : RemoteTranscription()
}
```

- In the mode "server" the local Whisper model is NOT required: the recognizer must not refuse to
  start because the local model does not exist, the server does the work.
- When the transcriber fails, the local path is used if a local model exists; otherwise the failure
  is reported to the listener.
- The samples are the ones that the recorder collected: 16 kHz, mono, in the range -1..1.

### The screen

- The constant `SERVER_RECOGNITION_IS_CONNECTED = false` is gone: the state of the screen carries
  the real result of the probe of the server.
- The tip `asr_server_not_connected` appears only when the server did not answer. When the server
  answered, the screen says that the speech is recognized on the server of the user.
- The warning `asr_warning_offline_server` stays: in the offline mode the server cannot be used and
  the speech is recognized on the device.

## The wave 12: the promises that the review RV11 found unproven

This section is frozen. The tasks of the wave 12 implement it; they do not redesign it.
It amends the section "The recognition on the server of the user" above; it does not touch
the other sections of this file.

### The delivery of the voice input is a pure decision

- The decision that tells what happens after the recognition of the server of the user is a
  PURE function, without Android, therefore it is tested on a plain JVM. It is the only place
  that decides.
- The promise: the voice input NEVER stays silent. Every path ends with one of the two events
  of the listener: the text of the speech (`finished`) or the failure (`modelLoadingFailed`).
  There is no third path that returns without an event.
- After the failure of the server the local model takes the VERY SAME samples that the
  recorder collected.

### A refused request is not a failed request

- `Refused` means that the request was NOT sent. A request that the transport refuses
  (`ProviderHttpClient.REFUSED_STATUS_CODE`) is therefore `Refused` and NOT `Failed`.
- `Failed` means that the request was sent and the server did not answer properly.

### The deadline of the server

- The default deadline of `AsrServerConfig` is the frozen value of
  `ProviderSettings.AsrServerTimeoutMs` (20000). The value 1500 (the deadline of the LLM
  provider) belongs to another path and must not appear in the ASR path.
- The store of the screen of the ASR writes the deadline when it changes, exactly like it
  writes the other values of the server.

### The check of the server is asked again

- After the user changes the address, the key or the model of the server, the check of the
  server is asked AGAIN. The answer of the previous configuration is over: the state never
  carries the answer of a configuration that was not checked.
- The checks are MERGED: a new change cancels the pending check, and the check is asked after
  a short quiet period. The screen never asks the server on every keystroke. The quiet period
  is a constant of the view model, and a test may set it to zero.
- The tip of the screen is a PURE function of the state (`AsrUiState.tipRes()`): the screen
  draws what the state says and keeps no second copy of the condition. The proof is a real
  test on the compiled code: a test that reads a source file is NOT a proof.

### The exception of the proofs of the STRUCTURE

- The rule of the wave 12 stands: the proof of a behaviour is a real test on the compiled code.
- EXCEPTION, DECLARED HERE: a test that reads the TEXT of a file of the implementation
  (`java/src/**`, `native/**`) is NOT a proof of a behaviour. Such a test proves the STRUCTURE
  only: that a key is declared in ONE place, that the engine does NOT read the settings, that the
  indices of the options agree with the ones of the native code.
- The criterion of the exception: a `@Test` of the tree of the tests that reads the TEXT of a file
  of the implementation (`java/src/**`, `native/**`), directly or through a helper of its own file.
  A test that reads a DOCUMENT, a RESOURCE, a CONFIGURATION of the product, a COMPILED CLASS or a
  FIXTURE of the test is NOT an exception: it proves what it reads.
- The exception covers EXACTLY these EIGHT files of the tests, and no other:
  `src/test/java/org/futo/inputmethod/constructor/LegacyAutocorrectThresholdKeyTest.kt`,
  `src/test/java/org/futo/inputmethod/constructor/AutocorrectThresholdMigrationTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/settings/pages/AdvancedParametersThresholdKeyTest.kt`,
  `src/test/java/org/futo/inputmethod/constructor/ProviderLogPrefixTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/policy/PolicyParamsTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/policy/PolicyOptionsContractTest.kt`,
  `src/test/java/org/futo/inputmethod/constructor/ScreenTextsTest.kt`,
  `src/test/java/org/futo/inputmethod/constructor/AcceptanceSuiteTest.kt`.
- The number of the proofs is TWENTY-ONE in the eight files: 4 + 3 + 2 + 1 + 1 + 7 in the first six
  and 2 + 1 in the last two. The count of 18 in 6 was the measurement of the orchestrator of
  22.12.2026; the review RV21 found that two files that were ALREADY in the tree also read the text
  of the implementation (`ScreenTextsTest.kt` reads the header of the files of the fork,
  `AcceptanceSuiteTest.kt` reads the header of the sources of the constructor), therefore the list is
  CORRECTED to eight files. The criterion did not change and the list stays CLOSED.
- THE LIST IS CLOSED: a NEW test that reads the source of the implementation is FORBIDDEN. The test
  `M3SourceReadingProofsTest` watches the tree of the tests: it fails when such a test appears
  outside of the eight files, and when one of the eight files stops reading the source.

## The wave 13: the plain http of the local server of the user

This section is frozen. The tasks of the wave 13 implement it; they do not redesign it.
It amends the section "The recognition on the server of the user" above; it does not touch
the other sections of this file.

### The defect

- The rule of the endpoint (`ProviderEndpoint`) allows a plain `http` ONLY towards a local
  server: `localhost`, `127.0.0.1`, `::1` and `0:0:0:0:0:0:0:1`. The promise of the fork is
  therefore that the server of the user MAY be a local server that answers over a plain
  http.
- The platform of Android forbids the plain http for every application that targets API 28
  or higher, unless the application declares a configuration of the network security. The
  fork declares none: every plain http request of the fork therefore fails BEFORE the
  socket is opened, and every network feature of the fork that points at a local server is
  dead in the build.
- The implicit exception of the platform for `localhost` only exists from API 37
  (Android 17). The fork targets API 35: the exception has to be declared.

### The configuration

- A new resource `java/res/xml/network_security_config.xml`:
  - the base configuration FORBIDS the plain http: `cleartextTrafficPermitted="false"`.
    It is written explicitly, so that the file says what the platform does by default.
  - exactly ONE domain configuration ALLOWS the plain http, and it holds exactly the
    hosts of the rule of the endpoint: `localhost`, `127.0.0.1`, `[::1]` and
    `[0:0:0:0:0:0:0:1]`. The form of an IPv6 literal carries the brackets, because that is
    the host of the url that the platform compares.
- The base manifest `java/AndroidManifest.xml` declares it on the element `application`:
  `android:networkSecurityConfig="@xml/network_security_config"`. The manifest of the
  source set `main` is the one of EVERY flavor of the fork, therefore every flavor gets
  the configuration.
- The hosts of the two lists are the SAME list. The configuration does not widen the rule
  of the endpoint and does not narrow it.

### The proof

- The proof of the DECLARATION: a test reads the manifest of the application and the
  resource that is shipped and proves that the manifest points at that resource.
- The proof of the AGREEMENT: a test proves that the hosts that the configuration allows
  as a plain http and the hosts that the rule of the endpoint allows as a plain http are
  the same set, in BOTH directions. The set of the hosts of the rule of the endpoint must
  be readable by the test: `ProviderEndpoint` gets a public read-only accessor for it, and
  its documentation says that it exists for this proof.
- The proof of the behaviour of the platform is NOT a unit test: the class that decides
  (`android.security.NetworkSecurityPolicy`) is not available on a plain JVM. It is a live
  run on a device: the application opens a plain http socket towards a local server and
  the screen shows that the server of the user answered.
- The check of the mutation: without the file, without the domain configuration, without
  the hosts or without the attribute of the manifest, the test of the agreement FAILS.

### Out of scope

- `ProviderEndpoint` keeps its rule: the plain http is refused for every host that is not
  local. The configuration of the network security does not widen it.
- The master switch of the network (`offline_only`) does not change: it refuses the request
  BEFORE the socket is opened.
- The transports of the tree are not touched.
- The manifests of the flavors `stable` and `playstore` are not touched.
- The CI of upstream is not touched.
## The wave 14: the findings of the review RV12

This section is frozen. The tasks of the wave 14 implement it; they do not redesign it.
It amends the sections "The wave 12" and "The wave 13" above; it does not touch the other
sections of this file.

### The guard of the pipeline of the fork

- The upstream keyboard has no network feature at all, therefore its pipeline fails the build
  when the permission of the network appears in the manifest of a release flavor. The fork HAS
  network features, and the fork declares the permission in the BASE manifest, therefore the
  guard of the upstream now kills the release job of the fork on EVERY build: the stable APK
  and the bundle of the Play Store are never produced.
- The guard of the fork must check what the fork needs: the BASE manifest of the application
  declares the permission of the network, and the manifest of NO flavor removes it.
- The guard stays a guard: it fails the build when the permission is missing from the base
  manifest or when a flavor removes it. It is never weaker than the check of the test
  `InternetPermissionTest`.

### An assertion that survives a mutation does not stay

- The assertion `theSamplesOfTheRecorderAreSlicedOnlyOnceAndAreNeverCopied` counts the tokens
  `sliceArray` of the compiled class of the recognizer. The compiler INLINES the overload of
  `FloatArray`, therefore the counter does not see the second slicing of the samples of the
  recorder: the assertion stays green when the code slices the samples twice.
- The assertion must measure what it claims, or it goes. The proof of the "sliced exactly
  once" is BEHAVIOURAL: the samples that the recognizer passes to the model are the VERY SAME
  array that the recorder filled, and that array is not copied.
- The promise of the wave 12 stands and keeps its proof: after the failure of the server the
  local model takes the VERY SAME samples that the recorder collected (the identity of the
  array).

### The map of the licenses

- The NOTICE names the modules of the fork that carry the SPDX header. Every file of the fork
  is covered by that list, by a module or by an explicit file.
- The paragraph of `docs/licensing.md` that describes the NOTICE describes the NOTICE as it is,
  not as it was.

### The numbers of the waves are measured, not derived

- The state of every wave names the numbers of the tests that were MEASURED on the tree of that
  wave. A number that was derived by addition is not a measurement and does not go into the
  documents.

## The wave 15: the group of the constructor on the home screen of the settings

This section is frozen. The tasks of the wave 15 implement it; they do not redesign it.
It does not touch the other sections of this file.

### The group of the constructor is a row of the home screen

- The group "Constructor" holds six screens of the constructor: the settings of the network
  provider, the catalog of the model packages, the journal of the requests to the provider, the
  statistics of the quality of the suggestions, the transformation of a text and the synthesis
  of the speech. Today the group is NOT a row of the home screen of the settings: the user
  finds the six screens only through the search of the settings, and the guide of the user has
  to admit that.
- The home screen of the settings gains ONE row: the group itself, with the title of the group
  (`constructor_menu_title`) and an icon of the resources of the fork.
- The row opens the group screen that ALREADY exists. The route of the row is the route that
  the group already owns (`ConstructorRoutes.MENU`), and that route is already registered in
  the navigation of the settings (`registerNavPath = true`). NO new screen is introduced and
  NO route is renamed.
- The row is a primary row of the home screen (`NavigationItemStyle.HomePrimary`), like the
  other rows of the home screen.
- The six screens of the group do not change: their routes, their titles and their contents
  are not touched by this wave.
- The proof of the wave is a test that reads the list of the home screen, finds the row of the
  group and compares the route that the row opens with the route of the group. The test must
  fall when the row is removed from the home screen, and when the route of the row is another
  one.

## The wave 16: the manufacturer of the device is read safely

This section is frozen. The tasks of the wave 16 implement it; they do not redesign it.
It does not touch the other sections of this file.

### The upstream line that breaks the tests of the fork on a plain JVM

- The upstream keyboard reads `Build.MANUFACTURER` in the property `UseTransparentNavbar` of the
  file `java/src/org/futo/inputmethod/latin/LatinIME.kt`. The platform of the unit tests leaves
  that field NULL, therefore the class of that file cannot be initialized on a plain JVM, and
  every test that reaches it dies with `NullPointerException: MANUFACTURER must not be null`
  before its first assertion.
- The fork needs the list of the home screen of the settings on a plain JVM (the row of the
  group "Constructor", the task T65), and it needs the classes of the screens to be loadable.
- The line of the upstream must read the field safely: `Build.MANUFACTURER.orEmpty()`. The
  compiler turns `orEmpty()` of a platform value into a BRANCH on the null, so the
  initialization of the class does not die on a plain JVM, where the platform leaves the
  field NULL. The behaviour on a device does not change: the manufacturer of a device is
  never null, and the value of the property is the same as before.
- The proof of this promise is the BYTECODE of the compiled class (`javap -c -p`): the read of
  the field must be followed by a branch on the null (`ifnonnull`), and NOT by a check that
  throws ("MANUFACTURER must not be null"). A build that runs CONCURRENTLY with another
  build in the same tree can leave a stale class in the output directory: the proof is
  therefore the bytecode of the tree that is measured, and the measurement is reliable
  only when no other build runs in that tree.
- The test of the fork must not need a stub of the platform any more: the test of the row of
  the home screen reads the list of the home screen directly, without `sun.misc.Unsafe` and
  without writing a `static final` field of the platform.
- No other line of the upstream changes. The behaviour of the keyboard on a device does not
  change.

## The wave 17: the findings of the review RV13

This section is frozen. The tasks of the wave 17 implement it; they do not redesign it.
It does not touch the other sections of this file.

### The NOTICE names only the files that carry the header

- The NOTICE gives the Apache-2.0 license to the modules of the fork. A glob that covers a file
  of the upstream that carries NO SPDX header gives that file a license it does not have: three
  globs of the NOTICE cover fourteen files of the upstream.
- The rule of the wave: a path that the NOTICE names covers ONLY the files that carry the header
  `SPDX-License-Identifier: Apache-2.0`. Every file that the fork wrote is covered by the
  NOTICE: by a module, by an explicit file, or by both.
- The proof of the rule is a test with TWO directions:
  - every file of the fork that carries the header is covered by a path of the NOTICE;
  - every file that a path of the NOTICE covers exists in the tree and carries the header.
- The paragraph of `docs/licensing.md` that describes the NOTICE describes the NOTICE as it is.

### The inventory of the fork is measured on the tree

- The number of the files of the fork is MEASURED, not derived. The list of
  `docs/licensing.md` names every file of the fork, and the number that the document states is
  the number of the names.
- A test reads the tree and compares it with the list of the document, in both directions.

### The assertion about the samples of the recorder measures what it claims

- The counter of the copies of the wave 14 counts the calls of six methods (`copyOf`,
  `copyOfRange`, `copyOfInto`, `copyInto`, `arraycopy`, `clone`). A manual copy
  (`FloatArray(size) { i -> src[i] }`) calls NONE of them, therefore the assertion stays green
  when the recognizer copies the samples of the recorder.
- The assertion must fall for EVERY copy of the samples, whatever the way of the copy. Two
  forms are acceptable:
  - the behavioural proof: the array that reaches the model is THE VERY SAME array that the
    recorder filled (the identity of the array);
  - the counter of EVERY allocation of a float array in the compiled class (the instruction
    `newarray` of the type float) together with the list of the copy methods. A manual copy
    allocates a float array, therefore such a counter sees it.
- The mutation decides: the manual copy is added to the recognizer, the module is rebuilt, the
  test must FAIL.
- The dead code goes: a helper that scans only the upper level of a directory of the classes is
  removed together with the branch that used it.

### The guard of the pipeline is not weaker than the test

- The guard of the fork checks the manifests of the artifacts that are shipped. The test
  `InternetPermissionTest` checks the BASE manifest and the manifests of the flavors. The
  guard must not be weaker: it checks the base manifest as well, and it stands in EVERY job
  that ships a release.
- The guard stays a guard: it fails the build when the permission of the network is missing.

### The row of the group carries the style and the icon of the fork

- The row of the group "Constructor" is a primary row of the home screen
  (`NavigationItemStyle.HomePrimary`) and it carries an icon of the RESOURCES OF THE FORK: the
  file `java/res/drawable/ic_constructor.xml`. The icon of the upstream (`R.drawable.cpu`) does
  not satisfy the contract of the wave 15.
- The test of the row proves the style of the row and the icon of the row. The proof reads the
  product, it does not read the source of a file.

## The wave 18: the journal of the requests keeps only the beginning of the content

This section is frozen. The tasks of the wave 18 implement it; they do not redesign it.
It does not touch the other sections of this file.

### The limit of the option "write the content"

- The option "write the content" of the journal of the requests is a switch: the journal keeps the whole content
  of the request and of the answer, cut to `ProviderRequestLog.MAX_CONTENT_CHARS` (4000 characters). There is no
  way to ask the journal to keep only the BEGINNING of the text, and that is the case of a careful user: the
  journal is a diagnostic, and the first characters are enough to recognize a request.
- The frozen key `ai_provider_log_content_prefix_only` (boolean, default false) is the switch of that case: when it
  is on, the journal keeps only the first `ProviderRequestLog.CONTENT_PREFIX_CHARS` (200) characters of the content
  of the request and of the content of the answer.
- The key is read with the snapshot of the request, the way `ai_provider_log_write_content` is read, and it is
  handed over to the journal in the ONE place that decides: the argument of `ProviderRequestLog.record`. The
  journal holds no copy of the key, so there is no second value that could decide otherwise.
- The redaction of the secret happens BEFORE the cut: the journal never keeps a secret, not even in the first
  characters.
- The content that is cut is marked: the entry says which of the two contents was cut, so that the screen never
  shows a cut text as a whole text.
- The screen of the journal gains the switch, and the guide of the user is brought in line with the tree: the point
  that says the option keeps the whole request is closed.
- The default of the key is false: a user who never touched the setting keeps the behaviour of today.

## The wave 19: the texts of the new screens are resources of the application

This section is frozen. The tasks of the wave 19 implement it; they do not redesign it.
It does not touch the other sections of this file.

### The screens of the fork show their texts as literals

- The screens of the constructor show the TITLE of a screen as a resource of the application
  (`constructor_menu_title`, `constructor_provider_title`, `constructor_catalog_title`,
  `constructor_provider_log_title`, `constructor_quality_title`, `constructor_transform_title`,
  `tts_menu_title`), but the texts of the screens themselves are literals in the Kotlin files
  ("Provider requests", "Write the content of the requests and of the answers", "The catalog has
  no package yet", "Entries", ...). A literal cannot be translated: the user of another language
  reads English inside the new screens.
- The rule of the wave: every user-visible text of a screen of the fork is a resource of the
  application (`java/res/values/strings.xml`), and the compiled class of a screen holds the ID
  of a resource and not the text itself.
- The proof of the rule is a test on the COMPILED classes: the test holds the list of the
  user-visible texts of the new screens and proves that none of them is in the compiled class
  of the screen that shows it. The mutation decides: a literal put back into a screen makes
  the test fail.
- The strings of the fork keep the prefixes of the tree (`constructor_`, `provider_`,
  `quality_`, `transform_`, `tts_`, `asr_`, `catalog_`).
- Only the files of the fork are touched: the files that carry the SPDX header. The files of the
  upstream (the other files of the directory `modelmanager`, for example) are NOT touched.
- The guide of the user is brought in line with the tree: the point that says the texts of the
  new screens are hardcoded in English is closed, and the list "What the user cannot do yet" is
  renumbered.

## The wave 20: the catalog of the model packages is built into the application, a package has a purpose, the threshold of the autocorrection is migrated once

This section is frozen. The tasks of the wave 20 implement it; they do not redesign it.

It amends ONE statement of the section "The threshold of the autocorrection comes from the frozen key":
the upstream key `lm_autocorrect_threshold` is not read by any path of the product EXCEPT the
migration of the data. Every other statement of that section stays in force. It does not touch the
other sections of this file.

### One index, two purposes

- The file `java/assets/model-catalog.json` is the built-in index of the model packages. It is the
  ONLY built-in source of manifests, and it holds the packages of the language model of the keyboard
  AND the packages of the speech recognition.
- The JSON schema of `ModelPackageManifest` does not change. The purpose of a package is computed
  from the field `features` that the manifest already has:
  - `base_v1` marks a package of the language model of the keyboard (the purpose `KEYBOARD_LM`);
  - `asr_v1` marks a package of the speech recognition (the purpose `ASR`);
  - neither of them: the purpose is UNDEFINED;
  - both of them: the purpose is CONTRADICTORY.
- The rule of the wave: a package may be assigned to a language ONLY if its purpose is `KEYBOARD_LM`;
  a package may be chosen for the speech recognition ONLY if its purpose is `ASR`; an UNDEFINED and a
  CONTRADICTORY purpose is refused.
- The refusal stands at THREE levels, and every level has its own proof:
  - the interface does not offer the action: the catalog does not offer the assignment of a language
    to a package whose purpose is not `KEYBOARD_LM`;
  - the logic of the activation refuses it: the activation of a package for a language fails when the
    purpose of the package is not `KEYBOARD_LM`;
  - the resolver refuses it: the resolver that answers which package serves a language never returns
    a package whose purpose is not `KEYBOARD_LM`, even when the stored setting names such a package.
- The speech side keeps its own filter: the screen of the speech recognition only offers the packages
  whose purpose is `ASR`.
- The name of a package decides NOTHING about the purpose: two packages of different purposes may
  carry the same name, therefore no comparison of the packages relies on the name alone.

### The version of the application is compared with the version of the manifest

- The field `min_app_version` of the manifest is compared with the version code of the installed
  application BEFORE the package is installed and BEFORE the package is used.
- A package whose `min_app_version` is above the version code of the application is neither installed
  nor used; the user sees a message that says that the package needs a newer version of the
  application.
- The comparison lives in ONE function of `ModelPackageValidator`; the path that installs the package
  and the path that uses it call that function. No second copy of the comparison appears in the tree.
- The proof measures the boundaries: a package whose `min_app_version` is equal to the version code of
  the application is compatible; a package whose `min_app_version` is one greater is not. The
  mutation decides: the comparison is replaced by "always compatible", the test must FAIL.

### The built-in index is checked strictly

- The built-in index is a DECLARATION of the product: the check reads the file
  `java/assets/model-catalog.json` itself and proves that EVERY element of it is valid. A broken
  element must FAIL the check; it must not be dropped silently.
- The check proves: every element is a valid manifest; the pair `name@version` is unique in the index;
  the source of an element is an HTTPS address; the version of an element is fixed and NOT a floating
  reference (`latest`); the size is positive; the sha256 is the sha256 of a file (64 hexadecimal
  characters); the author and the license of the artifact are named; the purpose of the element is
  defined and not contradictory.
- The check proves the absence of a silent loss: the number of the elements of the file is the number
  of the elements that the check accepted.
- Until the models are chosen and verified, the index holds NO element: `{"packages": []}` is a valid
  state of the mechanism. The product shows the user a message that says that there is no verified
  model yet in the catalog and that the local models and the own source are available. This state
  means that the mechanism of the catalog is ready; it does NOT mean that the filling of the catalog
  is done.
- No fictitious URL, no invented license, no demonstration sha256 and no unverified manifest go into
  the index.

### The threshold of the autocorrection is migrated once

- The storage of these settings is the AndroidX Preferences DataStore. The migration is NOT
  implemented through SharedPreferences.
- The migration is a `DataMigration<Preferences>` that is given to the existing
  `PreferenceDataStoreFactory` of `uix/Settings.kt` (the list `migrations` is empty today).
- The migration works with the raw snapshot of `Preferences`: the presence of a key is checked with
  `Preferences.contains` (or the operator `in`), NEVER by a comparison with the default and NEVER with
  the cached `getSetting()` that substitutes the default.
- The rule of the wave:
  - if the new key `policy_autocorrect_threshold` is present, its value stays as it is, including an
    explicitly written `4.0f`;
  - otherwise, if the old key `lm_autocorrect_threshold` is present, its value is transferred when it
    is a finite number in the range `0.0f..25.0f`, including an explicitly written `4.0f`;
  - otherwise the default `4.0f` stays in force;
  - a value that is `NaN`, infinite or outside `0.0f..25.0f` is NOT transferred.
- The old key is removed in the SAME transform that transfers the value. No flag of the completion of
  the migration is introduced: the effect of the transfer is ONE-TIME and the repeated execution gives
  the same result.
- The transform is ONE function and it is used in the TWO paths:
  - the migration of the permanent DataStore at its initialization;
  - the import of the settings in `SettingsExporter.applyImportedPreferences`, where the priority of
    the keys is decided INSIDE the imported set and the semantics of the full replacement of the
    settings stay as they are.
- The publication of `offline_only` after the import stays in force.
- The migration is NOT applied to the temporary `DefaultDataStore` of the direct boot.
- `policy_autocorrect_overrides` and the other parameters of the policy are not touched: the priority
  of the language overrides stays as it is.
- The old key is read ONLY inside the migration and inside the transform of the import. The engines,
  the interface and the native policy read ONLY `policy_autocorrect_threshold`.

## The wave 21: the catalog shows the models of the two purposes, the library shows what is on the device, the models of the catalog are verified one by one

This section is frozen. The tasks of the wave 21 implement it; they do not redesign it.
It does not touch the other sections of this file.

### The catalog and the library are two different views

- The manager of the model packages answers TWO different questions, and it shows them in two views:
  - the CATALOG: which models the user can install (the built-in index and the own sources);
  - the LOCAL LIBRARY: which models are on the device right now (the built-in models of the base
    keyboard, the installed packages, the imported files, the voice models).
- The two views are NEVER one list. The catalog does not offer the installation of a model that is
  already installed, and the library does not show a model of the catalog that is not on the device.
- The state of every model of the library is shown: used / installed / not used.
- The models of the two purposes are separated in BOTH views: the models of the suggestions and the
  models of the speech recognition are listed apart, and the purpose of the package decides in which
  list a model may appear.
- The built-in models of the base keyboard and the built-in voice model of the upstream belong to the
  LOCAL LIBRARY next to the packages of the constructor: they are models that the device holds.
- The own sources stay: the URL of a manifest and the import of a file. The import of a custom
  catalog from a JSON file and the connection of a custom remote catalog stay in the road map.

### The privacy of the manager of the models

- The opening of the manager of the models makes NO network request. The reading of the built-in
  index, the listing of the catalog, the listing of the library, the reading of the information of a
  model and the change of the view make NO network request.
- The automatic check of the updates of the models does NOT exist, and the automatic download of a
  new version does NOT exist.
- The download happens only after an explicit action of the user. Before the download the user sees
  the domain of the source, the size of the download and the license of the artifact.
- The central refusal `offline_only` stays before the network request: it blocks the transport, not
  the screen.

### The empty catalog speaks the truth

- Until the models are chosen and verified, the built-in index holds no element. The catalog shows
  the message of the wave 20: the catalog holds no verified model yet, the local models and the own
  source are available. The message names no language: the built-in index is checked as a whole.
- That message means that the mechanism of the catalog is ready and that the filling of the catalog
  is not done. The screen does NOT say that the catalog is empty because the product has no models.

### The distribution of the fork and the license of a model

- The fork is distributed FREE OF CHARGE and for NON-COMMERCIAL purposes only: the license of the
  code of the upstream allows a non-commercial use only, and the fork does not change that term.
- The check 2 of a model is therefore NOT "the license forbids the commercial use" - by itself that
  excludes nothing. The check is: the CONDITIONS of the license of the artifact are known, and they
  are COMPATIBLE with THIS distribution of the fork (free of charge, non-commercial, the artifact
  is neither modified nor redistributed by the fork).
- A model whose license forbids the non-commercial use, or forbids the redistribution as such, does
  NOT go into the index. A model whose license is NOT known does NOT go into the index either: no
  license is invented and no condition is guessed.
- The fork does NOT distribute the artifacts of the models: the built-in index holds the ADDRESS of
  the publisher, and the device of the user downloads the file. The author and the name of the
  license are in the index and in the guide of the user.
- The decision of the owner of 22.12.2026 replaced the former rule, which excluded every model whose
  license forbade the commercial use, because the product was believed to be sold. The product is
  NOT sold.

### A model goes into the built-in index only after every check

- The checks of a model, every one of them:
  1. the author or the publisher of the model is named;
  2. the license of the ARTIFACT is known, and its conditions of use and of distribution are
     checked;
  3. the source is a stable HTTPS address of a trusted publisher;
  4. the version is FIXED (a floating reference such as `latest` is forbidden);
  5. the sha256 is calculated on the real file;
  6. the size is the size of the real file;
  7. the compatibility with the engine of the keyboard is verified;
  8. the declared languages are confirmed;
  9. the model downloads and performs its function on the device;
  10. the removal of the model does not break the keyboard.
- The validity of an arbitrary GGUF file is NOT a proof of the compatibility with the model of the
  suggestions: the metadata of the model are checked against the engine.
- No fictitious URL, no invented license, no demonstration sha256 and no unverified manifest go into
  the index. The preparation of the real models is a task of its own, and its result is a LIST of
  the verified models, not a guess.
- The filling of the two sections of the index is independent: the first confirmed model of the
  speech recognition may go into the index before the first confirmed model of the suggestions.

### The guide of the user speaks about the build that exists

- Every point of `docs/user-guide.md` that describes the catalog, the library, the models or the
  migration of the settings is brought in line with the tree.
- The list "What the user cannot do yet" holds only the points that are really not possible in the
  build, and it is renumbered.
- The guide does not promise a model that the catalog does not hold.

### The witness of the checks on the device lives in the tree

- The checks 7, 9 and 10 of a model are confirmed ON THE DEVICE, not on the build machine. The witness of
  that confirmation is a file of the tree: `docs/device-checks.md` holds, for every confirmed model, the date,
  the build (the version name and the sha256 of the APK), the model (the name, the version and the license), the
  device, and what was observed for each of the checks 7, 9 and 10.
- A test of the tree reads that witness and checks that every confirmed model names a build, a model, a device
  and the three observations. A witness without that test is a note in a chat, not a witness.
- The order of the manual checks of the device is FIXED and does not depend on the order of the waves:
  1. the package of the model is downloaded and installed on the device, from the built-in index or from the own
     URL of the user;
  2. the integrity of the package is confirmed: the sha256 of the manifest and of the payload;
  3. the model performs its function on the device: the suggestions of the strip come from that model, or the
     speech of the microphone is recognized by that model;
  4. the package is removed by the user, and the keyboard keeps working.
- The witness is written only AFTER the observation itself. A check that was NOT performed on the device has no
  witness and no entry in the built-in index, however good the reasons are.
- The witness names the build it was performed on. A witness of a build that is no longer the current one stays in
  the tree, and it is not a witness of the current build.

## The life of a worktree and a branch (the decision of the owner of 22.12.2026)

- A branch and its worktree are removed when ALL of the five conditions hold:
  1. the branch is without errors: the wave is accepted and no finding of the review is open on it;
  2. the branch is checked: the tests are green, the APK is built, the acceptance is passed;
  3. the branch is committed: the one commit of the task (`feat|fix|test|docs(<ID>): ...`) is in the history;
  4. the branch is merged into main: the commit of the task is an ancestor of `constructor/main`;
  5. the branch is released to github: the release of the fork in the remote repository happened.
- Before all five conditions hold, the branch and its worktree are NOT touched.
- The worktree of the agent that is working right now is NEVER removed, whatever the state of its branch.
- The clean-up is done by the script `tmp-dl/prune-worktrees.ps1`: a worktree is removed only when its branch
  is merged into `constructor/main` and the worktree is clean; a dirty worktree is reported and kept.
- The remote of the fork is `https://github.com/kerzhaev/android-keyboard-constructor` (the remote `fork` of the
  working copy). The branch `main` of that repository IS the product; the branch `constructor/main` of the same
  repository holds the same commit. The upstream (`origin`) is NEVER pushed to, and no change and no pull request
  is sent to it.

## The post-processing of the dictated text (T103)

This section is frozen. The task T103 implements it; it does not redesign it.

### The invariant

- The post-processing NEVER loses the dictated text and NEVER crashes the keyboard. On a timeout,
  a network error, the offline mode, a missing model, a failure of the memory, an empty answer or
  an answer that cannot be the corrected text, the recognized text is typed as it was recognized,
  or as the quick filter cleaned it.
- The mode by default is `off`: nothing runs and nothing delays the dictation.

### The keys

- `voice_postprocess_mode`: one of `off`, `rules`, `local_llm`, `remote`, `auto`.
- `voice_postprocess_prompt`: the instruction of the user; empty means the built-in instruction.
- `voice_postprocess_local_package_key`: the model of the device: the key of an installed package
  (`<name>@<version>`) or the path of a file the user imported.
- `voice_postprocess_timeout_ms`: the deadline of the WHOLE post-processing of one dictation, in
  milliseconds (8000 by default); the product holds it inside 1000..30000.

### The modes and the cascade

- `off`: the recognized text is typed as it is, with no delay.
- `rules`: the quick filter of the fillers, on the device, deterministic, without a model.
- `local_llm`: an instruct model of the device, run by the llama.cpp the keyboard carries.
- `remote`: the network provider of the user, through the ONE engine of the rewriting
  (`RemoteTransformEngine`, the kind `CUSTOM`); the offline mode, a provider that is off or not
  enabled, an incomplete configuration and the rule of the endpoint refuse the request before
  anything leaves the device. There is no second HTTP client.
- `auto`: the provider, then the model of the device, then the quick filter, then the raw text.
  Every stage gets the time that is left.

### The seam of the cleaning

```kotlin
interface VoiceTextCleaner {
    suspend fun clean(rawText: String, instruction: String, timeoutMs: Int): VoiceCleanOutcome
}

sealed class VoiceCleanOutcome {
    data class Success(val text: String, val engine: String) : VoiceCleanOutcome()
    data class Fallback(val reason: String) : VoiceCleanOutcome()
}
```

- The names of the engines are `remote`, `local_llm` and `rules`; the untouched text has `off`.
- The sanity guard is applied ONCE, in the processor, to the answer of every engine: an empty
  answer, an answer that grew too much, an answer that lost most of a long text or one of its
  paragraphs is refused, and the text falls back to the next stage, or to the raw text.

### The models of the post-processing

- A package of the post-processing declares the feature `voice_postprocess_v1` (a supported
  feature of `ModelPackageValidator`). It is chosen by the voice post-processing ONLY.
- The catalog knows two purposes today (`base_v1` and `asr_v1`) and its index refuses a package
  of an undefined purpose. A package that declares `voice_postprocess_v1` alone therefore goes
  into the built-in index only together with the task that teaches the catalog the third purpose.
  Until then the user imports the GGUF file on the screen of the post-processing.
- The model is never packed into the APK.
- The engine runs the instruct models of the Llama architecture (`general.architecture` equal to
  `llama`) with the tokenizer `llama` or `gpt2` and the pre-tokenizer `default`. The file is
  checked on the JVM by `VoicePostProcessModelGuard` BEFORE the native code opens it: the engine
  stops the whole process on a value it does not expect (an unknown rope scaling, an empty or a
  doubled token, a `general.file_type` of another type, a byte pair vocabulary without the token
  of the line feed), and the guard refuses every one of these files with the reason.
- The native module (`native/jni/src/ggml/LocalInstructModel.cpp`) is registered apart from
  `LanguageModel.cpp`, and its registration failing is not fatal: the voice post-processing
  falls back to the raw text.
