# SPDX-License-Identifier: Apache-2.0
#
# Keyboard Constructor project - additions to FUTO Keyboard.
# Self-contained manifest and verifier for all 9 prebuilt Android AAR libraries
# required in libs/ to build the fork. Downloads any missing library with a direct HTTPS URL.

param(
    [switch]$VerifyOnly
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$libsDir = Join-Path $repoRoot 'libs'

$libraries = @(
    @{
        name   = 'sherpa-onnx-static-link-onnxruntime-2.0.4.aar'
        size   = 42076452
        sha256 = '0a8a733aeec4da28f0a22375606ee1c7d8b9c7125babd707a9a0d4e3a3975087'
        url    = 'https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-static-link-onnxruntime-2.0.4.aar'
        source = 'github.com/k2-fsa/sherpa-onnx (release v2.0.4, Apache-2.0)'
    },
    @{
        name   = 'futo-swipe-release.aar'
        size   = 5368945
        sha256 = 'fede88b0421a06f004597212cd0ee1e1e6ee540cb6ee173f2e79ce0969c8b8d1'
        url    = $null
        source = 'upstream submodule libs @ 87d9a2d (community build without scoringPath)'
    },
    @{
        name   = 'mozc-release.aar'
        size   = 8078536
        sha256 = '968b15dc59fde784ad68fe7cc43e773dedaeb0b14a1642eb0ba0af23adc9b138'
        url    = $null
        source = 'upstream submodule libs @ 87d9a2d (gitlab.futo.org/keyboard/mozc-lib)'
    },
    @{
        name   = 'pocketfft-release.aar'
        size   = 407079
        sha256 = 'e3abf4e66f949966621d4e4056a25ce2d37361dbf01518740f429c6cb0debabb'
        url    = $null
        source = 'upstream submodule libs @ 87d9a2d (gitlab.futo.org/alex/pocketfft-jni)'
    },
    @{
        name   = 'rime-release.aar'
        size   = 5913064
        sha256 = 'b2757f062310de29d69cab9cdb26215de5e3b2bf31a6ffee2557478dfb9d90a3'
        url    = $null
        source = 'upstream submodule libs @ 87d9a2d (gitlab.futo.org/keyboard/RimeJni)'
    },
    @{
        name   = 'tensorflow-lite-support-api.aar'
        size   = 85540
        sha256 = '1d3bffb2e49e21efa969c9036339261574939e1cb241d7dd2635874c4fd2039b'
        url    = $null
        source = 'upstream submodule libs @ 87d9a2d (github.com/tensorflow/tensorflow)'
    },
    @{
        name   = 'tensorflow-lite-support.aar'
        size   = 825
        sha256 = '1c1d10b8cec85efbe8024e755641cb044f1f10e204db773f868c327d398fc5fa'
        url    = $null
        source = 'upstream submodule libs @ 87d9a2d (github.com/tensorflow/tensorflow)'
    },
    @{
        name   = 'tensorflow-lite.aar'
        size   = 4089255
        sha256 = '845327f51ef458cf6cd8357af9d235b1a312e69c87a5370f370d36d6595867f8'
        url    = $null
        source = 'upstream submodule libs @ 87d9a2d (github.com/tensorflow/tensorflow)'
    },
    @{
        name   = 'vad-release.aar'
        size   = 157925
        sha256 = '36a503ca6f48d28c27e32da5b06e1e98f88e75150fc9ece0e8b011a786a247c9'
        url    = $null
        source = 'upstream submodule libs @ 87d9a2d (github.com/abb128/android-vad)'
    }
)

New-Item -ItemType Directory -Force -Path $libsDir | Out-Null

$failures = 0
foreach ($lib in $libraries) {
    $target = Join-Path $libsDir $lib.name
    if (-not (Test-Path $target)) {
        if (-not $VerifyOnly -and $lib.url) {
            Write-Output "DOWNLOADING $($lib.name) from $($lib.url) ..."
            & curl.exe -L --fail --retry 3 -o $target $lib.url
        } else {
            Write-Output "MISSING   $($lib.name) (source: $($lib.source))"
            $failures++
            continue
        }
    }

    $actualSize = (Get-Item -LiteralPath $target).Length
    $actualSha = (Get-FileHash -Algorithm SHA256 -LiteralPath $target).Hash.ToLowerInvariant()
    if ($actualSize -ne $lib.size -or $actualSha -ne $lib.sha256.ToLowerInvariant()) {
        Write-Output "MISMATCH  $($lib.name): size=$actualSize (expected $($lib.size)), sha256=$actualSha (expected $($lib.sha256))"
        $failures++
    } else {
        Write-Output "OK        $($lib.name) ($actualSize B)"
    }
}

if ($failures -gt 0) {
    Write-Error "Library verification failed: $failures problem(s)."
    exit 1
}
Write-Output "ALL $($libraries.Count) LIBRARIES VERIFIED."
