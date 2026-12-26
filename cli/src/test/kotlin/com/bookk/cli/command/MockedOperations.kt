package com.bookk.cli.command

import com.bookk.cli.Environment
import com.bookk.cli.access.FakeOperationsServer
import com.bookk.cli.account.AccountOperations
import com.bookk.cli.account.Accounts
import com.bookk.cli.backup.BackupOperations
import com.bookk.cli.backup.DrillBackups
import com.bookk.cli.backup.RehearseCheckout
import com.bookk.cli.backup.RehearseVersion
import com.bookk.cli.dev.DevOperations
import com.bookk.cli.event.EventOperations
import com.bookk.cli.flag.FlagOperations
import com.bookk.cli.legal.LegalOperations
import com.bookk.cli.system.FakeConsole
import com.bookk.cli.vault.CreateVault
import com.bookk.cli.vault.EditVault
import com.bookk.cli.vault.TakeOverVault
import com.bookk.cli.vault.UpdateVault
import com.bookk.cli.vault.VaultOperations
import com.bookk.cli.vault.ViewVault
import io.mockk.every
import io.mockk.mockk

internal fun mockVaultOperations(
    createVault: CreateVault = mockk(),
    takeOverVault: TakeOverVault = mockk(),
    updateVault: UpdateVault = mockk(),
    editVault: EditVault = mockk(),
    viewVault: ViewVault = mockk(),
): VaultOperations {
    return mockk {
        every { create } returns createVault
        every { takeOver } returns takeOverVault
        every { update } returns updateVault
        every { edit } returns editVault
        every { view } returns viewVault
    }
}

internal fun mockBackupOperations(
    drillBackups: DrillBackups = mockk(),
    rehearseVersion: RehearseVersion = mockk(),
    rehearseCheckout: RehearseCheckout = mockk(),
): BackupOperations {
    val backups = mockk<BackupOperations>()
    every { backups.drill } returns drillBackups
    every { backups.rehearseVersion } returns rehearseVersion
    every { backups.rehearseCheckout } returns rehearseCheckout
    return backups
}

internal fun unusedAccountOperations(): AccountOperations {
    return AccountOperations(Environment.DEV, Accounts(FakeOperationsServer()), FakeConsole())
}

internal fun mockLegalOperations(): LegalOperations {
    return mockk {
        every { publish } returns mockk()
        every { announce } returns mockk()
    }
}

internal fun mockFlagOperations(): FlagOperations {
    return mockk {
        every { list } returns mockk()
        every { set } returns mockk()
    }
}

internal fun mockEventOperations(): EventOperations {
    return mockk {
        every { list } returns mockk()
        every { replay } returns mockk()
    }
}

internal fun mockDevOperations(): DevOperations {
    return mockk {
        every { rollOut } returns mockk()
        every { stop } returns mockk()
        every { showStatus } returns mockk()
        every { runProxies } returns mockk()
    }
}
