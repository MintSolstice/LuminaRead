package com.luminaread.app.core.source

/**
 * 榜单/书城流式验货找源的动态质量筛选、同名镜像去重与完整度排序策略：
 * 1. **长篇残缺源动态淘汰**：当同书已验出中长篇完整源（小说 >= 150 章 / 漫画 >= 80 话）时，
 *    自动淘汰确认无后续分页（`!tocIncomplete`）且章节数远低于完整源的残缺试读源（如 25/50 章），
 *    并将其转入可折叠过滤列表标明原因，同时**不计入早停绿源配额**，促使引擎继续深挖真正完整的千章好源；
 * 2. **短篇名著与分页大站零误杀**：
 *    - 短篇/中篇（所有已验源 < 150 章）永不触发残缺淘汰；
 *    - 分页目录源（`tocIncomplete == true`）保留在列表后排并标注「分页目录」，但在长篇场景下不抢占完整千章源的早停名额；
 * 3. **同名镜像源去重**：归一化同名书源（如重复出现的 3 条「书海阁子」），只保留完整度最高、速度最快的 1 条。
 */
internal data class ReconciledSourceMatch(
    val orderedCandidates: List<VerifiedSourceCandidate>,
    val visibleVerifiedCount: Int,
    val qualifiedQuotaCount: Int,
    val referenceMaxChapters: Int
)

internal object SourceMatchQualityPolicy {

    private const val NOVEL_LONG_BOOK_MIN_CHAPTERS = 150
    private const val NOVEL_STUB_ABSOLUTE_FLOOR = 80
    private const val COMIC_LONG_BOOK_MIN_CHAPTERS = 80
    private const val COMIC_STUB_ABSOLUTE_FLOOR = 20
    private const val RELATIVE_STUB_RATIO = 0.25f

    internal fun normalizeSourceDisplayName(raw: String): String {
        return raw
            .trim()
            .replace('\u3000', ' ')
            .replace(Regex("\\s+"), " ")
            .lowercase()
    }

    internal fun computeReferenceMaxChapters(candidates: Collection<VerifiedSourceCandidate>): Int {
        var completeMax = 0
        var anyMax = 0
        for (c in candidates) {
            if (c.status != VerifiedSourceStatus.VERIFIED) continue
            if (c.chapterCount > anyMax) anyMax = c.chapterCount
            if (!c.tocIncomplete && c.chapterCount > completeMax) {
                completeMax = c.chapterCount
            }
        }
        return if (completeMax > 0) completeMax else anyMax
    }

    internal fun minAcceptableChapters(referenceMaxChapters: Int, mediaType: Int): Int {
        return if (mediaType == 2) {
            if (referenceMaxChapters < COMIC_LONG_BOOK_MIN_CHAPTERS) {
                0
            } else {
                maxOf(COMIC_STUB_ABSOLUTE_FLOOR, (referenceMaxChapters * RELATIVE_STUB_RATIO).toInt())
            }
        } else {
            if (referenceMaxChapters < NOVEL_LONG_BOOK_MIN_CHAPTERS) {
                0
            } else {
                maxOf(NOVEL_STUB_ABSOLUTE_FLOOR, (referenceMaxChapters * RELATIVE_STUB_RATIO).toInt())
            }
        }
    }

    /**
     * 判断是否为长篇场景下的真·残缺/断更源（明确无后续分页且章数远低于已知完整源）。
     */
    internal fun isTruncatedStubSource(
        chapterCount: Int,
        tocIncomplete: Boolean,
        referenceMaxChapters: Int,
        mediaType: Int
    ): Boolean {
        if (tocIncomplete) return false
        val threshold = minAcceptableChapters(referenceMaxChapters, mediaType)
        return threshold > 0 && chapterCount < threshold
    }

    /**
     * 判断是否为长篇场景下尚未展开目录的低章分页源（保留展示但排在千章完整源之后，且不占早停配额）。
     */
    internal fun isDeferredPaginatedSource(
        chapterCount: Int,
        tocIncomplete: Boolean,
        referenceMaxChapters: Int,
        mediaType: Int
    ): Boolean {
        if (!tocIncomplete) return false
        val threshold = minAcceptableChapters(referenceMaxChapters, mediaType)
        return threshold > 0 && chapterCount < threshold
    }

    internal fun reconcileCandidates(
        rawCandidates: Collection<VerifiedSourceCandidate>,
        mediaType: Int,
        isComplete: Boolean
    ): ReconciledSourceMatch {
        val unit = if (mediaType == 2) "话" else "章"
        val refMax = computeReferenceMaxChapters(rawCandidates)

        val keptVerified = mutableListOf<VerifiedSourceCandidate>()
        val verifying = mutableListOf<VerifiedSourceCandidate>()
        val failed = mutableListOf<VerifiedSourceCandidate>()

        for (c in rawCandidates) {
            when (c.status) {
                VerifiedSourceStatus.VERIFIED -> {
                    if (isTruncatedStubSource(c.chapterCount, c.tocIncomplete, refMax, mediaType)) {
                        failed.add(
                            c.copy(
                                status = VerifiedSourceStatus.FAILED,
                                failReason = "章节残缺（仅 ${c.chapterCount}$unit，远低于完整源 $refMax$unit）",
                                prefetchedDetail = null
                            )
                        )
                    } else {
                        keptVerified.add(c)
                    }
                }
                VerifiedSourceStatus.VERIFYING -> {
                    if (!isComplete) verifying.add(c)
                }
                VerifiedSourceStatus.FAILED -> failed.add(c)
            }
        }

        // 同名镜像源聚合去重：同名只保留完整度更高、章数更多、响应更快的 1 条
        val dedupedByName = LinkedHashMap<String, VerifiedSourceCandidate>()
        for (c in keptVerified) {
            val normName = normalizeSourceDisplayName(c.item.sourceName)
            val dedupKey = normName.ifEmpty { c.item.sourceUrl }
            val existing = dedupedByName[dedupKey]
            if (existing == null || isBetterDuplicate(c, existing, refMax, mediaType)) {
                dedupedByName[dedupKey] = c
            }
        }

        val sortedVerified = dedupedByName.values.sortedWith(
            compareBy<VerifiedSourceCandidate>(
                { if (isDeferredPaginatedSource(it.chapterCount, it.tocIncomplete, refMax, mediaType)) 1 else 0 },
                { completenessTier(it.chapterCount, refMax, mediaType) },
                { -(it.matchScore / 10) },
                { -it.chapterCount },
                { if (it.elapsedMs > 0L) it.elapsedMs else Long.MAX_VALUE }
            )
        )

        val sortedVerifying = verifying.sortedWith(
            compareBy<VerifiedSourceCandidate>({ -it.matchScore })
        )

        val sortedFailed = failed.sortedWith(
            compareBy<VerifiedSourceCandidate>(
                { -it.chapterCount },
                { -it.matchScore },
                { if (it.elapsedMs > 0L) it.elapsedMs else Long.MAX_VALUE }
            )
        )

        // 早停配额只计入“非残缺、已去重、非低章未展开分页”的真正高完整度绿源
        val qualifiedQuota = sortedVerified.count { c ->
            !isDeferredPaginatedSource(c.chapterCount, c.tocIncomplete, refMax, mediaType)
        }

        return ReconciledSourceMatch(
            orderedCandidates = sortedVerified + sortedVerifying + sortedFailed,
            visibleVerifiedCount = sortedVerified.size,
            qualifiedQuotaCount = qualifiedQuota,
            referenceMaxChapters = refMax
        )
    }

    private fun completenessTier(chapterCount: Int, refMax: Int, mediaType: Int): Int {
        val threshold = minAcceptableChapters(refMax, mediaType)
        if (threshold <= 0 || refMax <= 0) return 0
        val ratio = chapterCount.toFloat() / refMax.toFloat()
        return when {
            ratio >= 0.80f -> 0
            ratio >= 0.50f -> 1
            else -> 2
        }
    }

    private fun isBetterDuplicate(
        candidate: VerifiedSourceCandidate,
        existing: VerifiedSourceCandidate,
        refMax: Int,
        mediaType: Int
    ): Boolean {
        val candDeferred = isDeferredPaginatedSource(candidate.chapterCount, candidate.tocIncomplete, refMax, mediaType)
        val existDeferred = isDeferredPaginatedSource(existing.chapterCount, existing.tocIncomplete, refMax, mediaType)
        if (candDeferred != existDeferred) return !candDeferred
        if (candidate.chapterCount != existing.chapterCount) return candidate.chapterCount > existing.chapterCount
        if (candidate.matchScore != existing.matchScore) return candidate.matchScore > existing.matchScore
        val cMs = if (candidate.elapsedMs > 0L) candidate.elapsedMs else Long.MAX_VALUE
        val eMs = if (existing.elapsedMs > 0L) existing.elapsedMs else Long.MAX_VALUE
        return cMs < eMs
    }
}
