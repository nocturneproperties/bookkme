package library.featureflag

interface FeatureFlag {
    val name: String

    val flagName: String
        get() {
            return name.lowercase()
        }
}
