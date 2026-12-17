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
 */
open class ProviderException(message: String) : Exception(message)

/** The provider did not answer within the configured timeout. */
class ProviderTimeoutException(val timeoutMs: Int) :
    ProviderException("Provider request timed out after ${timeoutMs}ms")

/** The provider answered with a status code outside of the 2xx range. */
class ProviderHttpException(val statusCode: Int) :
    ProviderException("Provider responded with HTTP status $statusCode")

/**
 * The request could not be delivered or its answer could not be read.
 *
 * The cause is reduced to its type name: the message of a low level failure may contain
 * request details and must not be propagated.
 */
class ProviderTransportException(cause: Throwable? = null) :
    ProviderException(
        "Provider request failed" +
            (cause?.javaClass?.simpleName?.let { " ($it)" } ?: "")
    )

/** The provider answered with something that is not a chat completion. */
class ProviderResponseException :
    ProviderException("Provider returned an unexpected response")

/** The provider settings cannot be used, for example a malformed base URL. */
class ProviderConfigurationException(message: String) :
    ProviderException(message)
