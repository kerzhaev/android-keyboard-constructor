# Architecture of the constructor

<!--
SPDX-License-Identifier: Apache-2.0

Keyboard Constructor project - additions to FUTO Keyboard.
The upstream FUTO Keyboard code in this repository is licensed under the
FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
and are licensed under Apache-2.0.
-->

This document describes how the layers of the constructor project fit together, what each
layer owns, and where a new engine or a new provider is plugged in. Every name in this
document is a file, a class or a function of this repository.

The contracts that the layers depend on are frozen; see `docs/parallel/contracts.md`.

## The layers

| Layer | Package | Owns |
|---|---|---|
| The engine contract | `java/src/org/futo/inputmethod/latin/engine/` | The shape of a request and of an answer, the registry of the engines, the settings keys of the constructor |
| The provider | `java/src/org/futo/inputmethod/latin/engine/provider/` | The HTTP call to the external provider, the JSON of the request, the rule of the endpoint, the journal of the requests |
| The model packages | `java/src/org/futo/inputmethod/latin/engine/models/` | The manifest of a package, its validation, the download, the storage layout, the registry of the installed packages |
| The fusion | `java/src/org/futo/inputmethod/latin/engine/fusion/` | The comparison of the scores of several sources and the merge of their candidates |
| The policy | `java/src/org/futo/inputmethod/latin/engine/policy/` | The parameters of the correction and their passage into the native option vector |
| The quality counters | `java/src/org/futo/inputmethod/latin/engine/quality/` | The counters of the decisions of the user about a suggestion |
| The rewriting of a text | `java/src/org/futo/inputmethod/latin/engine/transform/` | The operation that rewrites a text the user hands over, apart from the suggestions |
| The network guard | `java/src/org/futo/inputmethod/latin/network/` | The decision whether a request may leave the device, and the master switch of the process |
| The wiring | `java/src/org/futo/inputmethod/latin/engine/EngineWiring.kt` and `java/src/org/futo/inputmethod/latin/DictionaryFacilitatorImpl.java` | The connection between the engines and the suggestion strip |

## The engine layer

The package `java/src/org/futo/inputmethod/latin/engine/` holds the contract that every
suggestion backend implements, and nothing else.

* `SuggestEngine.kt` - the interface `SuggestEngine`: the stable `id`, the flag
  `requiresNetwork` and the single method `suspend fun suggest(request): List<SuggestionCandidate>`.
  An implementation must never throw: a failure yields an empty list.
* `SuggestRequest.kt` - the request `SuggestRequest` (the text, the position of the cursor,
  the language, the n-gram context, the handle of the proximity information, the limit, the
  deadline in milliseconds) and the class `PointerCoordinates` with the samples of a gesture.
  `PointerCoordinates.of` cuts the four arrays to their common length.
* `SuggestionCandidate.kt` - the answer `SuggestionCandidate` and the enum `CandidateSource`
  with the three values `LOCAL_DICTIONARY`, `LOCAL_LM` and `REMOTE`.
* `EngineRegistry.kt` - the object `EngineRegistry`: `register`, `unregister`, `all`,
  `get`. Registering an engine again with the same id replaces the previous one.
* `ProviderSettings.kt` - the enum `ProviderType` and the object `ProviderSettings`, which
  holds every settings key of the constructor.
* `ModelPackageManifest.kt` - the data class `ModelPackageManifest`, the manifest of a
  downloadable model package.
* `impl/LocalDictionaryEngine.kt` - the adapter of the native dictionary, id `local_dictionary`.
* `impl/LocalLmEngine.kt` - the adapter of the native language model, id `local_lm`. It needs
  the seams `LmSuggestionSource` and `UserDictionarySource`, because `LanguageModel` is a
  final class and cannot be substituted in a unit test.

The layer must not open a connection, must not read the settings of the keyboard on its own and
must not touch the suggestion strip. The only thing it does with the outside world is the call of
the engine that the wiring asks.

## The provider

The package `java/src/org/futo/inputmethod/latin/engine/provider/` owns everything that talks to
the external server.

* `ProviderModels.kt` - the snapshot `ProviderConfig` of the settings of one request, the
  seam `ProviderSettingsSource` with its production implementation
  `ContextProviderSettingsSource`, the value objects `ProviderHttpRequest` and
  `ProviderHttpResponse`, the logging seam `ProviderLogger` and the JSON helpers
  `ProviderJson.buildChatCompletionBody` and `ProviderJson.parseChatCompletionContent`.
* `ProviderEndpoint.kt` - the object `ProviderEndpoint`, the ONLY implementation of the rule of
  the endpoint. `ProviderEndpoint.check` returns a `Verdict`: `ALLOWED`, `EMPTY`,
  `NO_SCHEME`, `EMPTY_HOST`, `UNSUPPORTED_SCHEME` or `INSECURE`. `https` is allowed for any
  host; a plain `http` is allowed only towards a loopback host; an url without a scheme or
  without a host is refused. `ProviderEndpoint.v1Url` adds the optional `/v1` segment.
* `RemoteProviderEngine.kt` - the engine `RemoteProviderEngine`, id `remote`. It speaks the
  OpenAI-compatible chat-completions protocol. The types it accepts are
  `RemoteProviderEngine.SUPPORTED_PROVIDER_TYPES`: `OPENAI_COMPATIBLE`, `OLLAMA`,
  `LLAMACPP_SERVER` and `CUSTOM`. The type `off` and any unknown type disable the provider,
  whatever the flag `enabled` says. The URL is `<base>/v1/chat/completions`; the segment
  `/v1` is never added twice. The request is a `POST` whose body is the chat completion and
  whose only secret is the header `Authorization: Bearer <key>`. The redirects are not followed.
  The answer is turned into candidates by `toCandidates`: the words are split, the duplicates
  are dropped and the score decreases with the rank.
* `ProviderHttpClient.kt` - the seam `ProviderHttpTransport`, the object `ProviderHttpClient`
  (the limit `MAX_RESPONSE_BYTES` of one megabyte) and the production transport
  `UrlConnectionProviderTransport`. The transport asks the policy before it opens the
  connection, so no name resolution and no socket happen when the keyboard works offline.
* `ProviderExceptions.kt` - the failures of the provider: `ProviderTimeoutException`,
  `ProviderHttpException`, `ProviderTransportException`, `ProviderResponseException`,
  `ProviderResponseTooLargeException` and `ProviderConfigurationException`. None of them
  carries the API key, the request body or the response body.
* `ProviderRequestLog.kt` - the journal of the requests: the value class
  `ProviderRequestLogEntry` and the object `ProviderRequestLog`. The journal is a ring buffer
  in the memory of the process; the setting `ai_provider_log_write_content` decides whether the
  content of the requests and of the answers is kept: the engine reads it with the settings of the
  request and hands it over to `ProviderRequestLog.record`. That argument is the ONE place that
  decides what the journal keeps: the tree holds no copy of the setting in the process, so there is
  nothing that can disagree with the setting of the user.

The layer must not decide that a request is allowed: it asks the `NetworkPolicy` of the
application. It must not write anything into the suggestion strip: it returns candidates.

## The rewriting of a text

The package `java/src/org/futo/inputmethod/latin/engine/transform/` owns the operation that rewrites
a text the user hands over. It is a separate operation and not a suggestion: it never touches the
suggestion strip and it never sees the context of the keyboard.

* `TextTransformEngine.kt` - the interface `TextTransformEngine`: the id of the engine, whether it
  needs the network and the call `transform`.
* `TextTransformRequest.kt` - the value class `TextTransformRequest` and the enum `TransformKind`
  (`FIX`, `REPHRASE`, `TRANSLATE`, `SHORTEN`, `EXPAND`, `CUSTOM`). The request carries the text of
  the user, the kind of the operation and, when the kind needs them, the target language and the
  instruction. There is no field for the context of the keyboard.
* `TextTransformResult.kt` - the value class `TextTransformResult`: the original text, the text
  after the operation, up to three alternatives, the id of the engine and the flag `changed`.
* `RemoteTransformEngine.kt` - the class `RemoteTransformEngine`, the implementation over the
  network. It reuses the transport, the JSON, the rule of the endpoint, the settings and the policy
  of the provider: there is no second HTTP client and no second rule of the endpoint. The refusals
  (the offline mode, a disabled provider, an unknown type of provider, a refused endpoint, a
  custom rewriting without an instruction, a translation without a target language) happen before
  the transport is called. An error, a timeout and an answer that cannot be read give the original
  text back and no failure reaches the caller.

Only the text of the user and the kind of the operation leave the device.

## The recognition of the speech on the server of the user

The voice input of the keyboard recognizes the speech in one of two places: on the device (the
Whisper model of the keyboard or a model package of the user) or on a server of the user. The
choice belongs to the screen "Voice input model", and the two modes are two implementations of
one seam, `RemoteTranscriber`.

The layers of the feature:

- `voiceinput-shared/.../types/TranscriptionPolicy.kt` decides WHO recognizes the speech (the
  device or the server). It is a pure function: it knows the mode and the state of the server,
  and it does not decide on its own;
- `voiceinput-shared/.../types/VoiceDeliveryPolicy.kt` decides WHAT is delivered to the
  listener. It is a pure function as well, and its promise is frozen by the contract of the
  wave 12: the voice input NEVER stays silent. The server answered -> the text is delivered;
  the server failed and a local model exists -> the device takes the VERY SAME samples of the
  recorder (no second recording, no copy of the floats); the server failed and there is no
  local model -> the failure is delivered to the listener;
- `voiceinput-shared/.../AudioRecognizer.kt` (`runModel()`) asks the policy and executes the
  plan. The samples of the recorder are sliced exactly once, and that promise is pinned by a
  test that counts the real call sites in the bytecode of the recognizer;
- `java/src/org/futo/inputmethod/latin/engine/asr/AsrServerClient.kt` talks to the server of
  the user: it lists the models of the server (`GET {base}/v1/models`) and
  `java/src/org/futo/inputmethod/latin/engine/asr/AsrTranscriber.kt` sends the transcription
  (`POST {base}/v1/audio/transcriptions`, a `multipart/form-data` body with the WAV of the
  speech, the model of the user and, when the user gave one, the language; the answer is a
  JSON object with the field `text`). The deadline of the server is the frozen key
  `asr_server_timeout_ms` (20000 ms by default), and a request that was NOT sent is `Refused`,
  never `Failed`;
- `java/src/org/futo/inputmethod/latin/uix/settings/pages/voiceinput/` holds the screen, the
  store of the settings (`asr_mode`, `asr_server_base_url`, `asr_server_api_key`,
  `asr_server_model`, `asr_server_timeout_ms`) and the view model. The tip of the screen is a
  pure function (`AsrUiState.tipRes()`): the screen says that the speech is recognized on your
  own server ONLY when the server answered;
- `java/src/org/futo/inputmethod/latin/network/HttpTransportRules.kt` and
  `java/src/org/futo/inputmethod/latin/engine/provider/ProviderEndpoint.kt` hold the rules of the
  transport: the key of the user travels only in the header `Authorization`, the plain http is
  allowed only towards the loopback, and the master switch of the network refuses every
  request before the socket is opened.

### The configuration of the network security of the application

The platform of Android forbids the plain http for every application that targets API 28 or
higher, unless the application declares a configuration of the network security. The fork
declares one: `java/res/xml/network_security_config.xml`. The base configuration forbids the
clear text, and exactly ONE domain configuration allows it, for the hosts of the rule of the
endpoint (`localhost`, `127.0.0.1` and the two forms of the IPv6 loopback). The rule of the
engine does not change: the plain http towards any other host is refused before the socket is
opened.
## The model packages

The package `java/src/org/futo/inputmethod/latin/engine/models/` owns the packages of the models
that the user installs.

* `ModelPackage.kt` - the value class `ModelPackage`: the manifest, the absolute path of the
  payload and the flag `installed`.
* `ModelPackageValidator.kt` - the object `ModelPackageValidator`. `parseAndValidate` reads a
  JSON document and returns a `ModelPackageValidation`. The known fields are
  `ModelPackageValidator.KNOWN_FIELDS` and the accepted features are
  `ModelPackageValidator.SUPPORTED_FEATURES`; an unknown field is a warning, an unsupported
  feature is an error.
* `ModelPackageDownloader.kt` - the class `ModelPackageDownloader`. It downloads a payload into
  a temporary file that lives in the root of the storage, compares its sha256 with the manifest
  and only then moves it to its final name; the manifest is moved last, so a directory without a
  manifest is never read as an installed package. An interrupted download is continued with a
  `Range` request. The transport is the seam `ModelPackageTransport`, the production
  implementation is `UrlConnectionModelPackageTransport`. The registry of the installed packages
  is read by `installedPackages` and `installedPackagesForLanguage`.

The layer must not decide which model a language uses: that is the setting
`lmModelsByLanguage` of the product and the resolver `xlm/InstalledModelResolver.kt`. It must
not touch the network when the keyboard works offline: the downloader asks the policy of the
application.

## The fusion

The package `java/src/org/futo/inputmethod/latin/engine/fusion/` owns the comparison of the
candidates of several sources.

* `SuggestionFusion.kt` - the object `SuggestionFusion`. `SuggestionFusion.fuse` takes the
  candidates grouped by source, the `FusionPolicy` and a limit. The scores of a source are
  normalized to 0..1 before the comparison, so that the best KEPT candidate of a source gets 1
  and the order inside a source is preserved. A word that several engines propose becomes one
  candidate whose score is the sum of the weighted normalized scores of its contributors; the
  source of the result is the contributor with the greatest weighted contribution. The
  priority at an equal score is `REMOTE`, then `LOCAL_LM`, then `LOCAL_DICTIONARY`
  (`SuggestionFusion.priorityOf`).
* `FusionPolicy.kt` - the value class `FusionPolicy` with `minScore` and `sourceWeights`,
  and the policy `FusionPolicy.DEFAULT`.

The layer is a pure function: no Android class, no state, no file. It must not read the settings
and it must not know which engine produced a candidate, only which source it belongs to.

## The policy

The package `java/src/org/futo/inputmethod/latin/engine/policy/` owns the parameters of the
correction.

* `PolicyParams.kt` - the value class `PolicyParams` with the five parameters:
  `autocorrectThreshold`, `relativeRatio`, `minContextLen`, `personalWeight` and
  `enableLocalLm`. `PolicyParams.applyTo` writes them into the option vector of
  `common/src/org/futo/inputmethod/latin/common/NativeSuggestOptions.java`, the floating point
  ones as fixed point values in thousandths.
  `PolicyParams.applyPolicyTo` is the call of the product: it is called by
  `java/src/org/futo/inputmethod/latin/BinaryDictionary.java`, which writes the parameters into
  the session of the native call.
  The values are read through the seam `PolicySettingsSource`; the production implementation is
  `SettingsKeyPolicySettingsSource` over the reader `DataStorePolicySettingsReader`, which
  reads the frozen keys of `ProviderSettings`. The per-language override of the threshold is
  `ProviderSettings.AutocorrectThresholdOverrides`, a JSON object such as
  `{"en": 4.5, "de": 3.8}`.

The layer must not decide the value of a parameter itself: it reads the frozen keys. It must not
write the options of the native code anywhere else: the option vector is written in one place.

## The quality counters

The package `java/src/org/futo/inputmethod/latin/engine/quality/` owns the counters of the
decisions of the user.

* `SuggestionQualityStore.kt` - the class `SuggestionQualityStore` and the value classes
  `LanguageQualityCounters`, `QualityTotals` and `QualityReport`. The store counts three
  decisions per language: `recordAccepted` (the user took the suggestion), `recordRejected`
  (the user dismissed it) and `recordCorrected` (the user typed another text instead). The
  counters live in the memory of the process; they are never written to a file and never sent
  anywhere. The store keeps at most `SuggestionQualityStore.DEFAULT_MAX_LANGUAGES` (64)
  languages; the decisions that do not fit are counted as `QualityTotals.unattributed`, so the
  totals always agree with the sum of the counters. The export is `exportJson`: a JSON string
  with the counters and the codes of the languages, and nothing else.

The layer must not receive the text of the user: it only receives the code of a language. It must
not write a file and it must not send anything.

## The network guard

The package `java/src/org/futo/inputmethod/latin/network/` owns the decision whether a request
may leave the device.

* `NetworkPolicy.kt` - the interface `NetworkPolicy` (`isNetworkAllowed` and
  `blockedReason`), the class `OfflineOnlyNetworkPolicy` that follows the master switch, and
  the object `NetworkSwitch`, which HOLDS the state of the master switch for the whole
  process. The switch is the frozen key `offline_only` (`ProviderSettings.OfflineOnly`).
  `NetworkSwitch.setOfflineOnly` publishes the state and it has exactly ONE caller, the
  publisher (`engine/OfflineSwitchPublisher.kt`); `NetworkSwitch.policy` returns a policy
  that reads the state again when it is asked, so the switch can be turned on while the
  application runs.
* `OfflineGuard.kt` - the object `OfflineGuard`: the single point where the application decides
  whether a network request may be made. `OfflineGuard.isAllowed` asks the policy,
  `OfflineGuard.policyOf(context)` reads the setting and returns the policy of it (it writes
  nothing), and
  `OfflineGuard.runIfAllowed` runs a request or throws `OfflineBlockedException`.
* `engine/OfflineSwitchPublisher.kt` - the object `OfflineSwitchPublisher`: it publishes the state
  of the master switch when the PROCESS starts. `LatinIME.onCreate()` calls it right after
  `DataStoreHelper.init(this)`, so a stored `offline_only = true` reaches `NetworkSwitch` before
  the first connection of the process and not only after a path that reads the setting has run.
  The publication is best effort: a reader that throws leaves the published state as it is and
  the failure does not reach the caller.

The upstream network stack was changed to obey the same switch:
`java/src/org/futo/inputmethod/latin/network/HttpUrlConnectionBuilder.java` refuses to build a
connection when `NetworkSwitch.isNetworkAllowed()` is false, and
`java/src/org/futo/inputmethod/updates/UpdateChecking.kt` returns no result when the setting
`offline_only` is on.

The layer must not decide WHICH request is made: it only decides whether a request may leave the
device. There is one master switch, and it is read from the frozen key.

## The wiring into the suggestion path

* `engine/EngineWiring.kt` - the object `EngineWiring`. It publishes the engines in
  `EngineRegistry`, it holds the settings source and the network policy of the application, it
  builds the request of the engines and it merges the candidates.
* `java/src/org/futo/inputmethod/latin/DictionaryFacilitatorImpl.java` - the method
  `getSuggestionResults` (line 843). Its last block (lines 923 to 953) builds the context of
  the request, calls the wiring and adds the remote suggestions to the result.

The wiring is inert until it is configured. `EngineWiring.ensureConfigured` configures it with
the production parts: the settings source `DataStoreProviderSettingsSource` (which reads the
frozen keys with `DataStoreHelper.getSetting`), the policy `OfflineOnlyNetworkPolicy` and the
engine `RemoteProviderEngine`. The configuration never fails: a broken configuration leaves the
local suggestions untouched.

The values of a request travel with the request: they are carried by
`EngineWiring.RequestContext`, which the caller builds for its own request
(`composedData`, `settingsValuesForSuggestion`, `sessionId`, `locale` and `weightForLocale`).
`EngineWiring.registerLocalEngines(dictionary, context)` publishes the engine of the local
dictionary built FOR that request: it captures the values of the context and keeps them.
There is no global holder of these values, so two overlapping requests never read the values
of each other.

## The order of a request

1. **The local path computes the local suggestions.** `getSuggestionResults` asks the swipe
   decoder, then the dictionary of every group, and the local language model merges its own
   results into them. These local suggestions are the INPUT of the merge of the wiring.
2. **The composed data is handed over.** The caller builds the context of the request with
   the composed data, the settings of the suggestion, the session, the weight of the dictionary
   of the locale and the language of the locale.
3. **The request of the engines is built.** `EngineWiring.requestOf` fills a `SuggestRequest`:
   the text is `composedData.mTypedWord`, the position of the cursor is its length, the language
   is the language of the locale, the limit is `SuggestedWords.MAX_SUGGESTIONS`, the deadline is
   the timeout of the provider (`EngineWiring.providerTimeoutMs`), and the geometry is the
   samples of the pointers of the composed data (`EngineWiring.geometryOf`). The geometry stays
   inside the device: the body of the request to the provider carries the words of the context
   and nothing else.
4. **The wiring asks which engines it may consult.** `EngineWiring.remoteCandidates` calls
   `ensureConfigured`, reads the configuration once and applies the three refusals of
   `EngineWiring.isRemoteAllowed`: the type must not be `off`, the flag `enabled` must be
   true and the flag `offlineOnly` must be false. Then `OfflineGuard.isAllowed` asks the policy
   of the application. The wiring writes nothing into the state of the process: the publisher
   owns it. The check happens BEFORE the engine is called, so no connection is opened when the
   provider is off or when the keyboard works offline.
5. **The call of the network engine is bounded.** The bound is
   `EngineWiring.effectiveBoundMs`: the deadline of the request wins over the timeout of the
   provider, and a deadline that is not given means that the timeout of the provider is the
   bound. `EngineWiring.isMainThread` refuses to wait on the user interface thread. The engine
   runs on the background scope of the wiring and the caller waits for it with
   `EngineWiring.awaitRemote`: the result either arrives inside the bound or it is dropped and
   the work of the engine is cancelled. A failure of the engine degrades to "no remote candidate":
   the local suggestions are never lost and no exception reaches the caller.
6. **The candidates are merged.** `EngineWiring.mergeOutcome` turns the local suggestions into
   candidates of the fusion (a suggestion that came from the transformer is a `LOCAL_LM`
   candidate, the others are `LOCAL_DICTIONARY` candidates) and adds the candidates of the
   network to the group of their source. `SuggestionFusion.fuse` normalizes the scores of every
   source, merges the words that several sources propose and ranks the result. The words that the
   local suggestions do not have are taken from the fused list, at most `SuggestedWords.
   MAX_SUGGESTIONS` of them. The score of a new suggestion is the fused score, relative to the
   greatest score of the local suggestions. The local suggestions keep their order, their score,
   their kind and their flags: the merge never touches them.
7. **The result is returned.** The product takes only the NEW words of the network
   (`EngineWiring.mergeRemote`) and adds them to `suggestionResults` and to
   `suggestionResults.mRawSuggestions`. The tree of the suggestions is sorted by the score and it
   holds 40 words, so a new word takes the place that its score gives it. When the local
   suggestions already fill the strip, the new words are dropped: a local word is never pushed out
   of it. The function `EngineWiring.merge`, which would insert the new words into the order of
   the strip, is not called by the product.

The local candidates are never counted twice: the merge NEVER queries the local engines. The
candidates of the local language model reach the merge through the local suggestions of the
facilitator, the way they always did.

## The frozen contract

Two documents hold the contract:

* `java/src/org/futo/inputmethod/latin/engine/ProviderSettings.kt` - the keys of the settings of
  the constructor. Every key of the project lives in that object, so that two tasks never
  introduce competing keys.
* `docs/parallel/contracts.md` - the shapes of the engine API, the table of the settings keys,
  the format of the manifest of a model package, the indices of the native option vector and the
  semantics that the shapes alone do not carry (the scale of the scores, the deadline, the rule
  of the base URL, the storage of the packages, the value of `lmModelsByLanguage`, the geometry
  of the gesture, the bounded wait of the network engine).

**The contract is frozen.** A change of it is a separate task: the new shape lands in
`docs/parallel/contracts.md` first, and the dependent tasks start afterwards.

## The points of extension

### A new engine

1. Implement `SuggestEngine` (in `engine/impl/`, the convention of the existing engines). The
   contract is frozen: `id`, `requiresNetwork` and `suspend fun suggest(request)`. The
   implementation must never throw.
2. Publish it with `EngineWiring.registerEngine(engine)`, which calls
   `EngineRegistry.register`.
3. To let its candidates reach the strip, the merge has to know the source of the candidates.
   `EngineWiring.mergeOutcome` groups them by `CandidateSource`, and `CandidateSource` is
   frozen with its three values. A fourth source is a change of the frozen contract, and
   therefore a separate task.
4. A network engine is consulted through `EngineWiring.remoteCandidates`, which holds exactly
   ONE engine in the field `remoteEngine` and bounds the call of it. A second network engine
   needs a change of the wiring, not of the frozen contract.

### A new provider

1. The type of the provider is frozen: the enum `ProviderType` in `ProviderSettings.kt`. The
   types that reach a server are the ones of `RemoteProviderEngine.SUPPORTED_PROVIDER_TYPES`. A
   new type is a change of the frozen contract, and therefore a separate task.
2. A different HTTP stack is injected through the seam `ProviderHttpTransport` of the
   constructor of `RemoteProviderEngine` (the default is `ProviderHttpClient.defaultTransport`).
   The transport must ask the policy before it opens the connection, the way
   `UrlConnectionProviderTransport.execute` does.
3. The rule of the endpoint has ONE implementation, `ProviderEndpoint`. The screen
   (`ProviderViewModel.isEndpointAllowed`) and the engine ask it, so the two cannot disagree.
   A new rule is a change of that object.
4. A new field of the provider is a new key in `ProviderSettings`, and the table of
   `docs/parallel/contracts.md` has to be updated in the same task.

### A new model package

The format of the manifest is frozen: `ModelPackageValidator.KNOWN_FIELDS` and
`ModelPackageValidator.SUPPORTED_FEATURES`. A new field or a new feature is a change of the
frozen contract.

### A new correction parameter

A new parameter of the correction is a field of `PolicyParams`, an option of the vector of
`common/src/org/futo/inputmethod/latin/common/NativeSuggestOptions.java` and a line of the
native header `native/jni/src/suggest/core/suggest_options.h`. The indices of the vector are
frozen in `docs/parallel/contracts.md` (5 to 9).
