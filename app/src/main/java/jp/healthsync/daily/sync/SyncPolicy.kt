package jp.healthsync.daily.sync

enum class WorkDecision {
    SUCCESS,
    RETRY,
    FAILURE,
}

/**
 * 2xx is done. 408, 429, and 5xx are transient, as are network failures.
 * Other 4xx and missing configuration are not retried.
 * [runAttemptCount] is WorkManager's 0-based counter for the current run.
 */
fun decideSync(result: SendKind, runAttemptCount: Int, maxAttempts: Int = 5): WorkDecision {
    val transient = when (result) {
        SendKind.OK -> return WorkDecision.SUCCESS
        SendKind.CONFIG -> false
        SendKind.NETWORK -> true
        SendKind.HTTP_TRANSIENT -> true
        SendKind.HTTP_FINAL -> false
    }
    if (!transient) return WorkDecision.FAILURE
    return if (runAttemptCount < maxAttempts - 1) WorkDecision.RETRY else WorkDecision.FAILURE
}

enum class SendKind {
    OK,
    CONFIG,
    NETWORK,
    HTTP_TRANSIENT,
    HTTP_FINAL,
}

fun httpKind(status: Int): SendKind {
    return if (status == 408 || status == 429 || status in 500..599) {
        SendKind.HTTP_TRANSIENT
    } else {
        SendKind.HTTP_FINAL
    }
}

/**
 * One worker run can cover several days. Any remaining transient failure keeps
 * the WorkManager backoff. Final failures still return [WorkDecision.FAILURE],
 * and the durable queue keeps those days until a later send succeeds.
 */
fun decideSyncResults(
    results: List<SendResult>,
    runAttemptCount: Int,
    maxAttempts: Int = 5,
): WorkDecision {
    if (results.isEmpty() || results.all { it is SendResult.Ok }) return WorkDecision.SUCCESS
    val kinds = results.map { it.kind() }.filter { it != SendKind.OK }
    if (kinds.any { it == SendKind.NETWORK || it == SendKind.HTTP_TRANSIENT }) {
        val transient = if (kinds.any { it == SendKind.HTTP_TRANSIENT }) {
            SendKind.HTTP_TRANSIENT
        } else {
            SendKind.NETWORK
        }
        return decideSync(transient, runAttemptCount, maxAttempts)
    }
    return WorkDecision.FAILURE
}

/** Queue catch-up keeps retrying transient errors. The queue itself is never cleared by giving up. */
fun decideQueueRetry(kind: SendKind): WorkDecision {
    return when (kind) {
        SendKind.OK -> WorkDecision.SUCCESS
        SendKind.NETWORK, SendKind.HTTP_TRANSIENT -> WorkDecision.RETRY
        SendKind.CONFIG, SendKind.HTTP_FINAL -> WorkDecision.FAILURE
    }
}

fun decideQueueRetry(results: List<SendResult>, location: SendKind?): WorkDecision {
    val health = if (results.isEmpty()) SendKind.OK else worstKind(results.map { it.kind() })
    val combined = worstKind(listOfNotNull(health, location))
    return decideQueueRetry(combined)
}

fun worstKind(kinds: List<SendKind>): SendKind {
    if (kinds.any { it == SendKind.NETWORK }) return SendKind.NETWORK
    if (kinds.any { it == SendKind.HTTP_TRANSIENT }) return SendKind.HTTP_TRANSIENT
    if (kinds.any { it == SendKind.CONFIG }) return SendKind.CONFIG
    if (kinds.any { it == SendKind.HTTP_FINAL }) return SendKind.HTTP_FINAL
    return SendKind.OK
}
