package dev.trellis.feature.plan.tree

import dev.trellis.domain.plan.tree.TreePlanId
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TreePlanDocStoreTest {

    @Test
    fun readsWritesAndDeletesPlanDoc() {
        val home = Files.createTempDirectory("trellis-tree-doc").toFile()
        try {
            val store = TreePlanDocStore(home)
            val planId = TreePlanId("pln_test")
            assertNull(store.read(planId))
            assertFalse(store.exists(planId))

            store.write(planId, "# 目标\n\n- 第一件事")
            assertEquals("# 目标\n\n- 第一件事", store.read(planId))
            assertTrue(store.exists(planId))

            store.delete(planId)
            assertNull(store.read(planId))
            assertFalse(store.exists(planId))
        } finally {
            home.deleteRecursively()
        }
    }

    @Test
    fun rejectsPathTraversalInPlanId() {
        val home = Files.createTempDirectory("trellis-tree-doc-safe").toFile()
        try {
            val store = TreePlanDocStore(home)
            kotlin.test.assertFailsWith<IllegalArgumentException> {
                store.read(TreePlanId("../逃逸"))
            }
        } finally {
            home.deleteRecursively()
        }
    }
}
