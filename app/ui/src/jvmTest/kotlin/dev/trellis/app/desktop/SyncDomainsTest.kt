package dev.trellis.app.desktop

import dev.trellis.activity.FocusInterval
import dev.trellis.activity.FocusSession
import dev.trellis.activity.FocusSessionStore
import dev.trellis.activity.ActivityStore
import dev.trellis.activity.Attribution
import dev.trellis.activity.AttributionSource
import dev.trellis.activity.AttributionStatus
import dev.trellis.domain.plan.tree.PlanNodeKind
import dev.trellis.domain.plan.tree.PlanNodeRef
import dev.trellis.domain.plan.tree.TreePlanId
import dev.trellis.domain.plan.tree.TreeWorkSource
import dev.trellis.feature.plan.tree.openSqliteTreePlanService
import dev.trellis.sync.SyncConfig
import dev.trellis.sync.TrellisSyncService
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 扩展同步域的两设备集成测试：计划/待办、专注/分类、概念定义与别名、共享偏好。 */
class SyncDomainsTest {

    private class Rig {
        val root: File = Files.createTempDirectory("trellis-app-sync").toFile()
        val remote: String = File(root, "remote").apply { mkdirs() }.absolutePath
        val enabled: Set<String> = setOf(
            SyncConfig.DOMAIN_PLANS,
            SyncConfig.DOMAIN_ACTIVITY,
            SyncConfig.DOMAIN_CONCEPTS,
            SyncConfig.DOMAIN_PREFS,
            SyncConfig.DOMAIN_PRACTICE,
        )
        val homes: Map<String, File> = mapOf(
            "A" to File(root, "A").apply { mkdirs() },
            "B" to File(root, "B").apply { mkdirs() },
        )

        fun home(name: String): File = homes.getValue(name)

        fun service(name: String): TrellisSyncService {
            val home = home(name)
            val config = SyncConfig(
                enabled = true,
                transport = SyncConfig.TRANSPORT_FOLDER,
                remotePath = remote,
                domains = enabled,
            )
            return TrellisSyncService(
                home = home,
                config = config,
                platform = "test",
                extraDomains = buildAppSyncDomains(home, enabled),
            )
        }
    }

    @Test
    fun planTreeSyncsCreatesEditsAndDeletesBothWays() = runBlocking {
        val rig = Rig()
        val dbA = File(rig.home("A"), "plans/plan-tree.db").toPath()
        val dbB = File(rig.home("B"), "plans/plan-tree.db").toPath()
        var now = 1_000L

        val plansA = openSqliteTreePlanService(dbA) { now }
        val plan = plansA.createPlan("算法", "省赛")
        val theme = plansA.createTheme(plan.id, null, "ICPC")
        val child = plansA.createTheme(plan.id, theme.id, "图论")
        val action = plansA.createAction(plan.id, child.id, "写完最短路")
        val milestone = plansA.createMilestone(plan.id, null, "省赛")
        plansA.addWorkLog(
            plan.id,
            PlanNodeRef(PlanNodeKind.ACTION, action.id.value),
            30,
            TreeWorkSource.MANUAL,
            "补记",
            loggedAtMs = 2_000L,
        )
        plansA.close()

        rig.service("A").sync()
        rig.service("B").sync()

        val plansB = openSqliteTreePlanService(dbB) { now }
        val snapshotB = assertNotNull(plansB.snapshot(plan.id))
        assertEquals("算法", snapshotB.plan.title)
        assertEquals(2, snapshotB.themes.size)
        assertEquals("写完最短路", snapshotB.actions.single().title)
        assertEquals("省赛", snapshotB.milestones.single().title)
        assertEquals(30, snapshotB.workLogs.single().minutes)

        // B 上勾选行动、改名、删里程碑；同步回 A。
        plansB.setActionDone(action.id, true)
        plansB.renameAction(action.id, "写完最短路2")
        plansB.deleteMilestone(milestone.id)
        plansB.close()

        rig.service("B").sync()
        rig.service("A").sync()

        val plansA2 = openSqliteTreePlanService(dbA) { now }
        val snapshotA = assertNotNull(plansA2.snapshot(plan.id))
        assertTrue(snapshotA.actions.single().done)
        assertEquals("写完最短路2", snapshotA.actions.single().title)
        assertTrue(snapshotA.milestones.isEmpty(), "里程碑删除应传播")
        assertEquals(30, snapshotA.workLogs.single().minutes)

        // A 删除整个计划 → B 也消失（连同主题/行动/工作记录）。
        plansA2.deletePlan(plan.id)
        plansA2.close()
        rig.service("A").sync()
        rig.service("B").sync()

        val plansB2 = openSqliteTreePlanService(dbB) { now }
        assertNull(plansB2.snapshot(plan.id))
        assertTrue(plansB2.plans(includeArchived = true).isEmpty())
        plansB2.close()
    }

    @Test
    fun closedFocusSessionsAndTaxonomySyncButOpenTimerStaysLocal() = runBlocking {
        val rig = Rig()
        val activityA = File(rig.home("A"), "activity/activity.db")
        val storeA = FocusSessionStore(activityA, File(rig.home("A"), "plans/plan.db"))
        storeA.save(
            FocusSession(
                id = "fs_closed_1",
                taskRef = "tree:act_1",
                title = "写题",
                subtitle = "算法 › 图论",
                planId = "pln_1",
                intervals = listOf(FocusInterval(1_000L, 61_000L)),
                lastSeenMs = 61_000L,
                status = "closed",
                note = "完成后补记",
                workLogId = "wlg_1",
                creditTask = true,
            ),
        )
        storeA.save(
            FocusSession(
                id = "fs_open_1",
                taskRef = "tree:act_1",
                title = "正在计时",
                subtitle = "算法",
                planId = "pln_1",
                intervals = listOf(FocusInterval(100_000L, null)),
                lastSeenMs = 120_000L,
                status = "open",
            ),
        )
        storeA.close()

        File(File(rig.home("A"), "activity"), "taxonomy.json").writeText("""{"version":1,"rules":[]}""")

        rig.service("A").sync()
        rig.service("B").sync()

        val storeB = FocusSessionStore(
            File(rig.home("B"), "activity/activity.db"),
            File(rig.home("B"), "plans/plan.db"),
        )
        val closed = storeB.exportClosedSessions()
        assertEquals(1, closed.size, "只应同步已结束的专注记录")
        val record = closed.single()
        assertEquals("fs_closed_1", record.id)
        assertEquals("完成后补记", record.note)
        assertEquals("wlg_1", record.workLogId)
        assertTrue(record.creditTask)
        assertEquals(61_000L, record.intervals.single().toMs)
        assertFalse(closed.any { it.id == "fs_open_1" }, "正在计时的会话不应跨端")
        storeB.close()

        assertEquals(
            """{"version":1,"rules":[]}""",
            File(File(rig.home("B"), "activity"), "taxonomy.json").readText(),
        )
    }

    @Test
    fun conceptDefinitionsAndAliasesMergePerConceptAndDeletionPropagates() = runBlocking {
        val rig = Rig()
        val metaA = ConceptMetaStore(rig.home("A"))
        metaA.ensureConcepts(listOf("Transformer", "图论"))
        metaA.saveDefinition("Transformer", "一种序列模型")
        metaA.saveAliases("Transformer", listOf("变换器", "自注意力网络"))
        metaA.saveDefinition("图论", "研究图的学科")

        rig.service("A").sync()
        rig.service("B").sync()

        val metaB = ConceptMetaStore(rig.home("B"))
        val loadedB = metaB.load()
        val transformerKey = conceptIdentityKey("Transformer")
        assertEquals("一种序列模型", loadedB.getValue(transformerKey).definition)
        assertEquals(setOf("变换器", "自注意力网络"), loadedB.getValue(transformerKey).aliases.toSet())
        assertEquals("研究图的学科", loadedB.getValue(conceptIdentityKey("图论")).definition)

        // 两端改不同概念：都应保留，而不是整份文件互相覆盖。
        metaA.saveDefinition("Transformer", "一种基于自注意力的序列建模架构")
        metaB.saveDefinition("图论", "图与网络结构的数学分支")
        rig.service("A").sync()
        rig.service("B").sync()
        rig.service("A").sync()

        val loadedFinalA = ConceptMetaStore(rig.home("A")).load()
        assertEquals("一种基于自注意力的序列建模架构", loadedFinalA.getValue(transformerKey).definition)
        assertEquals("图与网络结构的数学分支", loadedFinalA.getValue(conceptIdentityKey("图论")).definition)

        // B 删除一个别名，A 必须收到（不能做简单并集把删掉的带回来）。
        metaB.saveAliases("Transformer", listOf("变换器"))
        rig.service("B").sync()
        rig.service("A").sync()
        val loadedFinalB = ConceptMetaStore(rig.home("B")).load()
        assertEquals("一种基于自注意力的序列建模架构", loadedFinalB.getValue(transformerKey).definition)
        assertEquals(listOf("变换器"), loadedFinalB.getValue(transformerKey).aliases)

        // 删除整个概念定义条目也传播。
        metaB.saveDefinition("图论", "")
        rig.service("B").sync()
        rig.service("A").sync()
        assertFalse(conceptIdentityKey("图论") in ConceptMetaStore(rig.home("A")).load())
    }

    @Test
    fun sharedPrefsAndPlanColorsSyncAsFiles() = runBlocking {
        val rig = Rig()
        val homeA = rig.home("A")
        File(homeA, "study.json").writeText("""{"dailyMinutes":90}""")
        File(File(homeA, "steward").apply { mkdirs() }, "settings.json").writeText("""{"morningTime":"07:30"}""")
        File(File(homeA, "plans").apply { mkdirs() }, "colors.json").writeText("""{"pln_1":"#194350"}""")

        rig.service("A").sync()
        rig.service("B").sync()

        val homeB = rig.home("B")
        assertEquals("""{"dailyMinutes":90}""", File(homeB, "study.json").readText())
        assertEquals("""{"morningTime":"07:30"}""", File(homeB, "steward/settings.json").readText())
        assertEquals("""{"pln_1":"#194350"}""", File(homeB, "plans/colors.json").readText())
    }

    @Test
    fun stewardMemoryAndExamAttemptsMergeAsAppendOnlyLines() = runBlocking {
        val rig = Rig()
        val homeA = rig.home("A")
        val homeB = rig.home("B")
        File(File(homeA, "steward").apply { mkdirs() }, "memory.jsonl")
            .writeText("{\"day\":\"2026-12-30\",\"kind\":\"Note\",\"text\":\"A 记的\"}\n")
        File(File(homeB, "steward").apply { mkdirs() }, "memory.jsonl")
            .writeText("{\"day\":\"2026-12-30\",\"kind\":\"Note\",\"text\":\"B 记的\"}\n")
        File(File(homeA, "exams").apply { mkdirs() }, "attempts.jsonl")
            .writeText("""{"at":1000,"exerciseId":"e1","subject":"数学","course":"","kind":"SingleChoice","correct":true,"selfReported":false}""" + "\n")
        File(File(homeB, "exams").apply { mkdirs() }, "attempts.jsonl")
            .writeText("""{"at":2000,"exerciseId":"e2","subject":"数学","course":"","kind":"SingleChoice","correct":false,"selfReported":false}""" + "\n")

        rig.service("A").sync()
        rig.service("B").sync()
        rig.service("A").sync()
        rig.service("B").sync()

        val memoryA = File(homeA, "steward/memory.jsonl").readLines().filter { it.isNotBlank() }
        val memoryB = File(homeB, "steward/memory.jsonl").readLines().filter { it.isNotBlank() }
        assertEquals(2, memoryA.size, memoryA.toString())
        assertEquals(memoryA.toSet(), memoryB.toSet(), "两端记忆应取并集且不重复")
        val attemptsA = File(homeA, "exams/attempts.jsonl").readLines().filter { it.isNotBlank() }
        val attemptsB = File(homeB, "exams/attempts.jsonl").readLines().filter { it.isNotBlank() }
        assertEquals(2, attemptsA.size, attemptsA.toString())
        assertEquals(attemptsA.toSet(), attemptsB.toSet(), "两端作答记录应取并集且不重复")
    }

    @Test
    fun activityAttributionsSyncByStableKeyIncludingStatusAndDelete() = runBlocking {
        val rig = Rig()
        val dbA = File(rig.home("A"), "activity/activity.db")
        val dbB = File(rig.home("B"), "activity/activity.db")
        val storeA = ActivityStore.open(dbA.toPath())
        storeA.insertAttribution(
            Attribution(
                fromMs = 1_000L,
                toMs = 61_000L,
                taskRef = "tree:act_1",
                source = AttributionSource.AI,
                confidence = 0.8,
                status = AttributionStatus.PROPOSED,
                reason = "窗口标题匹配",
                createdAt = 5_000L,
                updatedAt = 5_000L,
            ),
        )
        storeA.close()

        rig.service("A").sync()
        rig.service("B").sync()

        val storeB = ActivityStore.open(dbB.toPath())
        val rowB = storeB.allAttributions().single()
        assertEquals("tree:act_1", rowB.taskRef)
        assertEquals(1_000L, rowB.fromMs)
        assertEquals(AttributionStatus.PROPOSED, rowB.status)
        val localId = rowB.id
        storeB.updateAttributionStatus(localId, AttributionStatus.APPLIED)
        storeB.close()

        rig.service("B").sync()
        rig.service("A").sync()
        val storeA2 = ActivityStore.open(dbA.toPath())
        assertEquals(AttributionStatus.APPLIED, storeA2.allAttributions().single().status)
        assertEquals(1, storeA2.allAttributions().size)
        storeA2.deleteAttribution(storeA2.allAttributions().single().id)
        storeA2.close()

        rig.service("A").sync()
        rig.service("B").sync()
        val storeB2 = ActivityStore.open(dbB.toPath())
        assertTrue(storeB2.allAttributions().isEmpty(), "归因删除应传播")
        storeB2.close()
    }

    @Test
    fun concurrentEditOfSameActionKeepsConflictCopyAndConverges() = runBlocking {
        val rig = Rig()
        val dbA = File(rig.home("A"), "plans/plan-tree.db").toPath()
        val dbB = File(rig.home("B"), "plans/plan-tree.db").toPath()
        var now = 1_000L

        val plansA = openSqliteTreePlanService(dbA) { now }
        val plan = plansA.createPlan("计划")
        val theme = plansA.createTheme(plan.id, null, "主题")
        val action = plansA.createAction(plan.id, theme.id, "原始标题")
        plansA.close()
        rig.service("A").sync()
        rig.service("B").sync()

        val plansA2 = openSqliteTreePlanService(dbA) { now }
        val plansB = openSqliteTreePlanService(dbB) { now }
        plansA2.renameAction(action.id, "A 的标题")
        plansA2.close()
        plansB.renameAction(action.id, "B 的标题")
        plansB.close()

        rig.service("A").sync()
        rig.service("B").sync()
        rig.service("A").sync()

        val finalA = openSqliteTreePlanService(dbA) { now }
        val finalB = openSqliteTreePlanService(dbB) { now }
        val titleA = finalA.snapshot(plan.id)!!.actions.single().title
        val titleB = finalB.snapshot(plan.id)!!.actions.single().title
        assertEquals(titleA, titleB, "两端最终应收敛到同一个版本")
        assertTrue(titleA == "A 的标题" || titleA == "B 的标题", titleA)
        val conflicts = File(File(rig.home("B"), "sync/conflicts"), "plans-tree")
            .listFiles()?.toList().orEmpty()
        assertTrue(conflicts.isNotEmpty(), "并发改同一条行动应保留冲突副本")
        finalA.close()
        finalB.close()
    }
}
