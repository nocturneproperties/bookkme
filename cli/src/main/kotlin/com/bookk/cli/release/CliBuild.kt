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

    companion object {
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
