package com.nexusai.runtime

/** Client-side validation for the manual runtime file-transfer form. Transport errors remain authoritative. */
object RuntimeManualTransfer {
    enum class Problem {
        RUNTIME_REQUIRED,
        LOCAL_REQUIRED,
        REMOTE_REQUIRED,
        CONTROL_CHARACTERS,
        DOCKER_URI_REQUIRED,
        INVALID_DOCKER_URI,
        SSH_CONTAINER_URI_UNSUPPORTED,
    }

    fun validate(runtimeId: String, localPath: String, remotePath: String): Problem? {
        val id = runtimeId.trim()
        if (id.isBlank()) return Problem.RUNTIME_REQUIRED
        val local = localPath.trim()
        val remote = remotePath.trim()
        if (local.isBlank()) return Problem.LOCAL_REQUIRED
        if (remote.isBlank()) return Problem.REMOTE_REQUIRED
        if (hasControlCharacters(local) || hasControlCharacters(remote)) return Problem.CONTROL_CHARACTERS
        if (id.startsWith("docker:")) {
            if (!remote.startsWith("container://")) return Problem.DOCKER_URI_REQUIRED
            return try {
                DockerCommandSupport.parseContainerUri(remote)
                null
            } catch (_: IllegalArgumentException) {
                Problem.INVALID_DOCKER_URI
            }
        }
        if (id.startsWith("ssh:") && remote.startsWith("container://")) {
            return Problem.SSH_CONTAINER_URI_UNSUPPORTED
        }
        return null
    }

    private fun hasControlCharacters(value: String): Boolean = value.any { it.isISOControl() }
}
