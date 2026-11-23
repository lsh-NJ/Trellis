package dev.trellis.app.desktop

import java.io.File
import java.time.Instant
import java.time.format.DateTimeFormatter
import kotlin.random.Random

/**
 * 回收站目录名：`knowledge/.trash/`。
 *
 * 删除笔记不再是 `rm`：文件连同「什么时候删的」一起挪进来，保留 7 天；
 * 页面上的 5 秒撤销条直接把文件挪回去。和恢复草稿 `notes/.recovery/` 一样，
 * 它在 `notes/` 之外，不会被 [KnowledgeStore.list] / 搜索 / 概念索引扫到（评审 D-15）。
 */
internal const val KNOWLEDGE_TRASH_DIR_NAME: String = ".trash"

/** 回收站保留时长：超过 7 天的删除项在启动/列表刷新时清掉。 */
internal const val KNOWLEDGE_TRASH_TTL_MS: Long = 7L * 24 * 60 * 60 * 1000

/** 列表刷新时最多多久扫一次回收站：每敲一下字都扫目录没必要，按小时节流。 */
private const val KNOWLEDGE_TRASH_SWEEP_INTERVAL_MS: Long = 60L * 60 * 1000

/**
 * 一次删除动作的凭据：撤销条拿它把文件移回 `notes/<id>.md`。
 *
 * [deletedAtMs] 既是文件名里记的删除时刻，也是回收站清理（>7 天）的判据。
 */
internal data class KnowledgeTrashedNote(val noteId: String, val file: File, val deletedAtMs: Long)

/**
 * 知识库笔记的文件读写。
 *
 * 只碰文件，不碰数据库：笔记是用户资产，放成普通 Markdown 文件才能备份、能导出、
 * 能被别的工具打开；以后要加 `knowledge.db` 索引，那是从这些文件重建出来的投影。
 *
 * 时间走注入时钟（`TrellisClock`），和计划/活动一样，测试里可以固定时间。
 * 失败不抛给界面：读坏一个文件就当它不存在，绝不把整个列表带崩。
 */
internal class KnowledgeStore(internal val home: File, private val clock: TrellisClock) {

    /** `<home>/knowledge/notes/`；目录在构造时就建好。 */
    val notesDir: File = File(File(home, "knowledge"), "notes")

    /** `<home>/knowledge/.trash/`：软删除的笔记暂存到这里（评审 D-15）。 */
    val trashDir: File = File(File(home, "knowledge"), KNOWLEDGE_TRASH_DIR_NAME)

    /** 上次扫回收站的应用内时刻；`list()` 太频繁，按小时节流。 */
    private var lastTrashSweepMs: Long = 0L

    init {
        notesDir.mkdirs()
        // 启动时清一次：上次退出前删的、已经放了 7 天以上的笔记不再占磁盘。
        cleanupTrash()
        lastTrashSweepMs = clock.nowMs()
    }

    /** 列表按「最近改过」排序；标题为空时显示占位名。 */
    fun list(): List<NoteSummary> {
        sweepTrashIfDue()
        val summaries = noteFiles().mapNotNull { file ->
            val note = readFile(file) ?: return@mapNotNull null
            NoteSummary(note.id, note.title, note.updatedAt, note.body.length)
        }
        return summaries.sortedWith(compareByDescending<NoteSummary> { it.updatedAt }.thenBy { displayTitle(it.title) })
    }

    fun exists(id: String): Boolean = fileOf(id)?.isFile == true

    fun read(id: String): KnowledgeNote? = fileOf(id)?.takeIf { it.isFile }?.let { readFile(it) }

    /** 新建一篇空笔记；id 由时间 + 随机后缀组成，冲突就重试。 */
    fun create(title: String = ""): KnowledgeNote {
        val now = clock.nowMs()
        var id = newId(now)
        var guard = 0
        while (fileOf(id)?.exists() == true && guard++ < 100) id = newId(now)
        val note = KnowledgeNote(id = id, title = title, body = "", createdAt = now, updatedAt = now)
        writeFile(note)
        return note
    }

    /** 覆盖保存；返回是否真的写成功（写失败页面要能说人话，而不是假装保存了）。 */
    fun save(note: KnowledgeNote): Boolean = writeFile(note)

    /**
     * 从外部 Markdown 文件导入笔记（左栏「导入…」）。
     *
     * 标题按 `frontmatter.title` → 正文第一个 `# ` → 文件名 的顺序取（前两步
     * [parseNoteMarkdown] 已经做了），重名追加「 (2)」；created/updated 都记成导入时刻，
     * 因为原文件的时间戳不一定可信。坏文件直接跳过——批操作，不能让一篇挡住其它篇。
     */
    fun importNotes(files: List<File>): List<KnowledgeNote> {
        val taken = allNotes().mapTo(mutableSetOf()) { titleKey(it.title) }
        val imported = mutableListOf<KnowledgeNote>()
        for (file in files) {
            if (!file.isFile) continue
            val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: continue
            val now = clock.nowMs()
            var id = newId(now)
            var guard = 0
            while (fileOf(id)?.exists() == true && guard++ < 100) id = newId(now)
            val parsed = runCatching { parseNoteMarkdown(id, raw, clock.zone, now) }.getOrNull() ?: continue
            val base = parsed.title.ifBlank { file.nameWithoutExtension }
            val title = uniqueNoteTitle(base, taken.mapTo(mutableSetOf()) { titleKey(it) })
            taken += titleKey(title)
            val note = parsed.copy(id = id, title = title, createdAt = now, updatedAt = now)
            if (writeFile(note)) imported += note
        }
        return imported
    }

    private fun titleKey(title: String): String = title.trim().ifBlank { "无标题笔记" }

    /**
     * 删除笔记 = 软删除到 `knowledge/.trash/<noteId>@<删除时刻>.md`，返回可撤销的凭据。
     *
     * 文件真的挪走了（列表/搜索/概念索引立刻看不到），但内容和标题都还在回收站里，
     * 5 秒内点「撤销」或 7 天内手动移回都能恢复；文件不存在、回收站建不起来返回 null。
     */
    fun trashNote(id: String, atMs: Long = clock.nowMs()): KnowledgeTrashedNote? {
        val source = fileOf(id)?.takeIf { it.isFile } ?: return null
        if (!trashDir.isDirectory && !trashDir.mkdirs() && !trashDir.isDirectory) return null
        val target = File(trashDir, knowledgeTrashFileName(id, atMs))
        // 同一毫秒删同一篇（理论上不可能）时加序号，别覆盖上一份回收站副本。
        var unique = target
        var suffix = 2
        while (unique.exists() && suffix < 100) {
            unique = File(trashDir, target.name.removeSuffix(noteFileExtension) + "-" + suffix + noteFileExtension)
            suffix++
        }
        val moved = runCatching { source.renameTo(unique) }.getOrDefault(false) ||
            runCatching {
                // Windows 上跨目录改名偶尔失败：退化成复制后删源文件。
                source.copyTo(unique, overwrite = true)
                source.delete()
            }.getOrDefault(false)
        if (!moved) return null
        return KnowledgeTrashedNote(id, unique, atMs)
    }

    /** 撤销删除：把回收站里的文件移回 `notes/<id>.md`。文件不在了 / 原位置已有同名文件返回 false。 */
    fun restoreFromTrash(trashed: KnowledgeTrashedNote): Boolean {
        val target = fileOf(trashed.noteId) ?: return false
        if (!trashed.file.isFile || target.exists()) return false
        notesDir.mkdirs()
        return runCatching { trashed.file.renameTo(target) }.getOrDefault(false)
    }

    /** 旧签名（手机端/测试在用）：软删除成功即 true。 */
    fun delete(id: String): Boolean = trashNote(id) != null

    /**
     * 清理超过 [maxTtlMs] 的回收站条目，返回删掉的个数。
     *
     * 删除时刻取自文件名（不是文件 mtime：复制/同步会改 mtime），所以移动端同步过来的
     * 回收站文件也能按真实删除时间过期。启动时与列表刷新（按小时节流）各跑一次。
     */
    fun cleanupTrash(nowMs: Long = clock.nowMs(), maxTtlMs: Long = KNOWLEDGE_TRASH_TTL_MS): Int {
        if (!trashDir.isDirectory) return 0
        return runCatching {
            trashDir.listFiles { file -> file.isFile && file.name.endsWith(noteFileExtension) }
                ?.count { file ->
                    val deletedAt = parseTrashTimestamp(file)
                    deletedAt != null && nowMs - deletedAt > maxTtlMs &&
                        runCatching { file.delete() }.getOrDefault(false)
                } ?: 0
        }.getOrDefault(0)
    }

    /** 快照：当前回收站里的删除项（按删除时间新→旧），给测试/诊断用。 */
    fun trashEntries(): List<KnowledgeTrashedNote> =
        runCatching {
            trashDir.listFiles { file -> file.isFile && file.name.endsWith(noteFileExtension) }
                ?.mapNotNull { file ->
                    val deletedAt = parseTrashTimestamp(file) ?: return@mapNotNull null
                    KnowledgeTrashedNote(file.nameWithoutExtension.substringBefore('@'), file, deletedAt)
                }
                ?.sortedByDescending { it.deletedAtMs }
                .orEmpty()
        }.getOrDefault(emptyList())

    private fun sweepTrashIfDue(nowMs: Long = clock.nowMs()) {
        if (nowMs - lastTrashSweepMs < KNOWLEDGE_TRASH_SWEEP_INTERVAL_MS) return
        lastTrashSweepMs = nowMs
        cleanupTrash(nowMs)
    }

    /**
     * 全部笔记（含正文）。概念索引、概念详情、搜索都从文件现算——
     * 没有单独的索引库要同步，所以「删库重建」永远一致；代价是每次全量扫一遍目录，
     * 个人知识库几百篇的量级，扫目录比维护一致性便宜。
     */
    fun allNotes(): List<KnowledgeNote> = noteFiles().mapNotNull { readFile(it) }

    /** 概念索引：按概念名聚合，按最近更新排序。 */
    fun conceptIndex(notes: List<KnowledgeNote> = allNotes()): List<ConceptSummary> {
        class Acc(var name: String, var updatedAt: Long, var mentions: Int) {
            val noteIds = LinkedHashSet<String>()
        }

        val acc = LinkedHashMap<String, Acc>()
        for (note in notes) {
            for (raw in note.concepts) {
                val name = normalizeConceptName(raw)
                // frontmatter 里的旧数据也可能有 M / ef 这类垃圾概念：索引里同样不认。
                if (!isAcceptableConceptName(name)) continue
                val key = conceptIdentityKey(name)
                val entry = acc.getOrPut(key) { Acc(name, note.updatedAt, 0) }
                if (note.updatedAt >= entry.updatedAt) {
                    entry.name = name
                    entry.updatedAt = note.updatedAt
                }
                entry.noteIds.add(note.id)
                entry.mentions += conceptOccurrences(note.body, name)
            }
        }
        return acc.values
            .map { entry ->
                ConceptSummary(
                    name = entry.name,
                    noteCount = entry.noteIds.size,
                    mentionCount = entry.mentions.coerceAtLeast(entry.noteIds.size),
                    updatedAt = entry.updatedAt,
                )
            }
            .sortedWith(compareByDescending<ConceptSummary> { it.updatedAt }.thenBy { it.name })
    }

    /**
     * 概念详情：引用按笔记最近更新排，相关概念按「同笔记共现」现算。
     *
     * 两组引用分开：[ConceptDetail.mentions] 是标注过本概念的笔记（归属），
     * [ConceptDetail.others] 是只提到、没标注的笔记——普通出现只点亮，不改归属。
     * [identities] 用来把正文里的别名/`[[原文 => 规范名]]` 解析成规范名。
     */
    fun conceptDetail(
        name: String,
        notes: List<KnowledgeNote> = allNotes(),
        identities: List<ConceptIdentity> = emptyList(),
    ): ConceptDetail? {
        val key = conceptIdentityKey(name)
        if (key.isEmpty()) return null
        val identity = identities.firstOrNull { candidate ->
            conceptIdentityKey(candidate.name) == key || candidate.aliases.any { conceptIdentityKey(it) == key }
        }
        val canonicalName = identity?.name ?: normalizeConceptName(name)
        val canonicalKey = conceptIdentityKey(canonicalName)
        val terms = (listOf(canonicalName) + identity?.aliases.orEmpty())
            .map(::normalizeConceptName)
            .filter { it.isNotBlank() }
            .distinctBy(::conceptIdentityKey)
        val annotationsByNote = notes.associate { note -> note.id to parseConceptAnnotations(note.body) }
        fun annotationsFor(note: KnowledgeNote): List<ConceptAnnotation> = annotationsByNote[note.id].orEmpty()
        fun isAboutThisConcept(annotation: ConceptAnnotation): Boolean =
            conceptIdentityKey(conceptAnnotationName(annotation, identities)) == canonicalKey

        val members = notes.filter { note ->
            note.concepts.any { conceptIdentityKey(it) == canonicalKey } ||
                annotationsFor(note).any(::isAboutThisConcept)
        }
        if (members.isEmpty()) return null
        val display = members
            .maxByOrNull { it.updatedAt }
            ?.concepts
            ?.firstOrNull { conceptIdentityKey(it) == canonicalKey }
            ?: canonicalName

        /** 这篇笔记里这个概念第一次出现的位置：优先用标注的原文位置，再退回普通词命中。 */
        fun firstHit(note: KnowledgeNote): Pair<Int, Int>? {
            val annotation = annotationsFor(note).firstOrNull(::isAboutThisConcept)
            if (annotation != null) {
                val start = annotation.start + CONCEPT_OPEN.length
                if (start + annotation.display.length <= note.body.length) {
                    return start to annotation.display.length
                }
            }
            for (term in terms) {
                val index = conceptFirstHit(note.body, term)
                if (index >= 0) return index to term.length
            }
            return null
        }

        var totalMentions = 0
        val mentions = members.sortedByDescending { it.updatedAt }.map { note ->
            totalMentions += terms.sumOf { term -> conceptOccurrences(note.body, term) }
            val hit = firstHit(note)
            ConceptMention(
                noteId = note.id,
                noteTitle = note.title,
                noteUpdatedAt = note.updatedAt,
                snippet = if (hit != null) {
                    snippetAround(note.body, hit.first, hit.first + hit.second)
                } else {
                    "（只在 frontmatter 里标注，正文未出现）"
                },
                start = hit?.first ?: -1,
                end = hit?.let { it.first + it.second } ?: -1,
            )
        }
        val memberIds = members.map { it.id }.toSet()
        val others = notes
            .filter { it.id !in memberIds }
            .mapNotNull { note ->
                val hit = terms.asSequence()
                    .mapNotNull { term ->
                        val index = conceptFirstHit(note.body, term)
                        if (index >= 0) index to term.length else null
                    }
                    .firstOrNull()
                    ?: return@mapNotNull null
                ConceptMention(
                    noteId = note.id,
                    noteTitle = note.title,
                    noteUpdatedAt = note.updatedAt,
                    snippet = snippetAround(note.body, hit.first, hit.first + hit.second),
                    start = hit.first,
                    end = hit.first + hit.second,
                )
            }
            .sortedByDescending { it.noteUpdatedAt }

        return ConceptDetail(
            summary = ConceptSummary(
                name = display,
                noteCount = members.size,
                mentionCount = totalMentions.coerceAtLeast(members.size),
                updatedAt = members.maxOf { it.updatedAt },
            ),
            mentions = mentions,
            related = relatedConcepts(members, canonicalKey, notes),
            others = others,
        )
    }

    /**
     * 搜索：概念（规范名 + 别名）与笔记标题/正文。
     *
     * 笔记里标注过命中概念的排在最前面，其次才是普通文字命中——「标注」比「碰巧出现过」更相关。
     */
    fun search(
        query: String,
        notes: List<KnowledgeNote> = allNotes(),
        identities: List<ConceptIdentity> = emptyList(),
    ): SearchHits {
        val keyword = query.trim()
        if (keyword.isEmpty()) return SearchHits(emptyList(), emptyList())
        val aliasesByKey = identities.associate { conceptIdentityKey(it.name) to it.aliases }
        val concepts = conceptIndex(notes).filter { summary ->
            summary.name.contains(keyword, ignoreCase = true) ||
                aliasesByKey[conceptIdentityKey(summary.name)].orEmpty()
                    .any { alias -> alias.contains(keyword, ignoreCase = true) }
        }
        val matchedKeys = concepts.map { conceptIdentityKey(it.name) }.toSet()
        val annotatedIds = if (matchedKeys.isEmpty()) {
            emptySet()
        } else {
            notes.filter { note -> note.concepts.any { conceptIdentityKey(it) in matchedKeys } }
                .map { it.id }
                .toSet()
        }
        val matched = notes.filter { note ->
            note.title.contains(keyword, ignoreCase = true) ||
                note.body.contains(keyword, ignoreCase = true) ||
                note.id in annotatedIds
        }
        val summaries = matched
            .map { note ->
                // 正文命中就带上第一处位置：点结果时编辑器选中它、滚动过去。
                val start = note.body.indexOf(keyword, ignoreCase = true)
                val end = if (start >= 0) start + keyword.length else -1
                NoteSearchHit(
                    summary = NoteSummary(note.id, note.title, note.updatedAt, note.body.length),
                    start = start,
                    end = end,
                    snippet = if (start >= 0) plainSnippet(snippetAround(note.body, start, end)) else null,
                )
            }
            .sortedWith(
                compareByDescending<NoteSearchHit> { it.summary.id in annotatedIds }
                    .thenByDescending { it.summary.updatedAt }
                    .thenBy { displayTitle(it.summary.title) },
            )
        return SearchHits(concepts, summaries)
    }

    /** 出现过的其他概念（同笔记共现），按共现次数排；索引本身来自笔记，所以现算。 */
    private fun relatedConcepts(
        members: List<KnowledgeNote>,
        selfKey: String,
        notes: List<KnowledgeNote>,
    ): List<ConceptSummary> {
        val counts = LinkedHashMap<String, Int>()
        for (note in members) {
            for (raw in note.concepts) {
                val key = conceptIdentityKey(raw)
                if (key.isEmpty() || key == selfKey) continue
                counts[key] = (counts[key] ?: 0) + 1
            }
        }
        if (counts.isEmpty()) return emptyList()
        val index = conceptIndex(notes).associateBy { conceptIdentityKey(it.name) }
        return counts.entries
            .sortedByDescending { it.value }
            .mapNotNull { (key, _) -> index[key] }
            .take(8)
    }

    private fun noteFiles(): List<File> =
        notesDir.listFiles { file -> file.isFile && file.name.endsWith(noteFileExtension) }?.toList() ?: emptyList()

    private fun fileOf(id: String): File? {
        if (!noteIdPattern.matches(id)) return null
        return File(notesDir, id + noteFileExtension)
    }

    private fun readFile(file: File): KnowledgeNote? = runCatching {
        if (!file.isFile) return@runCatching null
        val raw = file.readText(Charsets.UTF_8)
        val fallback = file.lastModified().takeIf { it > 0L } ?: clock.nowMs()
        parseNoteMarkdown(file.nameWithoutExtension, raw, clock.zone, fallback)
    }.getOrNull()

    private fun writeFile(note: KnowledgeNote): Boolean {
        val target = fileOf(note.id) ?: return false
        notesDir.mkdirs()
        val text = formatNoteMarkdown(note, clock.zone)
        return runCatching {
            val temp = File(notesDir, target.name + ".tmp")
            temp.writeText(text, Charsets.UTF_8)
            if (!temp.renameTo(target)) {
                // Windows 上改名到已存在的文件会失败；退化成直接写，宁可少一次原子性也不能丢内容。
                temp.delete()
                target.writeText(text, Charsets.UTF_8)
            }
            true
        }.getOrDefault(false)
    }

    private fun newId(nowMs: Long): String {
        val stamp = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
            .format(Instant.ofEpochMilli(nowMs).atZone(clock.zone))
        val suffix = Random.nextInt(0x10000).toString(16).padStart(4, '0')
        return "n_" + stamp + "_" + suffix
    }
}

/**
 * 回收站文件名：`<安全 noteId>@<删除时刻 ms>.md`。
 *
 * 时间直接编码进文件名，比单开一份 `trash.json` 少一个会跟文件不同步的状态；
 * 恢复时只认第一个 `@` 之前的部分，所以 noteId 里的 `_`/`-` 不受影响。
 */
private fun knowledgeTrashFileName(noteId: String, atMs: Long): String =
    noteId.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "note" } + "@" + atMs + noteFileExtension

/** 从回收站文件名里读回删除时刻；不是本模块写的文件返回 null（不误删）。 */
private fun parseTrashTimestamp(file: File): Long? =
    file.nameWithoutExtension.substringAfterLast('@', "").toLongOrNull()

/** 命中处所在的那一行（太长就截命中附近），给概念详情里的「来源片段」用。 */
private fun snippetAround(body: String, start: Int, end: Int): String {
    val from = body.lastIndexOf('\n', (start - 1).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
    val to = body.indexOf('\n', end).let { if (it < 0) body.length else it }
    val line = body.substring(from, to).trim()
    if (line.length <= 120) return line
    val local = (start - from).coerceIn(0, (line.length - 1).coerceAtLeast(0))
    val head = (local - 40).coerceAtLeast(0)
    val tail = (local + 80).coerceAtMost(line.length)
    return (if (head > 0) "…" else "") + line.substring(head, tail).trim() + (if (tail < line.length) "…" else "")
}
