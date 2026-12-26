package library.featureflag.impl

import com.bookk.core.domain.datasource.transaction.TransactionManager
import library.featureflag.FeatureFlagDataSource
import library.featureflag.FeatureFlagState
import library.featureflag.GetAppFeatureFlags

internal class GetAppFeatureFlagsImpl(
    private val featureFlagDataSource: FeatureFlagDataSource,
    private val transactionManager: TransactionManager,
) : GetAppFeatureFlags {

    override suspend fun invoke(): Result<List<FeatureFlagState>> = transactionManager.transaction {
        featureFlagDataSource.getVisibleToApps()
    }
}
