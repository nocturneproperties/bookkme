package library.featureflag.impl

import com.bookk.core.data.test.createTestDatabase
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import library.featureflag.FeatureFlag
import library.featureflag.FeatureFlagState
import library.featureflag.impl.orm.FeatureFlagTable
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

internal class FeatureFlagDataSourceImplTest {

    private enum class TestFlag : FeatureFlag { WAITING_LIST }

    private class SutFixture {
        val db = createTestDatabase(FeatureFlagTable)
        val sut = FeatureFlagDataSourceImpl()

        suspend fun store(flag: FeatureFlagState, visibleToApps: Boolean) = suspendTransaction {
            FeatureFlagTable.insert {
                it[name] = flag.name
                it[enabled] = flag.enabled
                it[this.visibleToApps] = visibleToApps
            }
        }
    }

    @Test
    fun `should return the flags visible to the apps by name, on or off, and never a server-only one`() = runUnitTest {
        given()
        val fixture = SutFixture()
        val turnedOff = FeatureFlagState("waiting_list", enabled = false)
        val turnedOn = FeatureFlagState("subscription_required", enabled = true)
        fixture.store(turnedOff, visibleToApps = true)
        fixture.store(turnedOn, visibleToApps = true)
        fixture.store(FeatureFlagState("server_only", enabled = true), visibleToApps = false)

        whenn()
        val flags = suspendTransaction { fixture.sut.getVisibleToApps() }

        then()
        assertEquals(listOf(turnedOn, turnedOff), flags)
    }

    @Test
    fun `should read a flag as on only when it is stored as on`() = runUnitTest {
        given()
        val flag = TestFlag.WAITING_LIST
        val states = listOf(null, false, true)

        whenn()
        val readings = states.map { state ->
            val fixture = SutFixture()
            if (state != null) fixture.store(FeatureFlagState("waiting_list", state), visibleToApps = false)
            suspendTransaction { fixture.sut.isEnabled(flag) }
        }

        then()
        assertEquals(listOf(false, false, true), readings)
    }
}
