package library.featureflag

import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoNumber

@Serializable
data class FeatureFlagState(
    @ProtoNumber(1) val name: String,
    @ProtoNumber(2) val enabled: Boolean,
) {
    companion object {
        fun stub(name: String = "booking_subscription", enabled: Boolean = false): FeatureFlagState {
            return FeatureFlagState(name, enabled)
        }
    }
}
