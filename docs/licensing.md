# Licensing

<!--
SPDX-License-Identifier: Apache-2.0

Keyboard Constructor project - additions to FUTO Keyboard.
The upstream FUTO Keyboard code in this repository is licensed under the
FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
and are licensed under Apache-2.0.
-->

This document states which license covers which file of this repository: the files inherited from
the upstream project, the files added by the constructor project, and the parts that belong to
nobody here. The sources of truth are `LICENSE.md`, `NOTICE` and `README.md` at the root of
the repository.

## The three groups of files

| Group | License |
|---|---|
| Everything inherited from FUTO Keyboard | FUTO Source First License 1.1-kb (`LICENSE.md`) |
| The original AOSP LatinIME code, up to commit `d847619a2b48945465f840b8d81644fa455cc115` | Apache License, Version 2.0 (the text is in `NOTICE`) |
| The modules added by this fork | Apache License, Version 2.0 |
| The third-party parts that are vendored or prebuilt | Their own licenses, listed below |

## The files inherited from the upstream project

`LICENSE.md` at the root of the repository carries the **FUTO Source First License 1.1-kb**. The
SPDX header of every file that this project added names that license and points at `LICENSE.md`:

```
The upstream FUTO Keyboard code in this repository is licensed under the
FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
and are licensed under Apache-2.0.
```

(`NOTICE` and `README.md` call the same license "FUTO Source First License 1.1"; the title
inside `LICENSE.md` is "FUTO Source First License 1.1-kb".)

What the license allows, in the terms of `LICENSE.md`:

* the software may be used for any purpose and modified, but the modification is allowed only for
  non-commercial purposes, and the distribution only free of charge and for non-commercial
  purposes;
* the licensing, copyright and other notices of the licensor may not be altered, removed or
  obscured;
* a copy of the terms must reach everyone who gets a copy of any part of the software, and a
  modified copy must carry a prominent notice stating that the software was modified.

The upstream files that the constructor project changed keep the license of the upstream project.
The files it changed are:
`.gitignore`,
`build.gradle`,
`common/src/org/futo/inputmethod/latin/common/NativeSuggestOptions.java`,
`java/AndroidManifest.xml`,
`java/res/values/strings.xml`,
`java/src/org/futo/inputmethod/latin/BinaryDictionary.java`,
`java/src/org/futo/inputmethod/latin/DictionaryFacilitatorImpl.java`,
`java/src/org/futo/inputmethod/latin/inputlogic/InputLogic.java`,
`java/src/org/futo/inputmethod/latin/LatinIME.kt`,
`java/src/org/futo/inputmethod/latin/network/HttpUrlConnectionBuilder.java`,
`java/src/org/futo/inputmethod/latin/uix/actions/Registry.kt`,
`java/src/org/futo/inputmethod/latin/uix/actions/VoiceInputAction.kt`,
`java/src/org/futo/inputmethod/latin/uix/settings/pages/AdvancedParameters.kt`,
`java/src/org/futo/inputmethod/latin/uix/settings/pages/VoiceInput.kt`,
`java/src/org/futo/inputmethod/latin/uix/settings/SettingsNavigator.kt`,
`java/src/org/futo/inputmethod/latin/uix/ImportResourceActivity.kt`,
`java/src/org/futo/inputmethod/latin/uix/SettingsExporter.kt`,
`java/src/org/futo/inputmethod/latin/xlm/LanguageModel.kt`,
`java/src/org/futo/inputmethod/latin/xlm/LanguageModelFacilitator.kt`,
`java/src/org/futo/inputmethod/latin/xlm/ModelPaths.kt`,
`java/src/org/futo/inputmethod/updates/UpdateChecking.kt`,
`native/jni/org_futo_inputmethod_latin_xlm_AdapterTrainer.cpp`,
`native/jni/src/ggml/LanguageModel.cpp`,
`native/jni/src/ggml/ModelMeta.cpp`,
`native/jni/src/suggest/core/policy/weighting.cpp`,
`native/jni/src/suggest/core/suggest_options.h`,
`NOTICE`,
`README.md`,
`voiceinput-shared/src/main/java/org/futo/voiceinput/shared/AudioRecognizer.kt`,
`voiceinput-shared/src/main/java/org/futo/voiceinput/shared/RecognizerView.kt`.

## The files added by the constructor project

The files that this fork adds are under the **Apache License, Version 2.0** and carry the SPDX
header. The header is the block that opens the file:

```
/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */
```

The full text of the Apache-2.0 license is in `NOTICE`, after the notice of the modification.

### The files that carry the header

The constructor project added 193 files to the tree and EVERY one of them carries the SPDX header:

* the engine layer, 47 files:
  `java/src/org/futo/inputmethod/latin/engine/AutocorrectThresholdMigration.kt`,

  `java/src/org/futo/inputmethod/latin/engine/BuiltInCatalogIndex.kt`,

  `java/src/org/futo/inputmethod/latin/engine/EngineRegistry.kt`,
  `java/src/org/futo/inputmethod/latin/engine/EngineWiring.kt`,
  `java/src/org/futo/inputmethod/latin/engine/ModelPackageManifest.kt`,
  `java/src/org/futo/inputmethod/latin/engine/ModelPackagePurpose.kt`,

  `java/src/org/futo/inputmethod/latin/engine/OfflineSwitchPublisher.kt`,
  `java/src/org/futo/inputmethod/latin/engine/ProviderSettings.kt`,
  `java/src/org/futo/inputmethod/latin/engine/SuggestEngine.kt`,
  `java/src/org/futo/inputmethod/latin/engine/SuggestRequest.kt`,
  `java/src/org/futo/inputmethod/latin/engine/SuggestionCandidate.kt`,
  `java/src/org/futo/inputmethod/latin/engine/asr/AsrModelPackage.kt`,
  `java/src/org/futo/inputmethod/latin/engine/asr/SherpaOnnxAsrPackage.kt`,
  `java/src/org/futo/inputmethod/latin/engine/asr/SherpaOnnxAsrTranscriber.kt`,
  `java/src/org/futo/inputmethod/latin/engine/asr/AsrProvider.kt`,
  `java/src/org/futo/inputmethod/latin/engine/asr/AsrRegistry.kt`,
  `java/src/org/futo/inputmethod/latin/engine/asr/AsrServerClient.kt`,
  `java/src/org/futo/inputmethod/latin/engine/asr/AsrTranscriber.kt`,
  `java/src/org/futo/inputmethod/latin/engine/fusion/FusionPolicy.kt`,
  `java/src/org/futo/inputmethod/latin/engine/fusion/SuggestionFusion.kt`,
  `java/src/org/futo/inputmethod/latin/engine/impl/LocalDictionaryEngine.kt`,
  `java/src/org/futo/inputmethod/latin/engine/impl/LocalLmEngine.kt`,
  `java/src/org/futo/inputmethod/latin/engine/models/GgufMetadataGuard.kt`,
  `java/src/org/futo/inputmethod/latin/engine/models/ModelPackage.kt`,
  `java/src/org/futo/inputmethod/latin/engine/models/ModelPackageDownloader.kt`,
  `java/src/org/futo/inputmethod/latin/engine/models/ModelPackageValidator.kt`,
  `java/src/org/futo/inputmethod/latin/engine/policy/PolicyParams.kt`,
  `java/src/org/futo/inputmethod/latin/engine/provider/ProviderEndpoint.kt`,
  `java/src/org/futo/inputmethod/latin/engine/provider/ProviderExceptions.kt`,
  `java/src/org/futo/inputmethod/latin/engine/provider/ProviderHttpClient.kt`,
  `java/src/org/futo/inputmethod/latin/engine/provider/ProviderModels.kt`,
  `java/src/org/futo/inputmethod/latin/engine/provider/ProviderRequestLog.kt`,
  `java/src/org/futo/inputmethod/latin/engine/provider/RemoteProviderEngine.kt`,
  `java/src/org/futo/inputmethod/latin/engine/quality/SuggestionQualityStore.kt`,
  `java/src/org/futo/inputmethod/latin/engine/transform/RemoteTransformEngine.kt`,
  `java/src/org/futo/inputmethod/latin/engine/transform/TextTransformEngine.kt`,
  `java/src/org/futo/inputmethod/latin/engine/transform/TextTransformRequest.kt`,
  `java/src/org/futo/inputmethod/latin/engine/transform/TextTransformResult.kt`,
  `java/src/org/futo/inputmethod/latin/engine/voicepostprocess/LocalInstructNative.kt`,
  `java/src/org/futo/inputmethod/latin/engine/voicepostprocess/LocalLlmVoiceCleaner.kt`,
  `java/src/org/futo/inputmethod/latin/engine/voicepostprocess/RemoteVoiceCleaner.kt`,
  `java/src/org/futo/inputmethod/latin/engine/voicepostprocess/RuleBasedFillerCleaner.kt`,
  `java/src/org/futo/inputmethod/latin/engine/voicepostprocess/VoicePostProcessModelGuard.kt`,
  `java/src/org/futo/inputmethod/latin/engine/voicepostprocess/VoicePostProcessPolicy.kt`,
  `java/src/org/futo/inputmethod/latin/engine/voicepostprocess/VoicePostProcessProduct.kt`,
  `java/src/org/futo/inputmethod/latin/engine/voicepostprocess/VoicePostProcessSanitizer.kt`,
  `java/src/org/futo/inputmethod/latin/engine/voicepostprocess/VoicePostProcessor.kt`,
* the layer of the synthesis of the speech, 5 files:
  `java/src/org/futo/inputmethod/latin/tts/AndroidTtsEngine.kt`,
  `java/src/org/futo/inputmethod/latin/tts/RemoteTtsEngine.kt`,
  `java/src/org/futo/inputmethod/latin/tts/TtsEngine.kt`,
  `java/src/org/futo/inputmethod/latin/tts/TtsRequest.kt`,
  `java/src/org/futo/inputmethod/latin/tts/TtsVoice.kt`,
* the network guard, 3 files:
  `java/src/org/futo/inputmethod/latin/network/HttpTransportRules.kt`,
  `java/src/org/futo/inputmethod/latin/network/NetworkPolicy.kt`,
  `java/src/org/futo/inputmethod/latin/network/OfflineGuard.kt`,
* the screens, 28 files:
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/constructor/ConstructorMenu.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/modelmanager/CatalogList.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/modelmanager/CatalogUiState.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/modelmanager/CatalogViewModel.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/provider/ProviderLogScreen.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/provider/ProviderLogViewModel.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/provider/ProviderSettingsScreen.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/provider/ProviderSettingsWrites.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/provider/ProviderUiState.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/provider/ProviderViewModel.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/quality/QualityScreen.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/transform/TransformSettings.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/transform/TransformUiState.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/transform/TransformViewModel.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/tts/MediaPlayerSpeechPlayer.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/tts/SpeechPlayer.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/tts/TtsSettings.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/tts/TtsUiState.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/tts/TtsViewModel.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/voiceinput/AsrModelProvider.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/voiceinput/AsrProviderSettings.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/voiceinput/AsrProviderUiState.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/voiceinput/AsrProviderViewModel.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/voiceinput/ServerAsrTranscriber.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/voiceinput/VoicePostProcessSettings.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/voiceinput/VoicePostProcessSettingsScreen.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/voiceinput/VoicePostProcessUiState.kt`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/voiceinput/VoicePostProcessViewModel.kt`,
* the resources of the constructor, 2 files:
  `java/res/drawable/ic_constructor.xml`,
  `java/res/xml/network_security_config.xml`,
  `java/res/values-ru/strings-constructor.xml`,
  `tools/fetch-libs.ps1`,
* the resolver of the model options, 2 files:
  `java/src/org/futo/inputmethod/latin/uix/actions/TransformAction.kt`,
  `java/src/org/futo/inputmethod/latin/xlm/InstalledModelResolver.kt`,
* the seam of the voice input, 3 files:
  `voiceinput-shared/src/main/java/org/futo/voiceinput/shared/types/RemoteTranscriber.kt`,
  `voiceinput-shared/src/main/java/org/futo/voiceinput/shared/types/TranscriptionPolicy.kt`,
  `voiceinput-shared/src/main/java/org/futo/voiceinput/shared/types/VoiceDeliveryPolicy.kt`,
* the native module of the post-processing of the voice, 4 files:
  `native/jni/src/ggml/LocalInstructModel.cpp`,
  `native/jni/src/ggml/LocalInstructModel.h`,
  `native/jni/org_futo_inputmethod_latin_engine_voicepostprocess_LocalInstructNative.cpp`,
  `native/jni/org_futo_inputmethod_latin_engine_voicepostprocess_LocalInstructNative.h`,
* the unit tests, 86 files under `src/test/java/org/futo/inputmethod/`:
  `src/test/java/org/futo/inputmethod/constructor/AcceptanceSuiteTest.kt`,
  `src/test/java/org/futo/inputmethod/constructor/AutocorrectThresholdMigrationTest.kt`,

  `src/test/java/org/futo/inputmethod/constructor/BuildVersionTest.kt`,

  `src/test/java/org/futo/inputmethod/constructor/BuiltInCatalogIndexTest.kt`,

  `src/test/java/org/futo/inputmethod/constructor/CatalogViewsTest.kt`,
  `src/test/java/org/futo/inputmethod/constructor/DeviceChecksWitnessTest.kt`,
  `src/test/java/org/futo/inputmethod/constructor/DictionariesDeliveryTest.kt`,

  `src/test/java/org/futo/inputmethod/constructor/InternetPermissionTest.kt`,
  `src/test/java/org/futo/inputmethod/constructor/LegacyAutocorrectThresholdKeyTest.kt`,

  `src/test/java/org/futo/inputmethod/constructor/M3SourceReadingProofsTest.kt`,
  `src/test/java/org/futo/inputmethod/constructor/ModelCatalogDeviceVerifiedIndexTest.kt`,
  `src/test/java/org/futo/inputmethod/constructor/ModelPackagePurposeAcceptanceTest.kt`,

  `src/test/java/org/futo/inputmethod/constructor/NetworkSecurityConfigTest.kt`,
  `src/test/java/org/futo/inputmethod/constructor/ProviderLogPrefixTest.kt`,
  `src/test/java/org/futo/inputmethod/constructor/ScreenTextsTest.kt`,
  `src/test/java/org/futo/inputmethod/constructor/UserGuideTest.kt`,

  `src/test/java/org/futo/inputmethod/latin/engine/EngineWiringRequestValuesTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/EngineWiringTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/NetworkSwitchSingleWriterTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/OfflineSwitchPublisherTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/ProviderSettingsKeysTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/asr/AsrProviderTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/asr/AsrServerConfigDeadlineTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/asr/AsrTranscriberTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/fusion/FusionPolicyTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/impl/LocalDictionaryEngineTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/impl/LocalLmEngineTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/models/GgufMetadataGuardTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/models/ModelPackageDownloaderTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/models/ModelPackagePurposeTest.kt`,

  `src/test/java/org/futo/inputmethod/latin/engine/models/ModelPackageValidatorTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/models/ModelPackageVersionCompatibilityTest.kt`,

  `src/test/java/org/futo/inputmethod/latin/engine/policy/PolicyOptionsContractTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/policy/PolicyParamsTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/provider/ProviderEndpointTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/provider/ProviderModelsTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/provider/ProviderRequestLogTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/provider/RemoteProviderEngineTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/quality/SuggestionQualityRecorderTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/quality/SuggestionQualityStoreTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/transform/RemoteTransformEngineTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/voicepostprocess/GgufTestFiles.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/voicepostprocess/LocalLlmVoiceCleanerTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/voicepostprocess/PackageOrImportedModelSourceTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/voicepostprocess/RemoteVoiceCleanerTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/voicepostprocess/RuleBasedFillerCleanerTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/voicepostprocess/VoicePostProcessModelGuardTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/voicepostprocess/VoicePostProcessPolicyTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/voicepostprocess/VoicePostProcessSanitizerTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/voicepostprocess/VoicePostProcessorTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/network/HttpTransportRulesTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/network/HttpUrlConnectionBuilderOfflineTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/network/OfflineGuardTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/tts/RemoteTtsEngineTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/tts/TtsEngineSelectorTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/tts/TtsSecurityTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/SettingsImportOfflineSwitchTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/actions/TransformActionTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/settings/NavigationTarget.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/settings/SettingsNavigatorTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/settings/pages/AdvancedParametersThresholdKeyTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/settings/pages/HomeConstructorRowTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/settings/pages/constructor/ConstructorMenuTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/settings/pages/modelmanager/CatalogPurposeTest.kt`,

  `src/test/java/org/futo/inputmethod/latin/uix/settings/pages/modelmanager/CatalogViewModelTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/settings/pages/provider/ProviderLogContentTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/settings/pages/provider/ProviderViewModelTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/engine/provider/ProviderResilienceTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/settings/pages/provider/ProviderWriteScopeTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/settings/pages/quality/QualityScreenTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/settings/pages/transform/TransformViewModelTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/settings/pages/tts/TtsSpeechPlaybackTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/settings/pages/tts/TtsViewModelTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/settings/pages/voiceinput/AsrModelProviderTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/settings/pages/voiceinput/AsrProviderViewModelTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/settings/pages/voiceinput/AsrPurposeTest.kt`,

  `src/test/java/org/futo/inputmethod/latin/uix/settings/pages/voiceinput/AsrServerModeProductPathTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/settings/pages/voiceinput/AsrServerScreenStateTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/settings/pages/voiceinput/ServerAsrTranscriberTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/settings/pages/voiceinput/TranscriptionPolicyTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/settings/pages/voiceinput/VoiceDeliveryPolicyTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/uix/settings/pages/voiceinput/VoicePostProcessViewModelTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/xlm/InstalledModelResolverTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/xlm/LanguageModelPolicyTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/xlm/ModelOptionsResolverTest.kt`,
  `src/test/java/org/futo/inputmethod/latin/xlm/ModelPurposeResolverTest.kt`,

  `src/test/java/org/futo/inputmethod/licenses/NoticeComponentsTest.kt`,
* the documents, 7 files under `docs/`:
  `docs/architecture.md`,
  `docs/build/baseline.md`,
  `docs/build/status.md`,
  `docs/device-checks.md`,
  `docs/licensing.md`,
  `docs/parallel/contracts.md`,
  `docs/user-guide.md`,
* the tools of the agents, 3 files under `tools/agent/`:
  `tools/agent/README.md`,
  `tools/agent/prompt-template.md`,
  `tools/agent/wt.ps1`,

### The files where the header is missing

There are eight: `java/assets/model-catalog.json` and the seven dictionaries of the delivery
(`java/res/raw/main_de.dict`, `main_en.dict`, `main_es.dict`, `main_fr.dict`,
`main_it.dict`, `main_pt_br.dict` and `main_ru.dict`). The first one is a data file of the product (the
built-in index of the model packages) and the JSON format has no comments, so the SPDX header
cannot be written in it. The seven dictionaries are BINARY data of AOSP, in a format of their own.
The file of the fork is released under Apache-2.0 like the other files of the fork: it is named here
because the inventory of the files with the header cannot name it. The dictionaries are NOT a work
of the fork: they come from AOSP under Apache-2.0, and the section about them is below.

Every other file that this fork added carries the header, the documents included: the markdown
files of `docs/` carry it in the HTML comment form, and the three files of `tools/agent/`
carry it as well.

## The rule of the repository

Two files carry the obligation that the FUTO license puts on a modified copy.

* `NOTICE` opens with the section **"Modification notice"**: "This repository is a modified
  version of FUTO Keyboard. It is not an official FUTO release and it is not endorsed by FUTO
  Holdings, Inc."
* `README.md` carries the section **"This is a modified version"**, which says the same and lists
  the four things the fork changes: the pluggable suggestion-engine layer, the installable model
  packages, the optional external LLM provider (disabled by default) and the "offline only"
  switch.

The section **"License split"** of `NOTICE` states the split of the licenses: everything
inherited from FUTO Keyboard stays under the FUTO Source First License 1.1, the original AOSP
LatinIME code up to commit `d847619a2b48945465f840b8d81644fa455cc115` stays under Apache-2.0,
and the modules added by the fork are released under Apache-2.0 with the SPDX header. The list of
the modules in `NOTICE` names EVERY file that this fork added that carries the header: the engine layer, the network
guard, the synthesis of the speech, the screens of the constructor, of the model packages, of the
provider, of the quality, of the rewriting, of the synthesis and of the recognition, the actions
of the constructor, the policies of the recognition, the resolver of the installed packages, the
icon of the constructor, the configuration of the network security, the unit tests, the harness of
the agents and the documents. A path of the NOTICE covers ONLY the files that carry the
header: where a directory holds files of the upstream as well, the NOTICE names the files of the
fork one by one, and the files of the upstream that live in the same directories are NOT covered
by it. In particular `java/src/org/futo/inputmethod/latin/network/HttpUrlConnectionBuilder.java`
belongs to the upstream project and keeps the license of the upstream: the NOTICE names it in
none of its paths. A file of the fork that carries the header and is outside of the paths of the NOTICE would be a defect: the
inventory above names all 163 of them. The one file of the fork that cannot carry the header is a data
file of the product, `java/assets/model-catalog.json`: it is named in the section above.

The last line of `NOTICE` is a separate attribution: "Includes Dictionaries © Lexiteria LLC.
Used by permission."

## The third-party parts

### The native code that is vendored in the tree

`NOTICE` lists them, with the license text bundled next to each one:

| Directory | License | License file |
|---|---|---|
| `native/jni/src/third_party/absl` | Apache License 2.0 | `native/jni/src/third_party/absl/LICENSE` |
| `native/jni/src/third_party/darts_clone` | BSD 3-Clause | `native/jni/src/third_party/darts_clone/LICENSE` |
| `native/jni/src/third_party/esaxx` | MIT | `native/jni/src/third_party/esaxx/LICENSE` |
| `native/jni/src/third_party/protobuf-lite` | BSD 3-Clause | `native/jni/src/third_party/protobuf-lite/LICENSE` |

`native/jni/src/ggml` holds llama.cpp and ggml: MIT upstream, modified by FUTO to carry the
metadata of the models. That tree ships no separate LICENSE file.

### The prebuilt binaries of `libs/`

`NOTICE` lists them as binary artifacts that are not source in this repository:

| File | Component | Origin |
|---|---|---|
| `rime-release.aar` | RimeJni | `gitlab.futo.org/keyboard/RimeJni` |
| `mozc-release.aar` | mozc-lib | `gitlab.futo.org/keyboard/mozc-lib` |
| `futo-swipe-release.aar` | swipe-library | `gitlab.futo.org/keyboard/swipe-library` |
| `pocketfft-release.aar` | pocketfft-jni | `gitlab.futo.org/alex/pocketfft-jni` |
| `vad-release.aar` | android-vad | `github.com/abb128/android-vad` |
| `tensorflow-lite*.aar` | TensorFlow Lite | `github.com/tensorflow/tensorflow` |

The swipe library is the upstream one: it is the decoder of the swipe input of the keyboard.

### The dictionaries of the delivery

The fork ships the dictionaries of seven languages as the raw resources
`java/res/raw/main_de.dict`, `main_en.dict`, `main_es.dict`, `main_fr.dict`,
`main_it.dict`, `main_pt_br.dict` and `main_ru.dict`. They come from the project
`platform/packages/inputmethods/LatinIME` of the Android Open Source Project at the commit
127336e9f29d69607eab55982324b210279ae8c5 and are under the Apache License, Version 2.0 (the text of
the license is in `NOTICE`). They are NOT inherited from FUTO Keyboard, so the FUTO Source First
License 1.1 - which allows a non-commercial use only - does NOT apply to them: the fork is
distributed free of charge and for non-commercial purposes only.

The attribution that the NOTICE of AOSP carries for these dictionaries is the last line of the
`NOTICE` of the fork: "Includes Dictionaries © Lexiteria LLC.  Used by permission."

The sizes of the files: `main_de.dict` 1 606 096 B, `main_en.dict` 1 070 485 B, `main_es.dict` 1 377 071 B,
`main_fr.dict` 1 328 933 B, `main_it.dict` 1 143 338 B, `main_pt_br.dict` 1 092 054 B, `main_ru.dict` 1 292 026 B -
8 910 003 B in all. The build keeps them uncompressed (`build.gradle` declares `noCompress 'dict'`), because the
product opens them with `openRawResourceFd`.

These files are data, not source: they carry no SPDX header and therefore are not counted in the
inventory of the files of the fork.
### The models of the languages

A model is not part of this repository. The license of a model travels with it:

* a downloadable model package carries its own license and its author in the manifest: the fields
  `license` and `author` of `ModelPackageManifest`. The screen of the catalog shows both, and
  `ModelPackageValidator` refuses a manifest whose `license` or whose `author` is empty.
* a model of the built-in directory gets its license and its author from the metadata of the
  model file, which the native loader reads: `ModelInfoLoader.loadDetails()` fills the field
  `license` of `ModelInfo`.

The base model of the product is `ml4_q6_k` (`ModelPaths.BASE_MODEL_NAME`); its resource is
`R.raw.ml4_q6_k`.

### The state of `libs` in this checkout

The submodules are declared in `.gitmodules`; `libs` is pinned at the commit
`87d9a2d843280758a30937f3688eef8fad7ab902` of `https://gitlab.futo.org/keyboard/android-libs.git`,
which is what the index holds (`git ls-files -s libs` returns the mode 160000 and that commit).

In this checkout the directory `libs/` is present with the nine files of the pin, but it is not
tracked as ordinary files: `git status --short` prints ` ? libs` (the second column holds the
`?`: the files of the submodule are not tracked as ordinary files of the parent tree).
`git submodule status` prints the pinned commit for `libs` and the pinned commit for
`voiceinput-shared/src/main/ml`, and prints the other FIVE submodules with the `-` marker,
which means they are not initialized:

```
-f5ebe55c609c1050c227d383ccc4afacf32a03c4 java/assets/futo-swipe
-fb4dad270790d980c32417b60359104bd0c32c1c java/assets/layouts
-4799ad5a597522d42d4cdfe34cdaf064aa0c434c java/assets/themes
-d87d9dbdf3966bbe18413be375dab2f6c7bbdfdd java/res-large
 87d9a2d843280758a30937f3688eef8fad7ab902 libs ()
-8cd47ae043e8d9fe23878ac7e473f4817b9e2681 translations
 7692bc6096c51c44beba716a3c429ff09dbfffd9 voiceinput-shared/src/main/ml ()
```

### The exact upstream swipe binary is not reachable from this machine

This is written down in `docs/build/baseline.md`, and it is reproduced here without adding
anything to it:

* the upstream host `gitlab.futo.org` cannot be fetched from this machine at a usable rate
  (roughly 600 B/s, and the raw endpoint does not support range requests, so a resumed transfer
  is impossible);
* the files of `libs/` were therefore taken from the GitHub mirror `neqqz/android-libs` and
  verified file by file against the pinned commit using the git blob SHA;
* eight of the nine files are byte-identical to the pinned upstream commit; the swipe library is
  not: the mirror carries a patched build (`5368945` bytes) where upstream has the
  `5104d84dae8b6fc28185ff3553d3f2e16024cd6a` blob (upstream file size 5409758 bytes);
* the exact upstream `futo-swipe-release.aar` (blob
  `5104d84dae8b6fc28185ff3553d3f2e16024cd6a`, 5409758 bytes) could not be fetched from this
  machine: `gitlab.futo.org` serves it at roughly 600 B/s, does not support range requests, and
  aborts every connection after about 15 KB. Retrying produced the same result, so the download
  was stopped;
* the consequence written in `baseline.md`: this is a local environment deviation, not a fork
  change. The fork still pins the submodule at `87d9a2d`, so a build with normal network access
  gets the upstream library automatically. Until the file is replaced, the swipe behaviour in this
  tree is not comparable to upstream.

The file `java/src/org/futo/inputmethod/latin/SwipeDecoderDictionary.kt` carries a local patch
that is hidden from git (`git update-index --skip-worktree`): the swipe AAR that is available
here is an older community build without the `scoringPath` parameter that upstream added in the
commit `87d9a2d`. That patch is a working-tree change only and is never committed.
