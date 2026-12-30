/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.provider

import kotlinx.coroutines.runBlocking
import org.futo.inputmethod.latin.NgramContext
import org.futo.inputmethod.latin.engine.ProviderType
import org.futo.inputmethod.latin.engine.SuggestRequest
import org.futo.inputmethod.latin.network.OfflineOnlyNetworkPolicy
import org.futo.inputmethod.latin.settings.SettingsValuesForSuggestion
import org.futo.inputmethod.latin.uix.settings.pages.provider.ProviderConnectionFailureKind
import org.futo.inputmethod.latin.uix.settings.pages.provider.ProviderConnectionTestResult
import org.futo.inputmethod.latin.uix.settings.pages.provider.ProviderSettingsReader
import org.futo.inputmethod.latin.uix.settings.pages.provider.ProviderSettingsSnapshot
import org.futo.inputmethod.latin.uix.settings.pages.provider.ProviderSettingsWriter
import org.futo.inputmethod.latin.uix.settings.pages.provider.ProviderViewModel
import org.futo.inputmethod.latin.uix.settings.pages.provider.ProviderWarning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class ProviderResilienceTest {

    @Test
    fun circuitBreakerOpensAfterConsecutiveFailuresAndResetsOnCooldownOrEndpointChange() = runBlocking {
        val now = AtomicLong(1_000L)
        val calls = AtomicInteger(0)
        var currentUrl = "https://api.example.com/v1"
        var shouldFail = true

        val engine = RemoteProviderEngine(
            settingsSource = ProviderSettingsSource {
                ProviderConfig(
                    type = ProviderType.OPENAI_COMPATIBLE.id,
                    baseUrl = currentUrl,
                    apiKey = "sk-test",
                    model = "gpt-test",
                    maxContextTokens = 16,
                    timeoutMs = 1500,
                    enabled = true,
                    offlineOnly = false,
                )
            },
            transport = ProviderHttpTransport {
                calls.incrementAndGet()
                if (shouldFail) throw IOException("connection refused")
                ProviderHttpResponse(
                    statusCode = 200,
                    body = """{"choices":[{"message":{"content":"hello world"}}]}""",
                )
            },
            logger = ProviderLogger { },
            networkPolicy = OfflineOnlyNetworkPolicy { false },
            circuitFailureThreshold = 3,
            circuitCooldownMs = 30_000L,
            clockMs = { now.get() },
        )

        val req = SuggestRequest(
            text = "hel",
            cursorPosition = 3,
            language = "en",
            ngramContext = NgramContext(NgramContext.WordInfo("hello")),
            proximityInfoHandle = 0L,
            limit = 3,
            deadlineMs = 1500L,
        )

        // 3 consecutive failures trip the circuit breaker.
        repeat(3) { engine.suggest(req) }
        assertEquals(3, calls.get())

        // While open, the transport is NOT called.
        engine.suggest(req)
        assertEquals(3, calls.get())

        // Changing endpoint resets the breaker immediately.
        currentUrl = "https://api2.example.com/v1"
        shouldFail = false
        val afterChange = engine.suggest(req)
        assertEquals(4, calls.get())
        assertTrue(afterChange.isNotEmpty())

        // Trip again, then advance past cooldown.
        shouldFail = true
        repeat(3) { engine.suggest(req) }
        assertEquals(7, calls.get())
        engine.suggest(req)
        assertEquals(7, calls.get())

        now.addAndGet(30_001L)
        shouldFail = false
        val afterCooldown = engine.suggest(req)
        assertEquals(8, calls.get())
        assertTrue(afterCooldown.isNotEmpty())
    }

    @Test
    fun settingsValuesForSuggestionCarriesSensitiveFieldFlagWithSafeDefault() {
        val normal = SettingsValuesForSuggestion(false, true)
        assertFalse(normal.mIsSensitiveField)

        val sensitive = SettingsValuesForSuggestion(false, true, true)
        assertTrue(sensitive.mIsSensitiveField)
    }

    @Test
    fun providerViewModelCapsTimeoutAtMaxTimeoutMs() = runBlocking {
        val vm = createViewModel(
            ProviderSettingsSnapshot(
                type = ProviderType.OPENAI_COMPATIBLE.id,
                baseUrl = "https://api.example.com/v1",
                apiKey = "sk-test",
                model = "gpt-test",
                maxContextTokens = 32,
                timeoutMs = ProviderViewModel.MAX_TIMEOUT_MS,
                enabled = true,
                offlineOnly = false,
            ),
        )
        assertTrue(vm.state.value.usable)
        assertFalse(ProviderWarning.INVALID_TIMEOUT in vm.state.value.warnings)

        vm.onTimeoutMsChanged(ProviderViewModel.MAX_TIMEOUT_MS + 1)
        assertFalse(vm.state.value.usable)
        assertTrue(ProviderWarning.INVALID_TIMEOUT in vm.state.value.warnings)
    }

    @Test
    fun providerViewModelTestConnectionRespectsOfflineAndReportsStatusWithoutLeakingKey() = runBlocking {
        val calls = AtomicInteger(0)
        val vm = createViewModel(
            ProviderSettingsSnapshot(
                type = ProviderType.OPENAI_COMPATIBLE.id,
                baseUrl = "https://api.example.com",
                apiKey = "sk-super-secret-value",
                model = "gpt-test",
                maxContextTokens = 32,
                timeoutMs = 1500,
                enabled = true,
                offlineOnly = true,
            ),
        )

        vm.testConnection(ProviderHttpTransport {
            calls.incrementAndGet()
            ProviderHttpResponse(200, "{}")
        })
        assertEquals(0, calls.get())
        assertTrue(vm.state.value.connectionTestResult is ProviderConnectionTestResult.Failed)

        vm.onOfflineOnlyChanged(false)
        vm.testConnection(ProviderHttpTransport { req ->
            calls.incrementAndGet()
            assertEquals("GET", req.method)
            assertTrue(req.url.endsWith("/v1/models"))
            assertEquals("Bearer sk-super-secret-value", req.headers["Authorization"])
            ProviderHttpResponse(200, """{"data":[]}""")
        })
        assertEquals(1, calls.get())
        assertEquals(ProviderConnectionTestResult.Ok, vm.state.value.connectionTestResult)

        vm.testConnection(ProviderHttpTransport { ProviderHttpResponse(401, "unauthorized") })
        val failed = vm.state.value.connectionTestResult as ProviderConnectionTestResult.Failed
        assertEquals(ProviderConnectionFailureKind.HTTP_ERROR, failed.kind)
        assertEquals(401, failed.httpStatus)
        assertFalse(vm.state.value.toString().contains("sk-super-secret-value"))
    }

    private suspend fun createViewModel(initial: ProviderSettingsSnapshot): ProviderViewModel {
        var current = initial
        return ProviderViewModel(
            reader = object : ProviderSettingsReader {
                override fun read(): ProviderSettingsSnapshot = current
            },
            writer = object : ProviderSettingsWriter {
                override suspend fun write(snapshot: ProviderSettingsSnapshot) {
                    current = snapshot
                }
            },
        ).also { it.load() }
    }
}
