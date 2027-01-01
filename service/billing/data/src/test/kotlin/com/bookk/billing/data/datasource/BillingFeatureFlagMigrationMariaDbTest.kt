package com.bookk.billing.data.datasource

import com.bookk.billing.domain.api.BILLING_SCHEMA
import com.bookk.billing.domain.api.entity.BillingFeatureFlag
import library.featureflag.impl.test.FeatureFlagMigrationContract

internal class BillingFeatureFlagMigrationMariaDbTest : FeatureFlagMigrationContract(
    serviceSchema = BILLING_SCHEMA,
    flags = BillingFeatureFlag.entries,
)
