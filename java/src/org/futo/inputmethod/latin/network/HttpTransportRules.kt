/*
 * SPDX-License-Identifier: Apache-2.0
 *
 * Keyboard Constructor project - additions to FUTO Keyboard.
 * The upstream FUTO Keyboard code in this repository is licensed under the
 * FUTO Source First License 1.1-kb (see LICENSE.md); these new files are ours
 * and are licensed under Apache-2.0.
 */

package org.futo.inputmethod.latin.network

import java.net.HttpURLConnection

/**
 * The rules of the HTTP connections of the tree, in ONE place.
 *
 * The tree has three HTTP transports: the provider of the suggestions, the service of
 * the speech and the download of the model packages. The bodies of the three are
 * different (a text, bytes, a stream), but the rules that decide the fate of the
 * connection are the same, and they are decided HERE, once:
 *
 *  - the rule of the redirects: [followRedirects];
 *  - the rule of the timeouts: [connectTimeoutMs] and [readTimeoutMs];
 *  - the rule of the lifecycle: [useConnection], [useConnectionHandingItOver] and
 *    [closeHandedOverConnection].
 *
 * A transport does not decide any of them by itself: it asks. A change of a rule is a
 * change of this file alone, and the tests of the file prove that the rules are really
 * applied and not only written down.
 */
object HttpTransportRules {

    /**
     * The kind of a request: what the rules of the connection differ on.
     */
    enum class Kind {

        /**
         * A request that carries the secret of the user.
         *
         * The provider of the suggestions and the service of the speech send the key of
         * the user in the header `Authorization`. Their transports treat EVERY one of
         * their requests as a request that carries the secret, whether the header is
         * there or not: the rule is decided by the transport and never by the content of
         * the request.
         */
        CARRIES_SECRET,

        /**
         * The download of a model package.
         *
         * The payload of a package is public, it is verified against the checksum of
         * the manifest of the package and it carries no secret of the user.
         */
        MODEL_PACKAGE_DOWNLOAD,
    }

    /**
     * The budget of a request, as the rule of the timeouts sees it.
     *
     * @property requestDeadlineMs the effective deadline of the request of the caller.
     * @property packageConnectTimeoutMs the connect budget of the download of a package.
     * @property packageReadTimeoutMs the read budget of the download of a package.
     */
    data class TimeoutBudget(
        val requestDeadlineMs: Int = 0,
        val packageConnectTimeoutMs: Int = HttpTransportRules.PACKAGE_CONNECT_TIMEOUT_MS,
        val packageReadTimeoutMs: Int = HttpTransportRules.PACKAGE_READ_TIMEOUT_MS,
    )

    /**
     * The connect budget of the download of a model package, in milliseconds.
     *
     * The value is the one the downloader has always used; it only moved here, so that
     * the budget of the download is decided together with the rule that reads it.
     */
    const val PACKAGE_CONNECT_TIMEOUT_MS: Int = 15_000

    /**
     * The read budget of the download of a model package, in milliseconds.
     *
     * The value is the one the downloader has always used; it only moved here, so that
     * the budget of the download is decided together with the rule that reads it.
     */
    const val PACKAGE_READ_TIMEOUT_MS: Int = 30_000

    // ------------------------------------------------- the rule of the redirects

    /**
     * THE RULE OF THE REDIRECTS.
     *
     * A request that carries the secret of the user is NEVER redirected to a host that
     * the other side chooses: the header `Authorization`, which holds the key of the
     * user, would be sent to that host, and the host is chosen by the answer of the
     * service and not by the user.
     *
     * The download of a model package DOES follow the redirects: the payload is public,
     * it is verified against the checksum of the manifest of the package, and the hosts
     * of the packages move their files. This is an explicit decision, taken here and
     * not by the accident of an implementation.
     */
    fun followRedirects(kind: Kind): Boolean = when (kind) {
        Kind.CARRIES_SECRET -> false
        Kind.MODEL_PACKAGE_DOWNLOAD -> true
    }

    // -------------------------------------------------- the rule of the timeouts

    /**
     * THE RULE OF THE TIMEOUTS.
     *
     * The effective deadline of the request is the deadline of the caller: the connect
     * timeout and the read timeout of the connection are that deadline, so that a slow
     * server cannot hold the call longer than the deadline of the request.
     *
     * The download of a model package is the documented exception: the payload is
     * hundreds of megabytes and the deadline of a request is the deadline of one small
     * answer, therefore the download has its own and longer budget, for its own reason.
     */
    fun connectTimeoutMs(kind: Kind, budget: TimeoutBudget): Int = when (kind) {
        Kind.CARRIES_SECRET -> budget.requestDeadlineMs
        Kind.MODEL_PACKAGE_DOWNLOAD -> budget.packageConnectTimeoutMs
    }

    /**
     * The read timeout of the connection, as the rule of the timeouts decides it.
     *
     * The rule is the rule of [connectTimeoutMs]: the deadline of the request, with the
     * documented exception of the download of a model package.
     */
    fun readTimeoutMs(kind: Kind, budget: TimeoutBudget): Int = when (kind) {
        Kind.CARRIES_SECRET -> budget.requestDeadlineMs
        Kind.MODEL_PACKAGE_DOWNLOAD -> budget.packageReadTimeoutMs
    }

    // ----------------------------------------------- the rule of the lifecycle

    /**
     * THE RULE OF THE LIFECYCLE.
     *
     * The connection has exactly ONE owner at every moment, and it is closed EXACTLY
     * ONCE, on every path, including the failure paths.
     *
     * While the transport works on the connection, the transport owns it:
     * [useConnection] closes it when the work is over and when the work fails.
     *
     * When the transport hands the connection over to its caller (the download of a
     * package hands a live connection and a live stream over), the ownership passes
     * with it: [useConnectionHandingItOver] closes the connection when the work fails,
     * and the caller closes it through [closeHandedOverConnection] when the work
     * succeeded. The transport never closes a connection it has handed over, and the
     * caller never closes a connection it does not own.
     */
    fun <T> useConnection(
        connection: HttpURLConnection,
        block: (HttpURLConnection) -> T,
    ): T {
        try {
            return block(connection)
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Runs [block] with [connection] and closes the connection exactly once when the
     * block fails.
     *
     * When the block succeeds, the connection is handed over to the caller, which
     * becomes its owner: the caller closes it through [closeHandedOverConnection].
     */
    fun <T> useConnectionHandingItOver(
        connection: HttpURLConnection,
        block: (HttpURLConnection) -> T,
    ): T {
        try {
            return block(connection)
        } catch (e: Throwable) {
            connection.disconnect()
            throw e
        }
    }

    /**
     * Closes the connection that was handed over to the caller.
     *
     * The response of the caller owns the connection from the moment it received it, and
     * it closes it exactly once, through this function.
     */
    fun closeHandedOverConnection(connection: HttpURLConnection) {
        connection.disconnect()
    }
}
