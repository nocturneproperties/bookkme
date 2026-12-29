package library.outbox.personal

import com.bookk.core.data.eventstreaming.DataSubject

interface PersonalDataCipher {
    suspend fun seal(topic: String, subject: DataSubject, payload: ByteArray): ByteArray?

    suspend fun open(topic: String, sealed: ByteArray): OpenedPayload?
}

class UnreadableSealedPayload(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)

class StoredPayload(val payload: ByteArray, val personalDataEncrypted: Boolean)

class OpenedPayload(val payload: ByteArray, val dataSubject: DataSubject?)

suspend fun PersonalDataCipher.storedPayload(topic: String, subject: DataSubject?, payload: ByteArray): StoredPayload? {
    if (subject == null) return StoredPayload(payload, personalDataEncrypted = false)
    val sealed = seal(topic, subject, payload) ?: return null
    return StoredPayload(sealed, personalDataEncrypted = true)
}

suspend fun PersonalDataCipher.readablePayload(topic: String, stored: StoredPayload): OpenedPayload? {
    if (!stored.personalDataEncrypted) return OpenedPayload(stored.payload, dataSubject = null)
    return open(topic, stored.payload)
}

object NoPersonalDataCipher : PersonalDataCipher {
    override suspend fun seal(topic: String, subject: DataSubject, payload: ByteArray): ByteArray? {
        throw refusal(topic)
    }

    override suspend fun open(topic: String, sealed: ByteArray): OpenedPayload? {
        throw refusal(topic)
    }

    private fun refusal(topic: String): IllegalStateException {
        return IllegalStateException("Event $topic carries personal data but this service has no keys")
    }
}
