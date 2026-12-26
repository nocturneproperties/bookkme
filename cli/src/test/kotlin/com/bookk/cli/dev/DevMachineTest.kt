package com.bookk.cli.dev

import com.bookk.core.test.given
import com.bookk.core.test.runUnitTest
import com.bookk.core.test.then
import com.bookk.core.test.whenn
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Path
import kotlin.io.path.readLines

internal class DevMachineTest {

    @Test
    fun `should look for the VPN in the network the servers use`() = runUnitTest {
        given()
        val settings = Path.of("../deployment/ansible/inventory/group_vars/all/main.yml")

        whenn()
        val lines = settings.readLines()

        then()
        assertTrue("vpn_network_prefix: \"${DevMachine.VPN_NETWORK}\"" in lines)
    }
}
