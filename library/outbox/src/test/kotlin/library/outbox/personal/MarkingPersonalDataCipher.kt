package library.outbox.personal

import com.bookk.core.data.eventstreaming.DataSubject
import com.bookk.core.data.eventstreaming.DataSubjectIds
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import java.util.concurrent.ConcurrentHashMap

@Serializable
private class MarkedPayload(
    @ProtoNumber(1) val subject: DataSubjectIds,
    @ProtoNumber(2) val payload: ByteArray,
)

class MarkingPersonalDataCipher : PersonalDataCipher {
    private val erased = ConcurrentHashMap.newKeySet<DataSubjectIds>()

    fun erase(subject: DataSubject) {
        erased += DataSubjectIds.of(subject)
    }

    override suspend fun seal(topic: String, subject: DataSubject, payload: ByteArray): ByteArray? {
        if (DataSubjectIds.of(subject) in erased) return null
        return sealed(subject, payload)
    }

    override suspend fun open(topic: String, sealed: ByteArray): OpenedPayload? {
        val marked = marked(sealed)
        if (marked.subject in erased) return null
        return OpenedPayload(marked.payload, marked.subject.toDataSubject())
    }

    companion object {
        fun sealed(subject: DataSubject, payload: ByteArray): ByteArray {
            val marked = MarkedPayload(DataSubjectIds.of(subject), payload)
            return ProtoBuf.encodeToByteArray(MarkedPayload.serializer(), marked)
        }

        fun plaintextOf(sealed: ByteArray): ByteArray {
            return marked(sealed).payload
        }

        private fun marked(sealed: ByteArray): MarkedPayload {
            return runCatching { ProtoBuf.decodeFromByteArray(MarkedPayload.serializer(), sealed) }
                .getOrElse { throw UnreadableSealedPayload("Not a marked payload", it) }
        }
    }
}
