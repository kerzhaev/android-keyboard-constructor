# FUTO Keyboard

The goal is to make a good modern keyboard that stays offline and doesn't spy on you. This keyboard is a fork of [LatinIME, The Android Open-Source Keyboard](https://android.googlesource.com/platform/packages/inputmethods/LatinIME), with significant changes made to it.

Check out the [FUTO Keyboard website](https://keyboard.futo.tech/) for downloads and more information.

The code is licensed under the [FUTO Source First License 1.1](LICENSE.md).

## This is a modified version

This repository is a **modified version of FUTO Keyboard**. It is not an official FUTO release and it is
not endorsed by FUTO Holdings, Inc.

What this fork changes:

- a pluggable suggestion-engine layer (`org.futo.inputmethod.latin.engine`) with a frozen public contract,
  so that the suggestion backends can be replaced or added without touching the input pipeline;
- installable model packages: a manifest plus a payload, installed only after an integrity check passes;
- an optional external LLM provider that the user points at their own endpoint and key
  (OpenAI-compatible), **disabled by default**;
- an "offline only" switch that blocks every outbound network request the app would otherwise make.

What this fork does not change: the name of the project and the application id
(`org.futo.inputmethod.latin`) stay the ones of the upstream project.

This repository is the public repository of the fork:
[https://github.com/kerzhaev/android-keyboard-constructor](https://github.com/kerzhaev/android-keyboard-constructor).
The branch `main` of this repository is the product, and the branch `constructor/main` holds the same
commit. The upstream project (`futo-org/android-keyboard`) is left untouched: nothing is pushed into it,
and no issue and no pull request is sent to it. The clone instructions and the build commands below are
the ones of this repository.

Licensing of this fork:

- everything inherited from FUTO Keyboard stays under the [FUTO Source First License 1.1](LICENSE.md),
  which permits modification and distribution for **non-commercial purposes only**;
- the original AOSP LatinIME code, up to commit `d847619a2b48945465f840b8d81644fa455cc115`, stays under
  Apache-2.0, as recorded in [NOTICE](NOTICE);
- the modules added by this fork (`java/src/org/futo/inputmethod/latin/engine/**`,
  `java/src/org/futo/inputmethod/latin/network/**`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/constructor/**`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/modelmanager/**`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/provider/**`,
  `java/src/org/futo/inputmethod/latin/uix/settings/pages/quality/**`,
  `java/src/org/futo/inputmethod/latin/xlm/InstalledModelResolver.kt`, `src/test/**`, `tools/agent/**`,
  `docs/**`) are released under Apache-2.0 and carry SPDX headers.

See [NOTICE](NOTICE) for the component-by-component breakdown.

## Nightly builds

Usually, a build close to the current master is available at [https://dl.keyboard.futo.org/nightly.apk](https://dl.keyboard.futo.org/nightly.apk). Read more about it here: https://docs.keyboard.futo.tech/improvements/nightly

The "Check for updates manually" button in the nightly build will check against the latest nightly, allowing you to get updated this way. It's recommended to check it once immediately after first installation in case an older version got downloaded due to CDN cache.

## Issue tracking and contributing

The issues of this fork belong to its own repository:
[https://github.com/kerzhaev/android-keyboard-constructor/issues](https://github.com/kerzhaev/android-keyboard-constructor/issues)

The source code of the upstream project is hosted on the internal GitLab of FUTO and mirrored to
[GitHub](https://github.com/futo-org/android-keyboard/); the issue tracker and the pull requests of the
upstream project stay theirs.

If you want to help translate the app, please do so via our Pontoon instance: https://i18n-keyboard.futo.org/

Due to custom license, pull requests to the upstream repository require signing a [CLA](https://cla.futo.org/) which you can do after opening a PR. No pull request is sent to the upstream project from this fork. Contributions to the [layouts repo](https://github.com/futo-org/futo-keyboard-layouts) don't require CLA as they're Apache-2.0

Please do not submit AI-generated pull requests, as these tend to make the codebase more difficult to understand. Pull requests made with clear heavy use of AI may be closed without comment. Please also avoid using AI to write issues, and try to explain it in your own words instead.

## Layouts

If you want to contribute layouts, check out the [layouts repo](https://github.com/futo-org/futo-keyboard-layouts).

## Building

When cloning the repository, you must perform a recursive clone to fetch all dependencies:
```
git clone --recursive https://github.com/kerzhaev/android-keyboard-constructor.git
```

If you forgot to specify recursive clone, use this to fetch submodules:
```
git submodule update --init --recursive
```

You can then open the project in Android Studio and build it that way, or use gradle commands:
```
./gradlew assembleUnstableDebug
./gradlew assembleStableRelease
```

## APK signing

For official FUTO Keyboard versions, you can verify the APK's signing key fingerprint for integrity.

```
Signing key fingerprint for all versions except Google Play:

MD5: 3A:BB:71:C6:BB:E4:92:27:B1:E3:5D:81:01:48:6A:B0
SHA1: 5D:15:B3:6E:C9:6A:96:28:41:09:DD:62:93:0D:9C:39:9F:5F:06:43
SHA-256: 74:3F:AD:58:64:AB:C4:26:50:0B:2D:C2:C4:7C:8A:D3:24:CB:CD:16:03:3F:80:16:99:48:41:35:63:74:F9:95

```
