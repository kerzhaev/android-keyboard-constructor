/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.voicepostprocess

import kotlinx.coroutines.CancellationException
import org.futo.inputmethod.latin.engine.provider.AndroidProviderLogger
import org.futo.inputmethod.latin.engine.provider.ProviderConfig
import org.futo.inputmethod.latin.engine.provider.ProviderHttpTransport
import org.futo.inputmethod.latin.engine.provider.ProviderHttpClient
import org.futo.inputmethod.latin.engine.provider.ProviderLogger
import org.futo.inputmethod.latin.engine.provider.ProviderSettingsSource
import org.futo.inputmethod.latin.engine.transform.RemoteTransformEngine
import org.futo.inputmethod.latin.engine.transform.TextTransformRequest
import org.futo.inputmethod.latin.engine.transform.TransformKind
import org.futo.inputmethod.latin.network.NetworkPolicy
import org.futo.inputmethod.latin.network.OfflineGuard
import org.futo.inputmethod.latin.network.OfflineOnlyNetworkPolicy

/**
 * The engine of the post-processing that asks the network provider of the user.
 *
 * There is no second HTTP client and no second rule of the network here: the
 * dictated text travels through the engine of the rewriting
 * ([RemoteTransformEngine]), with its transport ([ProviderHttpClient]), its
 * rule of the endpoint, its policy of the network ([OfflineGuard]) and its
 * journal. The request is a rewriting of the kind [TransformKind.CUSTOM] whose
 * instruction is the instruction of the post-processing.
 *
 * THE REFUSALS COME FIRST. Before the engine is called, the choice of the user
 * is asked: the type of the provider, the flag "enabled", the offline mode, the
 * address and the model, and the rule of the endpoint. Any refusal ends the
 * call with [VoiceCleanOutcome.Fallback] and the reason, and nothing leaves the
 * device. The checks are the ones of the engine, in the same order.
 *
 * THE DEADLINE. The deadline of the post-processing is the timeout of the
 * request: the engine reads it from the source of the settings it is given,
 * which is the source of the user with the deadline of this call in place of
 * the timeout of the suggestions. The timeout of the provider belongs to the
 * suggestions of the words (one and a half second by default); the rewriting
 * of a dictated text needs more, and the user chose it in the settings of the
 * post-processing.
 *
 * A FAILURE IS NEVER A TEXT. The engine reports every refusal and every failure
 * of the transport to its logger and logs nothing on the way to success. The
 * cleaner gives the engine a logger that raises a flag, so that it can tell an
 * answer that repeats the text from a failure that returns it: a failure is a
 * [VoiceCleanOutcome.Fallback], never a [VoiceCleanOutcome.Success].
 *
 * @param settingsSource the settings of the provider, read once per call
 * @param transport the transport of the request; the default is the one of the product
 * @param networkPolicy the policy that decides whether a request may leave the
 *        device; null means "the offline switch of the settings", as in the engine
 * @param logger the journal of the provider; the default writes to logcat
 */
class RemoteVoiceCleaner(
    private val settingsSource: ProviderSettingsSource,
    private val transport: ProviderHttpTransport = ProviderHttpClient.defaultTransport,
    private val networkPolicy: NetworkPolicy? = null,
    private val logger: ProviderLogger = AndroidProviderLogger,
) : VoiceTextCleaner {

    override suspend fun clean(rawText: String, instruction: String, timeoutMs: Int): VoiceCleanOutcome {
        val config = try {
            settingsSource.read()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            // The settings cannot be read: no request is made.
            return VoiceCleanOutcome.Fallback(REASON_SETTINGS_UNREADABLE)
        }
        val networkAllowed = OfflineGuard.isAllowed(policyFor(config))
        val refusal = VoicePostProcessPolicy.remoteRefusalReason(config, networkAllowed)
        if (refusal != null) {
            return VoiceCleanOutcome.Fallback(refusal)
        }

        val flag = FlaggingLogger(logger)
        val deadlineMs = VoicePostProcessPolicy.effectiveTimeoutMs(timeoutMs).toLong()
        val engine = RemoteTransformEngine(
            settingsSource = ProviderSettingsSource { config.copy(timeoutMs = deadlineMs.toInt()) },
            transport = transport,
            logger = flag,
            networkPolicy = networkPolicy,
        )
        val result = engine.transform(
            TextTransformRequest(
                text = rawText,
                kind = TransformKind.CUSTOM,
                language = "",
                instruction = VoicePostProcessPolicy.effectiveInstruction(instruction),
                deadlineMs = deadlineMs,
            ),
        )
        if (flag.raised) {
            // The engine refused or failed: the text it returns is the original.
            return VoiceCleanOutcome.Fallback(REASON_REMOTE_FAILED)
        }
        if (result.engineId != RemoteTransformEngine.ID) {
            return VoiceCleanOutcome.Fallback(REASON_REMOTE_FAILED)
        }
        return VoiceCleanOutcome.Success(result.transformed, VoicePostProcessStage.REMOTE.engine)
    }

    /** The policy of the network: the one that was given, or the offline switch of the settings. */
    private fun policyFor(config: ProviderConfig): NetworkPolicy =
        networkPolicy ?: OfflineOnlyNetworkPolicy { config.offlineOnly }

    /**
     * The logger of the engine with a flag: the flag says whether the engine
     * reported anything, and the engine reports only refusals and failures.
     */
    private class FlaggingLogger(private val next: ProviderLogger) : ProviderLogger {
        @Volatile
        var raised = false
            private set

        override fun log(message: String) {
            raised = true
            next.log(message)
        }
    }

    private companion object {
        /** The settings of the provider could not be read. */
        const val REASON_SETTINGS_UNREADABLE: String = "settings_unreadable"

        /** The engine of the rewriting refused the request, or its transport failed. */
        const val REASON_REMOTE_FAILED: String = "remote_failed"
    }
}
