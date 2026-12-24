package com.example

import com.example.core.engine.VmArchitecture
import com.example.core.engine.VmNetworkMode
import com.example.core.engine.VmProfile
import com.example.core.engine.VmProfileStore
import com.example.core.engine.VmProfileValidator
import com.example.core.engine.VmSnapshotInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class VmModelsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `validates VM hardware bounds and rejects invalid specs`() {
        assertNull(VmProfileValidator.validate(VmProfile(name = "KaliLab", cpuCores = 4, memoryMb = 4096, diskSizeGb = 20)))
        assertNotNull(VmProfileValidator.validate(VmProfile(name = "   ")))
        assertNotNull(VmProfileValidator.validate(VmProfile(name = "BadCpu", cpuCores = 0)))
        assertNotNull(VmProfileValidator.validate(VmProfile(name = "BadRam", memoryMb = 64)))
        assertNotNull(VmProfileValidator.validate(VmProfile(name = "BadDisk", diskSizeGb = 1)))
    }

    @Test
    fun `persists and restores VM profiles with snapshots cleanly`() {
        val storeFile = tempFolder.newFile("vm_profiles.json")
        val store = VmProfileStore(storeFile)
        val profile = VmProfile(
            id = "vm1234",
            name = "Sandbox-Ubuntu",
            arch = VmArchitecture.X86_64,
            cpuCores = 2,
            memoryMb = 2048,
            diskSizeGb = 16,
            networkMode = VmNetworkMode.ISOLATED_USER,
            snapshots = listOf(VmSnapshotInfo(id = "snap1", name = "clean-boot", createdAtMs = 123456L, sizeLabel = "qcow2"))
        )
        store.saveAll(listOf(profile))

        val loaded = store.loadAll()
        assertEquals(1, loaded.size)
        assertEquals("Sandbox-Ubuntu", loaded.first().name)
        assertEquals("clean-boot", loaded.first().snapshots.single().name)
        assertEquals(VmNetworkMode.ISOLATED_USER, loaded.first().networkMode)
    }
}
