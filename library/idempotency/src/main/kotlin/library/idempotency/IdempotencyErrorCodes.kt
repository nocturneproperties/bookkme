package library.idempotency

object IdempotencyErrorCodes {
    private const val BASE = 920000

    const val IDEMPOTENCY_KEY_REUSED = BASE + 1
}
