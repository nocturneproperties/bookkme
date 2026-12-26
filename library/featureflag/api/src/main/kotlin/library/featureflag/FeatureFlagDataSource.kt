package library.featureflag

interface FeatureFlagDataSource {
    suspend fun getVisibleToApps(): List<FeatureFlagState>
    suspend fun isEnabled(flag: FeatureFlag): Boolean
}
