package library.featureflag.impl.di

import com.bookk.core.domain.datasource.transaction.TransactionManager
import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import io.mockk.mockk
import library.featureflag.FeatureFlagDataSource
import library.featureflag.GetAppFeatureFlags
import library.featureflag.impl.FeatureFlagDataSourceImpl
import library.featureflag.impl.GetAppFeatureFlagsImpl
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.koin.core.qualifier.named
import org.koin.dsl.koinApplication
import org.koin.dsl.module

internal class FeatureFlagsModuleTest {

    private class SutFixture {
        val qualifier = named("feature-flags-test")
        val serviceModule = module {
            scope(qualifier) {
                scoped<TransactionManager> { mockk() }
                featureFlags()
            }
        }
        val scope = koinApplication { modules(serviceModule) }
            .koin
            .createScope("feature-flags-test-scope", qualifier)
    }

    @Test
    fun `should give a service its flags and the list for the apps`() = runUnitTest {
        given()
        val fixture = SutFixture()

        whenn()
        val dataSource = fixture.scope.get<FeatureFlagDataSource>()
        val getAppFeatureFlags = fixture.scope.get<GetAppFeatureFlags>()

        then()
        assertTrue(dataSource is FeatureFlagDataSourceImpl)
        assertTrue(getAppFeatureFlags is GetAppFeatureFlagsImpl)
    }
}
