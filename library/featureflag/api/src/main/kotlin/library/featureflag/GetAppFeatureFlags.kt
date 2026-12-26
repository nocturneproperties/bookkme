package library.featureflag

interface GetAppFeatureFlags {

    suspend operator fun invoke(): Result<List<FeatureFlagState>>
}
