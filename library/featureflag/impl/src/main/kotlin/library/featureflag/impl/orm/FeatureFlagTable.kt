package library.featureflag.impl.orm

import org.jetbrains.exposed.v1.core.Table

internal object FeatureFlagTable : Table("feature_flag") {
    val name = varchar("name", 64)
    val enabled = bool("enabled").default(false)
    val visibleToApps = bool("visible_to_apps")

    override val primaryKey = PrimaryKey(name)
}
