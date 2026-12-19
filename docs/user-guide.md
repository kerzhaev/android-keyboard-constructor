# The guide of the user

<!--
SPDX-License-Identifier: Apache-2.0

Keyboard Constructor project - additions to FUTO Keyboard.
The upstream FUTO Keyboard code in this repository is licensed under the
FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
and are licensed under Apache-2.0.
-->

This document describes the features that exist in this build of the constructor project, what the
user clicks and what happens as a result. Every screen and every setting named here is a class of
this repository.

## The screens of the constructor

The constructor project adds six screens:

| Screen | Class |
|---|---|
| The settings of the network provider | `ProviderSettingsScreen` in `java/src/org/futo/inputmethod/latin/uix/settings/pages/provider/ProviderSettingsScreen.kt` |
| The journal of the requests to the provider | `ProviderLogScreen` in `java/src/org/futo/inputmethod/latin/uix/settings/pages/provider/ProviderLogScreen.kt` |
| The statistics of the quality of the suggestions | `QualityScreen` in `java/src/org/futo/inputmethod/latin/uix/settings/pages/quality/QualityScreen.kt` |
| The catalog of the model packages | `CatalogScreen` in `java/src/org/futo/inputmethod/latin/uix/settings/pages/modelmanager/CatalogList.kt` |
| The transformation of a text | `TransformSettingsScreen` in `java/src/org/futo/inputmethod/latin/uix/settings/pages/transform/TransformSettings.kt` |
| The synthesis of the speech | `TtsSettingsScreen` in `java/src/org/futo/inputmethod/latin/uix/settings/pages/tts/TtsSettings.kt` |

**In this build they are reachable from the settings.** The group "Constructor"
(`ConstructorMenu` in `java/src/org/futo/inputmethod/latin/uix/settings/pages/constructor/ConstructorMenu.kt`)
is registered in the list `SettingsMenus` of `java/src/org/futo/inputmethod/latin/uix/settings/SettingsNavigator.kt`,
so the six screens open from the settings (the group is in the search of the settings). The six
routes are named in ONE place, `ConstructorRoutes`, and the menu and the graph of the navigator
use the same constants. Every screen shows a title with the back arrow.

The group "Constructor" is a row of the home screen of the settings: the user opens it there
and sees the six screens of the constructor. The screen of the voice input model is not in the
group: it is an item of the menu "Voice Input".

Everything below describes the behaviour of the screens as they are written.

## The network provider

The screen `ProviderSettingsScreen` holds the settings of an external server that the keyboard
may ask for suggestions. The screen shows the values, the warnings and the rule of the endpoint;
every value is written into the settings of the application through the frozen keys of
`ProviderSettings` (`java/src/org/futo/inputmethod/latin/engine/ProviderSettings.kt`). The write
of a value is not lost when the screen is left: the screen starts it with
`launchProviderWrite` (`ProviderViewModel.kt`), which starts the coroutine immediately.

### The type of the provider

The screen offers one radio button per type of `ProviderType`:

| The label on the screen | The id of the setting `ai_provider_type` |
|---|---|
| Off | `off` |
| OpenAI compatible | `openai_compatible` |
| Ollama | `ollama` |
| llama.cpp server | `llamacpp_server` |
| Custom | `custom` |

The type `off` is the default of the setting. A type that is `off` or unknown disables the
provider, whatever the switch "Enabled" says: no request is sent at all. The types
`openai_compatible`, `ollama`, `llamacpp_server` and `custom` all speak the same
OpenAI-compatible chat-completions protocol; the type only tells the screen which server is
configured.

### The endpoint

The field "Endpoint (URL)" holds the base URL of the server. The rule of the endpoint has one
implementation, `ProviderEndpoint` in
`java/src/org/futo/inputmethod/latin/engine/provider/ProviderEndpoint.kt`, and the screen asks it
through `ProviderViewModel.isEndpointAllowed`:

* `https://` is allowed for any host;
* `http://` is allowed only towards a local server: `localhost`, `127.0.0.1`, `::1` and the
  long form of the IPv6 loopback. For any other host the endpoint is refused, because the API key
  would travel in clear text;
* an url without a scheme is refused (`api.openai.com` is not an url);
* an url without a host is refused (`https://` points nowhere);
* the segment `/v1` is optional: the engine adds it when it is missing and never twice.

The warnings of the endpoint are computed even when the provider is switched off, so that the
problem of what was typed is visible before the provider is switched on.

### The API key

The field "API key" holds the key of the server. The field is always masked, there is no button
that shows it in clear, and the key never appears in the printed state of the screen
(`apiKey=***` in `ProviderUiState.toString`). The key is written into the setting
`ai_provider_api_key` only when it really changed (`ContextProviderSettingsStore.write`).

### The model

The field "Model" holds the name of the model that is asked for. It is written into the setting
`ai_provider_model`. An empty model makes the provider unusable.

### The limit of the context

The field "Limit of the context (words)" holds the number of the words of the context that may be
sent. It is written into the setting `ai_provider_max_context_tokens`, whose default is 32. The
engine keeps the LAST words of the n-gram context up to that number
(`RemoteProviderEngine.contextWords`).

### The timeout

The field "Timeout (ms)" holds the deadline of a request in milliseconds. It is written into the
setting `ai_provider_timeout_ms`, whose default is 1500. The effective deadline of a request is
the smaller of the deadline of the request and this timeout.

### The switches

* **Enabled** - the setting `ai_provider_enabled`, false by default. When it is off, the
  provider is not used at all and no request is sent.
* **Offline only** - the setting `offline_only`, false by default. This is the master switch of
  the application: when it is on, the application performs no network I/O at all (see "The
  offline mode" below).

Both switches are read with every request, not only when the screen is open.

### The warnings

The screen shows a warning for each problem of the current values. The warnings are computed by
`ProviderViewModel.warningsFor`:

| Warning | When |
|---|---|
| The provider does not work in the offline mode | the switch "Offline only" is on |
| The provider is disabled | the switch "Enabled" is off |
| The type of the provider is off | the type is `off` |
| The endpoint is missing | the endpoint is empty |
| The endpoint is refused | the endpoint has no host, or it is not `https` and not local |
| The model is missing | the model is empty |
| The limit of the context is not usable | the limit is not at least 1 word |
| The timeout is not usable | the timeout is not at least 1 millisecond |

### What leaves the device

The last section of the screen says it: the last N words of the context and the name of the model
are sent to the endpoint that was configured. The API key is never sent as a part of the text: it
only travels in the `Authorization` header of the request. The geometry of the gesture never
leaves the device: the body of the request carries the words of the context and nothing else.

## The catalog of the model packages

The screen `CatalogScreen` shows the packages of the models that the user may install. A package
is a manifest and a payload; the payload is installed only after its checksum matched the
manifest.

### The two sources

The screen has two buttons:

* **Built in catalog** - the packages that the application ships. The catalog is the asset
  `model-catalog.json` of the application; the document is either an array of manifests or an
  object with a `packages` array.
* **Your own url** - the url that the user gives. The url must point to the MANIFEST of a package
  (a JSON document), not to its payload. The manifest is read with a limit of one megabyte and it
  is parsed with `ModelPackageValidator`; the payload is then installed by the downloader of the
  application.

The button "Load" reads the manifest of the url of the user. When the keyboard works offline, the
manifest is not read at all: the request is refused before the transport is called.

### Install

The button "Install" downloads the payload and installs it. The progress is shown while the
transfer runs (`Downloaded X of Y bytes`). A download that was interrupted is continued with a
`Range` request: the bytes that are already on disk are kept. The package is installed only after
the sha256 of the payload matched the manifest; the payload is then moved to its final name and
the manifest is moved last. The progress is removed when the download is over.

An installation that fails shows the reason on the screen, for example the refusal of the offline
mode.

### Delete

The button "Delete" removes the package from the private storage of the application, together
with the temporary files of an interrupted download.

### Activate for a language

The button "Activate for a language" offers the languages that the manifest declares. Choosing
one makes the package the model of that language. The value that is written in the setting
`lmModelsByLanguage` is:

```
<language>:<manifest.name>
```

The name of the model is the name of the manifest, never the key of the storage (which is
`<name>@<version>`). The values of that language are replaced, so the setting keeps exactly one
activation per language, and the result does not depend on the order of the values. The
activation is refused when the package is not installed. The keyboard is told to reload its models
after the write.

An installed package wins over a file of the built-in directory with the same name.

## The journal of the requests

The screen `ProviderLogScreen` shows the requests that the keyboard sent to the provider, the
newest one first. It refreshes itself every second.

### What an entry holds

* the time of the request: the moment the request STARTED, not the moment it ended;
* the provider: the id of the type of the provider;
* the model that was asked for;
* the size of the request: the number of the words and the number of the characters;
* the HTTP status of the answer, or nothing when there was no answer;
* the reason of the outcome;
* the content of the request and the content of the answer, ONLY when the option "write the
  content" is on.

There is exactly one entry per request, whatever the outcome: a refusal, a failure and an answer
are all recorded.

### The reasons

| The reason | What it means |
|---|---|
| `ok` | the request succeeded |
| `off` | the type of the provider is `off` or unknown: no request was sent |
| `disabled` | the provider is disabled: no request was sent |
| `offline` | the keyboard works offline: no request was sent |
| `config` | the configuration is incomplete: no request was sent |
| `insecure` | the endpoint would have travelled in clear text: no request was sent |
| `no-context` | there was no context to send: no request was sent |
| `timeout` | the provider did not answer in time |
| `http` | the provider answered with a status code outside of the 2xx range |
| `error` | the request failed or the answer could not be understood |
| `cancelled` | the caller went away before the answer came |

### The option "write the content"

The switch "Write the content of the requests and of the answers" is off by default. The journal
then holds the metadata of the requests and not what the user typed. When the switch is on, the
content of the request and the content of the answer are kept, cut to 4000 characters.

The second switch of the screen, "Keep only the beginning of the content", shortens that: when it
is on, the journal keeps only the first 200 characters of the content of the request and of the
content of the answer. It only makes sense when the content is written at all, and it is off by
default, so a user who never touched it keeps the whole content. The content that was cut is
marked in the entry, so that the screen never shows a cut text as a whole text.

The API key never reaches the journal: the entry has no field for it, the journal never sees the
`Authorization` header, and the engine removes the key and any `Bearer` token from the content
before it hands it over (`ProviderRequestLog.redact`). The removal happens BEFORE the cut, so
the journal never keeps a secret, not even in the first characters.

The options are settings of the application: the switches of the screen write the keys
`ai_provider_log_write_content` and `ai_provider_log_content_prefix_only` of
`ProviderSettings` and the engine reads them with every request, so the options survive a
restart. The JOURNAL lives in the memory of the application and is empty again after a restart;
the options that say what the journal keeps are stored, the entries are not.

### The lifetime of the journal

The journal lives in the memory of the application: nothing is written to a file, and the journal
is empty again when the application is restarted. It is a ring buffer of 100 entries by default:
when it is full, the oldest entry falls out. The button "Erase the journal" empties it.

## The statistics of the predictions

The screen `QualityScreen` shows what the user did with the suggestions of the keyboard.

### What is counted

For every input language, three counters:

* **accepted** - the user took the suggestion: the suggestion became the word that was typed;
* **rejected** - the user refused the suggestion: it was offered and dismissed without typing
  anything else;
* **corrected** - the user corrected by hand: the suggestion was offered and the user typed
  another text instead of it.

The line "All languages" holds the totals of the three counters and the total of the decisions. The
decisions that are not attributed to a language (an empty language code, or a language that
arrives after the bound of 64 languages) are counted apart, so the totals always agree with the
sum of the counters.

The counters hold no text of the user: the store only receives the code of a language. They live
in the memory of the application; they are never written to a file and never sent anywhere.

**In this build nothing fills the counters.** The three functions that count a decision
(`recordAccepted`, `recordRejected`, `recordCorrected` of
`SuggestionQualityStore`) are called by the unit tests only; no path of the product calls them.
The screen therefore shows "No suggestion was used yet." and the counters stay at zero.

### The export

The item "Export the statistics" produces the export of the counters as a JSON string with the
counters and the codes of the languages, and nothing else. The export is asked for by this action
only: the screen never produces it on its own, and nothing else of the product calls it. The
export is shown in a dialog, and the button "Copy to the clipboard" puts it into the clipboard of
the device. Nothing is written to a file and nothing is sent anywhere.

## The transformation of a text

The screen "Text transformation" holds the kind of the operation that the keyboard asks the
provider of the user to perform on a text:

* "Fix the mistakes", "Rephrase", "Translate", "Shorten", "Expand";
* "Custom instruction", with the instruction of the user.

The screen shows the target language when the kind is "Translate", and the instruction of
the user when the kind is "Custom instruction". The engine of the rewriting
(`engine/transform/`) asks the provider that the user configured: only the text that the user
handed over and the kind of the operation leave the device.

The same operation is an action of the keyboard: the action "Text transformation"
(`uix/actions/TransformAction.kt`, registered in `uix/actions/Registry.kt` under the key
`transform`) takes the text that the user selected in the editor, shows the result with the
alternatives of the engine and applies the variant that the user chose.

## The synthesis of the speech

The screen "Speech" holds the engine of the synthesis and the voice:

* the engine of the system of the device: it needs neither the network nor a key;
* the external engine: it speaks through a service of the user, with the address, the key and
  the model of the service.

The voice is a voice of the system of the device when the engine is the engine of the system,
and the name that the service knows when the engine is the external one. The external engine
asks the OpenAI-compatible endpoint `/v1/audio/speech` of the service, and the key of the
user travels only in the header `Authorization`: never in the body, never in the url. The rule
of the endpoint is the one of the provider of the words: `https` towards any host, `http`
only towards a local server, and nothing leaves the device in the offline mode. The engine
is off by default and it needs an address and a key.

The button of the check asks the chosen engine to speak a short test text and plays the
answer, so that the user hears that the engine works.

## The offline mode

The switch "Offline only" of the provider screen is the master switch of the application: the
setting `offline_only`. When it is on, the application performs no network I/O at all.

### What it blocks

* the requests to the provider: the engine refuses them before the connection is opened;
* the download of a model package and the reading of the manifest of a user url;
* the upstream network stack of the keyboard: `HttpUrlConnectionBuilder.build` throws before a
  connection is opened;
* the check of the update of the application: `checkForUpdate` returns no result.

The keyboard itself keeps working and the local suggestions are not affected.

### Where the refusal happens

The decision has one place: `OfflineGuard` in
`java/src/org/futo/inputmethod/latin/network/OfflineGuard.kt`. It asks the `NetworkPolicy` of
the application, which follows the master switch.

The state of the switch is published for the whole process by `NetworkSwitch.setOfflineOnly`,
because the code that opens a connection has no `Context` and cannot read the settings itself.
The publisher (`engine/OfflineSwitchPublisher.kt`) is its only writer: it publishes the state
when the process starts and when the screen of the provider writes the setting. Everything else
asks the policy of the network and never writes the state of the process.

The refusal happens in the transports, before the connection is opened: no name resolution, no
socket and no DNS query happen at all. The refusal is also made earlier, in the engine and in the
wiring, so that the reason of the refusal reaches the journal of the requests.

## The recognition on your own server

The voice input of the keyboard recognizes the speech on the device: with the Whisper model that
is built into the keyboard, or with a model package that you installed. It can also recognize the
speech on a server of your own: the audio of the speech leaves the device and the server answers
with the text.

The screen "Voice input model" holds the choice:

* "Where the speech is recognized": "On the device" or "On your server".
* "The server": the endpoint of the server, the API key and the model.

The request is the one of a compatible transcription service:
`POST {endpoint}/v1/audio/transcriptions`, with a `multipart/form-data` body that holds the
audio (a WAV file, 16 kHz, mono), the model and, when the keyboard knows the language of the
speech, the language. The answer is a JSON object with the field `text`.

The rules:

* the API key travels only in the header `Authorization: Bearer <key>`: it never travels in the
  body, never in the url and never in a message;
* the endpoint follows the same rule as the provider of the words: `https` towards any host,
  `http` only towards a local server (`localhost`, `127.0.0.1`, `::1`);
* the master switch of the network (the offline mode) refuses the request before anything leaves
  the device;
* the request has its own deadline (the default is 20 seconds: the upload of the audio needs more
  time than the deadline of the provider of the words).

The screen tells the truth about the server:

* when the server answered, the screen says that the speech is recognized on your own server;
* when the server did not answer, the screen says that the recognition on your own server is not
  connected and that the speech is recognized on the device;
* in the offline mode the screen warns that the server cannot be used.

When the server cannot be used, the speech is recognized on the device, if a local model exists.
When there is no local model at all, the voice input reports the failure: it never stays silent.

## The permission of the network

The application of the fork declares the permission of the network
(`android.permission.INTERNET`) in its manifest, therefore it is allowed to open a connection.
The upstream FUTO Keyboard does not declare it: upstream has no network feature at all, and its
own CI even fails the build when the permission appears in the manifest.

The fork does have network features, and every one of them needs it:

- the network provider of the suggestions (the user gives the address and the key of the server);
- the recognition of the speech on the server of the user (the user gives the address, the key
  and the model);
- the download of the packages of the models.

The permission allows the connection and nothing else. The application never contacts a server
that the user did not name, the key of the user travels only in the header `Authorization`,
never in the body and never in the url, and the master switch of the network (see "The offline
mode") refuses every request before a socket is opened.

### The plain http of a local server

A server of your own that runs on the device itself, or on the computer that is next to it,
often answers over a plain http and not over https. The application allows the plain http ONLY
towards a local server: `localhost`, `127.0.0.1` and the IPv6 loopback. Towards every other
host the plain http is refused before the socket is opened, so the key of the user never
travels in clear text to a host that you did not choose yourself.

The platform of Android forbids the plain http for every application that targets Android 9 or
higher, unless the application says otherwise in a configuration of the network security. The
application of the fork says so, and it says so only for the local server: the configuration
forbids the plain http for every other host and allows it for the loopback alone.
## What the user cannot do yet

These are the limits of this build. They are stated here so that nobody waits for a feature that
is not there.

1. **The built-in catalog of the packages is empty.** There is no asset `model-catalog.json` in
   the repository, so the source "Built in catalog" shows the empty list ("The catalog has no
   package yet.") and only the source "Your own url" works.
2. **The texts inside the new screens are hardcoded in English.** The titles of the six screens are
   in `java/res/values/strings.xml` (`constructor_menu_title`, `constructor_provider_title`,
   `constructor_catalog_title`, `constructor_provider_log_title`, `constructor_quality_title`,
   `constructor_transform_title`, `tts_menu_title`), but
   the texts of the screens themselves ("Provider requests", "Write the content of the requests
   and of the answers") are literals in the Kotlin files, and they are not translated. The new
   switch of the journal of the requests ("Keep only the beginning of the content") is the first
   text of a screen that comes from `strings.xml` (`provider_log_prefix_only_title`); it is in
   English too.
3. **The statistics only count what the user does with a suggestion.** The counters are fed by the
   real flow of the input: a suggestion the user took from the strip, a word the user typed that was
   not a suggestion, and a correction of the keyboard that the user undid. What is still not
   counted: the replacement of a correction by the user inside a word (the move of the cursor erases
   the only record of the correction), the autocorrection that the user left alone, the path of the
   swipe and the words of the applications.
4. **The local language model of the constructor is not plugged into the suggestions.** The
   candidates of the local language model reach the suggestion strip through the upstream path of
   the product; the engine `local_lm` is written but is not published by the product path in this
   build.
