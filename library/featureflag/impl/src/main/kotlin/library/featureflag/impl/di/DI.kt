package library.featureflag.impl.di

import library.featureflag.FeatureFlagDataSource
import library.featureflag.GetAppFeatureFlags
import library.featureflag.impl.FeatureFlagDataSourceImpl
import library.featureflag.impl.GetAppFeatureFlagsImpl
import org.koin.dsl.ScopeDSL

fun ScopeDSL.featureFlags() {
    scoped<FeatureFlagDataSource> { FeatureFlagDataSourceImpl() }
    scoped<GetAppFeatureFlags> { GetAppFeatureFlagsImpl(get(), get()) }
}
