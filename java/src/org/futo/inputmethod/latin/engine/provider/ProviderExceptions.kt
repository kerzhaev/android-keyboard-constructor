/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.engine.provider

/**
 * Base class of the provider failures.
 *
 * These exceptions never carry the API key, the request body or the response body: only
 * information that is safe to log.
 *
 * The original cause is kept as the exception cause for diagnostics only: it is never
 * logged and never shown to the user, because the message of a low level failure may
 * contain request details and the API key.
 */
open class ProviderException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The provider did not answer within the effective deadline. */
class ProviderTimeoutException(val timeoutMs: Int) :
    ProviderException("Provider request timed out after ${timeoutMs}ms")

/** The provider answered with a status code outside of the 2xx range. */
class ProviderHttpException(val statusCode: Int) :
    ProviderException("Provider responded with HTTP status $statusCode")

/**
 * The request could not be delivered or its answer could not be read.
 *
 * The message is reduced to the type name of the cause: the message of a low level failure
 * may contain request details and must not be propagated. The cause itself is kept for
 * diagnostics.
 */
class ProviderTransportException(cause: Throwable? = null) :
    ProviderException(
        "Provider request failed" +
            (cause?.javaClass?.simpleName?.let { " ($it)" } ?: ""),
        cause,
    )

/** The provider answered with something that is not a chat completion. */
class ProviderResponseException :
    ProviderException("Provider returned an unexpected response")

/** The provider answered with a body bigger than the accepted limit. */
class ProviderResponseTooLargeException(val limitBytes: Int) :
    ProviderException("Provider response exceeds the accepted limit of $limitBytes bytes")

/** The provider settings cannot be used, for example a malformed base URL. */
class ProviderConfigurationException(message: String) :
    ProviderException(message)
