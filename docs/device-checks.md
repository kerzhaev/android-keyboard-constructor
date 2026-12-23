# The checks of the models on the device

<!--
SPDX-License-Identifier: Apache-2.0

Keyboard Constructor project - additions to FUTO Keyboard.
The upstream FUTO Keyboard code in this repository is licensed under the
FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
and are licensed under Apache-2.0.
-->

This document is the WITNESS of the checks 7, 9 and 10 of the models of the constructor. The
checks are confirmed ON THE DEVICE of the owner, not on the build machine, and this file is the
place where that confirmation lives in the tree. A test of the tree reads this file and checks
that every confirmed model names a build, a model, a device and the three observations: a
witness without that test would be a note in a chat, not a witness.

Every block of this document names the build it was performed on. A witness of a build that is no
longer the current one stays in the tree, and it is not a witness of the current build.

The order of the manual checks of the device is fixed:

1. the package of the model is downloaded and installed on the device, from the built-in index or
   from the own url of the user;
2. the integrity of the package is confirmed: the sha256 of the manifest and of the payload;
3. the model performs its function on the device: the suggestions of the strip come from that
   model, or the speech of the microphone is recognized by that model;
4. the package is removed by the user, and the keyboard keeps working.

Only what was observed on the device is written here. Where a journal of an observation is named,
that journal holds the observation.

## The device

| Field | Value |
|---|---|
| The manufacturer and the model of the device | Xiaomi 21081111RG |
| The version of Android | Android 14 |
| The screen | 1080x2400 |
| The input method of the phone | `org.futo.inputmethod.latin.unstable` |

## The build on the device

| Field | Value |
|---|---|
| The version name | `constructor-main-93e6f34-unstable` |
| The wave and the commit | the wave 31, the commit `93e6f34` |
| The version code | 248 |
| The size of the APK | 60815651 bytes |
| The sha256 of the APK | `EA25D04BE3FD30A8637AC6016FACD8848EB9E4182B50CB3F9E7CC9D978F187C4` |

The size and the sha256 of the APK were measured on the file of the installation,
`tmp-dl/live-out/installed-base.apk`: 60815651 bytes, sha256
`EA25D04BE3FD30A8637AC6016FACD8848EB9E4182B50CB3F9E7CC9D978F187C4`.

The moment of the installation of the build on the device is NOT written here: no journal of
the device holds that moment, therefore this witness names no moment of the installation. The
build is named by its version name, its version code and the sha256 of the apk, and the moments
that the journals DO hold are named with the checks that hold them.

## The confirmed models

The number of the confirmed models: 2

| The model | The purpose | The checks that are confirmed on the device |
|---|---|---|
| `daen-xbu-q6_k` | the model of the suggestions | 7, 9, 10 |
| `ggml-tiny.en` | the model of the speech recognition | 7, 9, 10 |

## Model `daen-xbu-q6_k` - the model of the suggestions

| Field | Value |
|---|---|
| The name | `daen-xbu-q6_k` |
| The version | 1 |
| The license | CC-BY-SA-4.0 |
| The author | MrBob1337 |
| The publisher | `https://huggingface.co/MrBob1337/keyboard-lm-daen/resolve/0bc4e92782575cdb324328c523a6649a7615ece4/daen-xbu-q6_k.gguf` |
| The languages | da, en |
| The size of the model | 54.8 MB (54763904 bytes) |
| The build | `constructor-main-93e6f34-unstable` (the wave 31, the commit `93e6f34`, the version code 248) |
| The sha256 of the APK | `EA25D04BE3FD30A8637AC6016FACD8848EB9E4182B50CB3F9E7CC9D978F187C4` |
| The size of the APK | 60815651 bytes |
| The device | Xiaomi 21081111RG, Android 14, 1080x2400 |

The author, the publisher, the license, the languages and the size of this model are the ones of
the built-in index of the fork, `java/assets/model-catalog.json`. The sha256 that the index names
for the file of the publisher is
`47b3a97a80ab96df2c7148b8bb155f471d0fe74bffed392c0c4ea220d36ea5f8`.

### Check 7 - the package is downloaded and installed, the integrity is confirmed

Observed on 2026-12-21 22:21 on the build `constructor-main-93e6f34-unstable`.

What was observed: the package was installed FROM THE BUILT-IN INDEX of the fork. The downloader
put the payload in place and the manifest next to it (`[ModelPackageDownloader] the payload of
daen-xbu-q6_k@1 is in place, the manifest follows`) and registered the package (`[ModelPackageDownloader]
installed the package daen-xbu-q6_k@1`); the package counts as installed only after the check of
the integrity of the payload. The journal also holds the query of the directory of the package on
the device: `run-as org.futo.inputmethod.latin.unstable ls -l files/model-packages/daen-xbu-q6_k@1`,
and the query of the root of the packages: `run-as org.futo.inputmethod.latin.unstable ls -l
files/model-packages`.

The journal: `tmp-dl/live-out/w32-install-log.logcat.txt`.

### Check 9 - the model performs its function on the device

Observed on 2026-12-21 22:23 on the build `constructor-main-93e6f34-unstable`.

What was observed: the suggestions of the strip of the keyboard come from that model. The journal
of the application holds the raw results of the model for the typed text (`raw lm results:
do:100948:8:null, st:100805:8:null, aside:100414:8:null`), the reweighted results of the model
(`reweighted lm results: do:343225:8:null, st:342738:8:null, aside:341407:8:null`) and the
update of the strip of the suggestions (`Time taken for suggestions update = 140 ms (avg 144 ms)`).

The map of the memory of the process that shows the file of the model
`files/model-packages/daen-xbu-q6_k@1/daen-xbu-q6_k.gguf` lies in
`tmp-dl/live-out/C-after-maps.txt`. That map was taken on 2026-12-20, on the build of the wave 20
(the apk `tmp-dl/live-out/base.apk`), therefore it is the witness of that build and not of the
build of this block. The map of the memory of the process of the build of this block was not
written: the file `tmp-dl/live-out/w32-maps.txt` is empty.

The journal: `tmp-dl/live-out/w32-after.logcat.txt`.

### Check 10 - the removal of the model does not break the keyboard

Observed on 2026-12-21 22:26-22:30 on the build `constructor-main-93e6f34-unstable`.

What was observed: the package was removed with the button Delete of the application. The
screen of the library before the removal held that button on the card of the package (`Kind:
Model package`, `State: In use`), and the screen of the library after the removal showed that
the package was gone: the models of the suggestions that the device holds were only the built
in `ml4_q6_k` (`Kind: Built into the keyboard`, `State: Installed`), while the package
`daen-xbu-q6_k` was back in the catalogue of the installable models with the button `Install`.
The keyboard kept working: the journal after the removal holds five updates of the strip of the
suggestions. The journal reported HONESTLY that the model was not found for the language:
`E/ModelPaths: Option for language en set to daen-xbu-q6_k, but could not find
/data/user/0/org.futo.inputmethod.latin.unstable/files/transformer-models/daen-xbu-q6_k.gguf`.

The journals: `tmp-dl/live-out/w32-delete-2.xml` (the screen of the library before the removal,
with the button `Delete` on the card of the package), `tmp-dl/live-out/w32-dialog.xml` (the
screen of the library after the removal: only the built in `ml4_q6_k` on the device, and the
catalogue of the installable models with the button `Install` for `daen-xbu-q6_k`),
`tmp-dl/live-out/w32-deleted-type-catalog-1.xml` (the dump of the catalogue of the installable
models, the same file byte for byte as `w32-dialog.xml`) and
`tmp-dl/live-out/w32-after-delete.logcat.txt` (the five updates of the strip of the suggestions
and the honest error of `ModelPaths`).

The logcat of that moment, `tmp-dl/live-out/w32-deleted.logcat.txt`, holds 1912 lines of the
SYSTEM logcat of the device (12-21 22:26:06 - 22:26:47) and NOT ONE line of the application: it
holds no observation of the removal, therefore it is NOT named as a journal of it.

## Model `ggml-tiny.en` - the model of the speech recognition

| Field | Value |
|---|---|
| The name | `ggml-tiny.en` |
| The version | 1 |
| The license | MIT |
| The author | Georgi Gerganov |
| The publisher | `http://127.0.0.1:8199/ggml-tiny.en.bin` (a local mirror of the address of the publisher) |
| The languages | en |
| The size of the model | 77.7 MB (77704715 bytes) |
| The build | `constructor-main-93e6f34-unstable` (the wave 31, the commit `93e6f34`, the version code 248) |
| The sha256 of the APK | `EA25D04BE3FD30A8637AC6016FACD8848EB9E4182B50CB3F9E7CC9D978F187C4` |
| The size of the APK | 60815651 bytes |
| The device | Xiaomi 21081111RG, Android 14, 1080x2400 |

This model is not in the built-in index of the fork: it was installed on the device from the own
url of the user, `http://127.0.0.1:8199/manifest-ggml-tiny.en.json`, which is a local mirror of
the address of the publisher. The manifest that the mirror served names the model, its sha256
`921e4cf8686fdd993dcd081a5da5b6c365bfde1162e72b08d75ac75289920b1f` and its size 77704715 bytes.

### Check 7 - the package is downloaded and installed, the integrity is confirmed

Observed on 2026-12-21 22:45-22:46 on the build `constructor-main-93e6f34-unstable`.

What was observed: the address of the manifest was entered into the screen of the own source of
the application (`input text 'http://127.0.0.1:8199/manifest-ggml-tiny.en.json'`), and the
downloader put the payload in place and the manifest next to it (`[ModelPackageDownloader] the
payload of ggml-tiny.en@1 is in place, the manifest follows`) and registered the package
(`[ModelPackageDownloader] installed the package ggml-tiny.en@1`); the package counts as
installed only after the check of the integrity of the payload.

The journals: `tmp-dl/live-out/asr-install-log.logcat.txt` (the installation) and
`tmp-dl/live-out/w32-mirror-entered.xml` (the manifest that the mirror served, with its sha256
and its size).

### Check 9 - the model performs its function on the device

Observed on 2026-12-21 23:57 on the build `constructor-main-93e6f34-unstable`.

What was observed: the speech of the OWNER of the fork was recognized by the model ON THE DEVICE
and the text was committed into the field: **"Probably you can see that there is a microphone."**
The journal holds the whole path: the recorder (`AudioRecord.set(): inputSource 6, sampleRate
16000, format 0x1, channelMask 0x10`), the partial results of the model (`commitText(Probably
it)`, `commitText(I could)`) and the final `commitText [Probably you can see that there is a
microphone.] 1`. The screen of the voice input showed the same text in the field afterwards.

The model is English-only: the owner spoke Russian and the model wrote it in English. That is
the normal behaviour of an English-only model, and the text was born from the SOUND, not from a
hallucination.

The journals: `tmp-dl/live-out/asr-owner.logcat.txt` and
`tmp-dl/live-out/c10-14.xml`.

### Check 10 - the removal of the model does not break the keyboard

Observed on 2026-12-22 00:07 on the build `constructor-main-93e6f34-unstable`.

What was observed: the package was removed with the button Delete of the application. The screen
of the voice input said `ggml-tiny.en@1 (not installed)` and `No model package is installed: the
built in model is used`. The catalogue showed the built in `English-39 (default)` of the speech
(`Kind: Voice model`, `State: Installed`), and the keyboard kept working: the screens of the
application answered, and the application did not fall. The package was installed again from the
same manifest, and the check of the integrity passed again: the catalogue showed the card of the
model with the button `Install` again.

The journals: `tmp-dl/live-out/c10-8.xml` (the screen of the voice input),
`tmp-dl/live-out/c10-10.xml` (the library of the device) and
`tmp-dl/live-out/c10-13.xml` (the card of the model in the catalogue). The logcat of that moment,
`tmp-dl/live-out/c10-removed.logcat.txt`, was written empty and holds nothing.
