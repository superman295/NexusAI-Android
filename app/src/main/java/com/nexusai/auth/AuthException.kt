package com.nexusai.auth

/**
 * Login or token failure. [status] is the HTTP code from the endpoint, or null (network/parsing/local validation).
 * [code] is the endpoint's OAuth error code when it gave one. [stage]/[exceptionType] explain where and how it failed.
 */
class AuthException(
    message: String,
    val status: Int? = null,
    val code: String? = null,
    val stage: String? = null,
    val exceptionType: String? = null,
    cause: Throwable? = null,
) : Exception(message, cause)
