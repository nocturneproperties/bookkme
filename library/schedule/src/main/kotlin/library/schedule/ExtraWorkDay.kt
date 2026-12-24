package library.schedule

import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class ExtraWorkDay(
    @ProtoNumber(1) val date: LocalDate,
    @ProtoNumber(2) val workingTime: List<WorkHour>,
)
