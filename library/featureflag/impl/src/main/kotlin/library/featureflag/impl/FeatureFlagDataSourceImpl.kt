package library.featureflag.impl

import com.bookk.core.data.DataSource
import library.featureflag.FeatureFlag
import library.featureflag.FeatureFlagDataSource
import library.featureflag.FeatureFlagState
import library.featureflag.impl.orm.FeatureFlagTable
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll

internal class FeatureFlagDataSourceImpl : DataSource(), FeatureFlagDataSource {

    override suspend fun getVisibleToApps(): List<FeatureFlagState> = dbQuery {
        FeatureFlagTable
            .selectAll()
            .where { FeatureFlagTable.visibleToApps eq true }
            .orderBy(FeatureFlagTable.name)
            .map { it.toState() }
    }

    override suspend fun isEnabled(flag: FeatureFlag): Boolean = dbQuery {
        FeatureFlagTable
            .select(FeatureFlagTable.enabled)
            .where { FeatureFlagTable.name eq flag.flagName }
            .any { it[FeatureFlagTable.enabled] }
    }

    private fun ResultRow.toState(): FeatureFlagState {
        return FeatureFlagState(name = this[FeatureFlagTable.name], enabled = this[FeatureFlagTable.enabled])
    }
}
