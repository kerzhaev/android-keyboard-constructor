<!--
SPDX-License-Identifier: Apache-2.0

Keyboard Constructor project - additions to FUTO Keyboard.
The upstream FUTO Keyboard code in this repository is licensed under the
FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
and are licensed under Apache-2.0.
-->
# Build baseline

Reference point for the constructor project. Every wave is compared against this file.

## Source

| Item | Value |
|---|---|
| Upstream commit | `0e47cda` ("Add some safeguards for Japanese personal dictionary") |
| Integration branch | `constructor/main` |
| Baseline commit | `ce76cf5` ("feat(P0): fork scaffold, parallel-agent harness and frozen engine contracts") |
| Application id | `org.futo.inputmethod.latin` |
| Variants | `stable` / `unstable` flavors, `debug` build type |

## Toolchain

| Item | Value |
|---|---|
| JDK | Eclipse Adoptium 21.0.11.10 (HotSpot) |
| Android SDK | `C:\Users\Nachfin\AndroidSDK` |
| NDK | 28.2.13676358 (required by `build.gradle`, `ndkVersion`); 27.0.12077973 and 27.1.12297006 are also installed but are not the pinned version |
| CMake | 3.22.1 |
| Gradle (wrapper) | 8.14.3 |
| Android Gradle Plugin | 8.10.1 |
| Kotlin | 2.1.0 |
| Build command | `./gradlew assembleUnstableDebug` |

## Binary dependencies (`libs/`)

`build.gradle` loads `libs/rime-release.aar` and `libs/futo-swipe-release.aar` as plain files, and
`settings.gradle` resolves `mozc-release` through the `flatDir` repository pointing at `libs`.
All of them must exist before any Gradle task can even be configured.

Provenance: the upstream submodule `keyboard/android-libs` is pinned at
`87d9a2d843280758a30937f3688eef8fad7ab902`. That host cannot be fetched from this machine at a
usable rate (roughly 600 B/s, and the raw endpoint does not support range requests, so a resumed
transfer is impossible). The files were therefore taken from the GitHub mirror
`neqqz/android-libs` and verified file by file against the pinned commit using the git blob SHA.

| File | Bytes | Matches pinned `87d9a2d` | SHA-256 |
|---|---|---|---|
| `README.md` | 938 | yes | `d189f2fb7d1d02b876970eca596356ee867144bb16ce2da3a33625939f23f5aa` |
| `futo-swipe-release.aar` | 5368945 | **no** | `fede88b0421a06f004597212cd0ee1e1e6ee540cb6ee173f2e79ce0969c8b8d1` |
| `mozc-release.aar` | 8078536 | yes | `968b15dc59fde784ad68fe7cc43e773dedaeb0b14a1642eb0ba0af23adc9b138` |
| `pocketfft-release.aar` | 407079 | yes | `e3abf4e66f949966621d4e4056a25ce2d37361dbf01518740f429c6cb0debabb` |
| `rime-release.aar` | 5913064 | yes | `b2757f062310de29d69cab9cdb26215de5e3b2bf31a6ffee2557478dfb9d90a3` |
| `tensorflow-lite-support-api.aar` | 85540 | yes | `1d3bffb2e49e21efa969c9036339261574939e1cb241d7dd2635874c4fd2039b` |
| `tensorflow-lite-support.aar` | 825 | yes | `1c1d10b8cec85efbe8024e755641cb044f1f10e204db773f868c327d398fc5fa` |
| `tensorflow-lite.aar` | 4089255 | yes | `845327f51ef458cf6cd8357af9d235b1a312e69c87a5370f370d36d6595867f8` |
| `vad-release.aar` | 157925 | yes | `36a503ca6f48d28c27e32da5b06e1e98f88e75150fc9ece0e8b011a786a247c9` |

### Known deviation: `futo-swipe-release.aar`

Eight of the nine files are byte-identical to the pinned upstream commit. The swipe library is not:
the mirror carries a patched build (`5368945` bytes) where upstream has `5913064`-byte-scale
`5104d84dae8b6fc28185ff3553d3f2e16024cd6a` (upstream file size 5409758 bytes). The Java API is
unchanged - the archive still ships `org.futo.ml.inference.SwipeDecoder` with `Scoring`, `SwipeSeg`
and `Result` - so the app compiles and links against it. The difference is in the native
`libswipe_jni.so` payload, so swipe decoding quality is the only thing at risk, and that is not
exercised by the constructor tasks.

Action: replace this file with the upstream build as soon as the upstream host is reachable, then
re-record the SHA-256 above. Until then, swipe behaviour in this tree is not comparable to upstream.

## Environment requirements

Two things break a build on this machine and both are environment, not code:

1. **NDK.** `build.gradle` pins `ndkVersion '28.2.13676358'`. Without that exact version present in
   `$ANDROID_HOME/ndk/`, Gradle fails during configuration with `Install NDK (Side by side)
   28.2.13676358 failed`. AGP tries to install it on demand; that download can be interrupted, and a
   half-installed directory then looks present but is unusable. Check
   `$ANDROID_HOME/ndk/28.2.13676358/source.properties` for `Pkg.Revision = 28.2.13676358` before building.
2. **Python encoding.** The `:updateLocales` task runs `tools/make-keyboard-text-py/src/generate.py`,
   which reads its JSON input with the platform default encoding. On Windows with a non-UTF-8 system
   locale that is cp1251 and the task dies with `UnicodeDecodeError: 'charmap' codec can't decode
   byte 0x98`. Set `PYTHONUTF8=1` (and `PYTHONIOENCODING=utf-8`) for the build; no source change is
   needed. A one-line upstream-friendly fix would be to open those files with `encoding='utf-8'`.

## Compile status

`:compileUnstableDebugKotlin` completes successfully (BUILD SUCCESSFUL, 41 s), which also validates the
frozen engine contracts against the live API. Three upstream breakages had to be worked around; they are
applied as working-tree edits only, are never committed and are never merged from an agent branch:

| File | Temporary stub | Cause |
|---|---|---|
| `java/src/org/futo/inputmethod/latin/SwipeDecoderDictionary.kt` | the `scoringPath` argument removed | the swipe AAR available here is an older community build; upstream added that parameter in commit `87d9a2d` ("Update swipe library with scoring path") |
| `java/src/org/futo/inputmethod/latin/uix/actions/EmojiAction.kt` | `R.raw.emoji_i18n` -> `R.raw.gemoji` | the `translations` submodule is not fetched, so the raw resource does not exist |
| `java/src/org/futo/inputmethod/latin/xlm/ModelPaths.kt` | `R.raw.ml4_q6_k` -> `R.raw.gemoji` | the `voiceinput-shared/src/main/ml` submodule is not fetched, so the base model resource does not exist |

The exact upstream `futo-swipe-release.aar` (blob `5104d84dae8b6fc28185ff3553d3f2e16024cd6a`, 5409758 bytes)
could not be fetched from this machine: `gitlab.futo.org` serves it at roughly 600 B/s, does not support
range requests, and aborts every connection after about 15 KB. Retrying produced the same result, so the
download was stopped.

Consequence: this is a **local environment deviation, not a fork change**. The fork still pins the submodule
at `87d9a2d`, so a build with normal network access gets the upstream library automatically and the first
stub is unnecessary there. Locally the swipe decoder runs against the older community build, which lacks
the scoring-path feature; nothing in the constructor project depends on it. Replacing the file is a single
file copy once the artifact is reachable.

## Build status

**First successful full build, measured 2026-12-17.**

| Metric | Value |
|---|---|
| Command | `./gradlew assembleUnstableDebug` |
| Result | `BUILD SUCCESSFUL in 8m 16s` (497 s wall clock, native for 4 ABIs, cold native cache) |
| APK | `build/outputs/apk/unstable/debug/android-keyboard-unstable-debug.apk` |
| APK size | 51 249 931 bytes |
| Kotlin compile | `BUILD SUCCESSFUL in 41 s` |
| Unit tests | `:testUnstableDebugUnitTest` green |

Caveats, so this number is not over-read:

- the build used the three temporary upstream stubs listed above, so the APK carries the wrong raw
  resources;
- it used the community build of `futo-swipe-release.aar` (no `scoringPath`), so swipe scoring runs
  against the older native library;
- the `translations`, `java/res-large`, `java/assets/layouts` and `voiceinput-shared/src/main/ml`
  submodules are not fetched, so the APK carries English-only resources and no layouts;
- the APK is therefore a build test, not a shippable artifact.

This is the baseline every wave is compared against: APK size and build time must not regress by more
than 5%.
