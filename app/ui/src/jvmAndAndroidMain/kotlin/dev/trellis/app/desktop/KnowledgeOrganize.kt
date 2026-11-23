package dev.trellis.app.desktop

import dev.trellis.ai.LlmClient
import kotlinx.coroutines.CancellationException

/**
 * 一次“整理笔记”的共享实现。
 *
 * 桌面和手机的页面排版不同，但业务副作用必须一样：抽概念、补空位、同节合并、
 * 写概念别名、写知识网络建议、按笔记自动完成本周计划节点，以及“模型调用期间
 * 正文被改过就丢弃结果”的保护。以前这些只写在桌面的 KnowledgeScreen 里，
 * 手机端复制了一份简化版，导致同一篇笔记在两端结果不同。
 *
 * 页面层只负责把返回的最新笔记同步回自己的编辑缓冲。
 */
internal data class KnowledgeOrganizeResult(
    val note: KnowledgeNote?,
    val message: String,
    val changed: Boolean = false,
)

internal suspend fun organizeKnowledgeNote(
    runtime: AppRuntime,
    store: KnowledgeStore,
    metaStore: ConceptMetaStore,
    id: String,
    client: LlmClient,
): KnowledgeOrganizeResult {
    val note = store.read(id) ?: return KnowledgeOrganizeResult(null, "这篇笔记不存在")
    if (note.body.isBlank()) return KnowledgeOrganizeResult(note, "正文是空的，没什么可整理")

    val slots = findAiFillSlots(note.body)
    val chunks = extractionChunks(note.body)
    if (chunks.isEmpty()) {
        return KnowledgeOrganizeResult(note, "没有可整理的正文（表格不计入）")
    }

    val headings = outlinePromptLines(parseOutline(note.body))
    val bodyLines = note.body.split('\n')
    val anchors = sectionAnchors(scanHeadingLines(note.body))

    fun sectionPathFor(candidate: ConceptCandidate, chunk: ExtractionChunk): List<String> {
        val mention = candidate.mention.ifBlank { candidate.name }
        if (mention.isNotBlank()) {
            for (line in chunk.startLine..minOf(chunk.endLine, bodyLines.lastIndex)) {
                if (bodyLines[line].contains(mention)) return sectionAt(anchors, line)
            }
        }
        return chunk.sectionPath
    }

    val raws = ArrayList<String>()
    val parsedResults = ArrayList<ExtractionResult>()
    for ((index, chunk) in chunks.withIndex()) {
        // 空位只送这一段里的：否则模型会凭标签猜后面几段的空位。
        val chunkSlots = slots.filter { it.lineIndex in chunk.startLine..chunk.endLine }
        val raw = try {
            client.complete(
                buildKnowledgeExtractionMessages(
                    title = note.title,
                    body = chunk.text,
                    existing = note.concepts,
                    slots = chunkSlots,
                    headings = headings,
                    chunkIndex = index,
                    chunkCount = chunks.size,
                    contextPath = chunk.contextPath,
                    continued = chunk.continued,
                    truncated = chunk.truncated,
                    headingPrefix = chunk.headingPrefix,
                ),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failed: Exception) {
            null
        }
        if (raw != null) {
            raws += raw
            val parsed = parseExtractionResult(raw)
            parsedResults += parsed.copy(
                candidates = parsed.candidates.map {
                    it.copy(sectionPath = sectionPathFor(it, chunk))
                },
            )
        }
    }
    if (raws.isEmpty()) {
        val message = if (slots.isEmpty()) {
            "AI 整理失败，不影响笔记保存；可以稍后重试或在笔记里手动添加概念"
        } else {
            "AI 补全失败，空位原样保留；可以稍后重试"
        }
        return KnowledgeOrganizeResult(note, message)
    }

    val merged = mergeExtractionResults(parsedResults)

    // 统一分析只在同一节内跑：跨节同名概念（两处「去重」）不该被合成一条。
    // 段落模式不跑：每段已经很短，且段落数可能上百，逐节再调一次不划算。
    suspend fun consolidate(group: List<ConceptCandidate>): List<ConceptCandidate> {
        if (group.size <= 1) return group
        val consolidatedRaw = try {
            client.complete(buildConceptConsolidationMessages(note.title, group))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failed: Exception) {
            null
        }
        return applyConsolidatedCandidates(
            group,
            consolidatedRaw?.let(::parseConceptCandidates).orEmpty(),
        )
    }

    val paragraphMode = chunks.any { it.paragraph }
    val candidates = if (!paragraphMode && merged.candidates.size > 1) {
        val consolidated = ArrayList<ConceptCandidate>()
        for (group in merged.candidates.groupBy { it.sectionPath }.values) {
            consolidated += consolidate(group)
        }
        consolidated
    } else {
        merged.candidates
    }
    val result = merged.copy(candidates = candidates)

    val current = store.read(id) ?: return KnowledgeOrganizeResult(null, "整理期间笔记被删除了")
    // 调模型期间人又改了：这轮结果作废，等下次点「AI 整理」再跑（不覆盖新内容）。
    if (bodyForAiComparison(current.body) != bodyForAiComparison(note.body)) {
        return KnowledgeOrganizeResult(current, "整理期间笔记被修改，本次结果已丢弃；请重试")
    }

    val filled = applyAiFills(current.body, alignAiFills(slots, result.fills))
    // 抽到的概念在正文第一次出现处包成 [[概念]]：标记才是「本文概念」的唯一来源，
    // frontmatter 的 concepts 只是按标注重算出来的缓存。
    val markedBody = markConceptAnnotations(filled.body, result.candidates)
    val next = synchronizeConceptMembership(
        current.copy(body = markedBody),
        identitiesFor(store, metaStore),
    )
    val extractedChanged = next.concepts != current.concepts || markedBody != current.body

    if (extractedChanged) {
        // mention 在正文里找不到的候选已经被丢掉了，别在概念库里留下没有出处的定义。
        val keptCandidates = retainedCandidates(markedBody, result.candidates, identitiesFor(store, metaStore))
        metaStore.fillMissing(
            candidateDefinitions(keptCandidates) + fillDefinitions(result.fills),
        )
        candidateAliases(keptCandidates).forEach { (name, aliases) ->
            metaStore.mergeAliases(name, aliases)
        }
    }

    // 笔记整理完，顺手判断能不能完成本周的计划节点：失败不影响笔记，没有候选或正文太短就跳过。
    // 即使概念/补全没有变化也要判一次：常见情形是这篇已有概念，这次只是又补了几句正文，
    // 那几句话可能刚好把本周节点讲完整了。
    try {
        val planCandidates = runtime.planLinkWeekCandidates()
        if (shouldAttemptPlanLink(markedBody, planCandidates)) {
            val judgments = parsePlanLinkJudgments(
                client.complete(
                    buildPlanLinkMessages(
                        noteTitle = note.title,
                        body = markedBody,
                        candidates = selectPlanLinkCandidates(markedBody, planCandidates),
                    ),
                ),
            )
            val completions = validatePlanLinkJudgments(
                body = markedBody,
                candidates = planCandidates,
                judgments = judgments,
                blocked = runtime.autoCompletionBlocked(),
            )
            if (completions.isNotEmpty()) {
                runtime.autoCompletePlanNodes(id, note.title, completions)
            }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failed: Exception) {
        // 联动失败不写消息：笔记自身的整理结果照常提示。
    }

    if (!extractedChanged) {
        return KnowledgeOrganizeResult(current, "这次没有新的概念或补全")
    }

    val saved = next.copy(updatedAt = runtime.clock.nowMs())
    if (!store.save(saved)) {
        return KnowledgeOrganizeResult(current, "保存失败：写不进 " + store.notesDir.absolutePath)
    }

    // 图建议和笔记整理共用一次模型调用；写失败不影响笔记，最多网络页看不到这条建议。
    val graphSuggestions = try {
        mergeNoteGraphSuggestions(
            raws.map { chunkRaw ->
                parseNoteGraphSuggestions(
                    raw = chunkRaw,
                    noteConceptNames = next.concepts,
                    body = markedBody,
                    now = runtime.clock.nowMs(),
                )
            },
        )
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failed: Exception) {
        NoteGraphSuggestions()
    }
    try {
        val graphStore = KnowledgeGraphStore(store.home, runtime.clock)
        val cache = graphStore.loadCache()
        graphStore.saveCache(
            cache.copy(
                noteSuggestions = cache.noteSuggestions + (
                    id to AiNoteSuggestions(
                        bodyHash = noteBodyHash(current.copy(body = markedBody)),
                        categories = graphSuggestions.categories,
                        relations = graphSuggestions.relations,
                    )
                    ),
                promptVersion = GRAPH_PROMPT_VERSION,
                updatedAt = runtime.clock.nowMs(),
            ),
        )
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failed: Exception) {
        // 缓存失败不影响笔记。
    }

    val conceptsAdded = next.concepts.size - current.concepts.size
    val chunkNote = if (chunks.size > 1) "（长笔记分 " + chunks.size + " 段整理）" else ""
    val graphNote = if (graphSuggestions.categories.isEmpty() && graphSuggestions.relations.isEmpty()) {
        ""
    } else {
        "；生成了 " + (graphSuggestions.categories.size + graphSuggestions.relations.size) +
            " 条建图建议，去「网络」页确认"
    }
    val message = if (filled.applied.isNotEmpty()) {
        "AI 补全 " + filled.applied.size + " 处（绿引号标记，点 × 可删），整理了 " +
            conceptsAdded + " 个概念" + chunkNote + graphNote
    } else {
        "AI 整理了 " + conceptsAdded + " 个概念（点 × 可删除）" + chunkNote + graphNote
    }
    return KnowledgeOrganizeResult(saved, message, changed = true)
}

/** 概念库身份表 + 索引里已有的概念；正文标注靠它解析成规范名。 */
internal fun identitiesFor(store: KnowledgeStore, metaStore: ConceptMetaStore): List<ConceptIdentity> {
    val known = LinkedHashMap<String, ConceptIdentity>()
    for (identity in metaStore.identities()) {
        if (isAcceptableConceptName(identity.name)) {
            known.putIfAbsent(conceptIdentityKey(identity.name), identity)
        }
    }
    for (summary in store.conceptIndex()) {
        if (isAcceptableConceptName(summary.name)) {
            known.putIfAbsent(conceptIdentityKey(summary.name), ConceptIdentity(summary.name))
        }
    }
    return known.values.toList()
}
