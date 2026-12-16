package com.soniq.app.audio

internal data class ActivationFailure(val candidate: Int, val stage: String, val detail: String)

internal data class ActivationResult<T>(val effect: T?, val failures: List<ActivationFailure>) {
    val active: Boolean get() = effect != null
}

internal fun <T : Any> activateFirstSupported(
    candidates: List<() -> T?>,
    configure: (T) -> Boolean,
    release: (T) -> Unit,
): ActivationResult<T> {
    val failures = mutableListOf<ActivationFailure>()
    for ((index, create) in candidates.withIndex()) {
        val effect = try {
            create()
        } catch (e: Exception) {
            failures += ActivationFailure(index, "CREATE", "${e.javaClass.simpleName}: ${e.message.orEmpty()}")
            null
        }
        if (effect == null) {
            if (failures.none { it.candidate == index }) {
                failures += ActivationFailure(index, "CREATE", "No effect instance was created")
            }
            continue
        }

        val configured = try {
            configure(effect)
        } catch (e: Exception) {
            failures += ActivationFailure(index, "CONFIGURE", "${e.javaClass.simpleName}: ${e.message.orEmpty()}")
            false
        }
        if (configured) return ActivationResult(effect, failures)

        if (failures.none { it.candidate == index }) {
            failures += ActivationFailure(index, "CONFIGURE", "Effect rejected configuration")
        }
        try {
            release(effect)
        } catch (e: Exception) {
            failures += ActivationFailure(index, "RELEASE", "${e.javaClass.simpleName}: ${e.message.orEmpty()}")
        }
    }
    return ActivationResult(null, failures)
}
