package library.email

data class PreparedEmailCode(
    val verification: EmailVerificationStarted,
    val code: String,
) {
    companion object {
        fun stub(
            verification: EmailVerificationStarted = EmailVerificationStarted.stub(),
            code: String = "123456",
        ): PreparedEmailCode {
            return PreparedEmailCode(verification, code)
        }
    }
}
