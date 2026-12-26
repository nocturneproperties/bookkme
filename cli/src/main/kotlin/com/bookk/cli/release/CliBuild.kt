package com.bookk.cli.release

import com.bookk.cli.CommandRefused
import java.util.Properties

internal data class CliBuild(val version: String, val isRelease: Boolean) {

    override fun toString(): String {
        return if (isRelease) "bookkme $version" else "bookkme $version (from a checkout, check mode only)"
    }

    fun requireRelease() {
        if (!isRelease) {
            throw CommandRefused(
                "This bookkme was built from a checkout, so it only works in check mode. Use a release.",
            )
        }
    }

    fun isOlderThan(other: String): Boolean {
        return numbersOf(version) < numbersOf(other)
    }

    private fun numbersOf(version: String): KotlinVersion {
        val numbers = VERSION.matchEntire(version)?.destructured
            ?: throw CommandRefused("'$version' isn't a bookkme version.")
        val (major, minor, patch) = numbers
        return KotlinVersion(major.toInt(), minor.toInt(), patch.toInt())
    }

    companion object {
        private val VERSION = Regex("""(\d{1,3})\.(\d{1,3})\.(\d{1,3})""")

        fun installed(): CliBuild {
            val properties = Properties()
            CliBuild::class.java.getResourceAsStream("/version.properties").use(properties::load)
            return CliBuild(
                version = properties.getProperty("version"),
                isRelease = properties.getProperty("release").toBoolean(),
            )
        }
    }
}
