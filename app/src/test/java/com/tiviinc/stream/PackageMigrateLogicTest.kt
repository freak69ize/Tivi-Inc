package com.tiviinc.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PackageMigrateLogicTest {
    @Test fun copiesMissingFilesAndLeavesExistingOnes() {
        val root = File("build/tmp-migrate").apply { deleteRecursively(); mkdirs() }
        val src = File(root, "src").apply { mkdirs() }
        val dest = File(root, "dest").apply { mkdirs() }
        File(src, "pl_1.m3u").writeText("old")
        File(src, "keep.xml").writeText("old-pref")
        File(src, "ipvio_migrate.xml").writeText("nope")
        File(File(src, "nested"), "a.bin").apply { parentFile?.mkdirs(); writeText("bin") }
        File(dest, "keep.xml").writeText("mine")
        val n = PackageMigrateLogic.copyTree(src, dest)
        assertEquals(2, n)
        assertEquals("old", File(dest, "pl_1.m3u").readText())
        assertEquals("mine", File(dest, "keep.xml").readText())
        assertEquals("bin", File(dest, "nested/a.bin").readText())
        assertTrue(!File(dest, "ipvio_migrate.xml").exists())
        assertEquals("old", File(src, "pl_1.m3u").readText())
        root.deleteRecursively()
    }
}
