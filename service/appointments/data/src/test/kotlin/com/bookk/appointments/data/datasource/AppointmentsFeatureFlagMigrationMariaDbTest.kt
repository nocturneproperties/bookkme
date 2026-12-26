package com.bookk.appointments.data.datasource

import com.bookk.appointments.domain.api.APPOINTMENTS_SCHEMA
import com.bookk.appointments.domain.api.entity.AppointmentsFeatureFlag
import library.featureflag.impl.test.FeatureFlagMigrationContract

internal class AppointmentsFeatureFlagMigrationMariaDbTest : FeatureFlagMigrationContract(
    serviceSchema = APPOINTMENTS_SCHEMA,
    flags = AppointmentsFeatureFlag.entries,
)
