package com.myhealth.domain.share

import com.myhealth.domain.model.Ingredient
import kotlin.math.abs
import kotlin.math.max

/**
 * P27: every authorship rule of the family library, as pure functions.
 *
 * The invariant all of them protect: **a pull never writes to a row that is mine.** Mine means
 * no link, a link without an author (a fork, or a row never shared), or a link whose author is
 * this device ([me]). Only rows imported from someone else are ever replaced, and only by a
 * newer version of the very same share id.
 */
object SharePlanner {

    /** What a remote item is, seen from this device. */
    fun status(item: SharedItem, linksByShareId: Map<String, ShareLink>, me: String?): RemoteStatus {
        if (me != null && item.ownerUid == me) return RemoteStatus.YOURS
        val link = linksByShareId[item.shareId] ?: return RemoteStatus.NOT_IMPORTED
        // A link to this share id that is mine (e.g. restored from my own backup) is still mine.
        if (!link.isTheirs(me)) return RemoteStatus.YOURS
        return if ((link.version ?: 0L) >= item.version) RemoteStatus.UP_TO_DATE else RemoteStatus.UPDATE_AVAILABLE
    }

    /**
     * How a local row stands; [currentHash] is [payloadHash] of the row's payload today, so only a
     * change to shared content counts (not marking it used or as a favourite).
     */
    fun localState(link: ShareLink?, currentHash: String?, me: String?): LocalShareState {
        if (link == null) return LocalShareState.Private
        if (link.isTheirs(me)) {
            return LocalShareState.Theirs(link.authorName.orEmpty(), link.remoteGone)
        }
        val shared = if (link.isMineShared(me)) {
            LocalShareState.Shared(changed = currentHash != null && currentHash != link.payloadHash)
        } else {
            null
        }
        if (link.basedOnShareId != null) {
            return LocalShareState.Fork(link.basedOnName.orEmpty(), link.basedOnAuthor.orEmpty(), shared)
        }
        return shared ?: LocalShareState.Private
    }

    /** True when the UI must not edit the row in place ("Make my copy" instead). */
    fun isReadOnly(link: ShareLink?, me: String?): Boolean = link?.isTheirs(me) == true

    /**
     * What to upload when I share [root]: [root] plus the dependencies that are **mine**, dependencies
     * first, each once. A dependency that is theirs is referenced by its share id and never uploaded
     * again. Sharing a row that is theirs is refused (empty list).
     */
    fun pushClosure(root: ShareRef, dependencies: (ShareRef) -> List<ShareRef>, links: Map<ShareRef, ShareLink>, me: String?): List<ShareRef> {
        if (links[root]?.isTheirs(me) == true) return emptyList()
        val out = LinkedHashSet<ShareRef>()
        fun visit(ref: ShareRef) {
            if (ref in out || links[ref]?.isTheirs(me) == true) return
            dependencies(ref).forEach(::visit)
            out += ref
        }
        visit(root)
        return out.toList()
    }

    /** One step of an import, in order. */
    sealed interface ImportStep {
        val item: SharedItem

        /** Not on the device: insert a new row (or reuse [reuseLocalKey], an ingredient with the same barcode). */
        data class Insert(
            override val item: SharedItem,
            val reuseLocalKey: String? = null,
            /** Plan 07: true when user chose to import a conflicting-barcode ingredient as separate (barcode cleared). */
            val clearBarcode: Boolean = false,
        ) : ImportStep

        /** Theirs and outdated: replace the content of [localKey]. */
        data class Update(override val item: SharedItem, val localKey: String) : ImportStep
    }

    /** Why an import cannot go ahead. */
    sealed interface ImportProblem {
        /** [shareId] needs [missing], which is not in the library any more. */
        data class MissingDependency(val shareId: String, val missing: String) : ImportProblem

        /** Plan 07: incoming ingredient matches a local barcode but diverges > 10% in kcal/macros. */
        data class BarcodeConflict(
            val shareId: String,
            val itemName: String,
            val authorName: String,
            val localIngredientId: Long,
            val localName: String,
            val localKcal: Double,
            val incomingKcal: Double,
        ) : ImportProblem
    }

    data class ImportPlan(val steps: List<ImportStep>, val problems: List<ImportProblem>)

    /**
     * Plan 07: returns true if [local] and [incoming] diverge by more than [thresholdRatio] (10%)
     * on kcal or any primary macro (with a small absolute floor so tiny rounding never triggers).
     */
    fun hasMacroDivergence(
        local: Ingredient,
        incoming: SharePayloads.IngredientPayload,
        thresholdRatio: Double = 0.10,
    ): Boolean {
        fun diverges(a: Double?, b: Double?, minAbsDiff: Double): Boolean {
            if (a == null || b == null) return false
            val diff = abs(a - b)
            if (diff < minAbsDiff) return false
            val base = max(abs(a), abs(b)).coerceAtLeast(1.0)
            return (diff / base) > thresholdRatio
        }
        return diverges(local.kcal, incoming.kcal, minAbsDiff = 10.0) ||
            diverges(local.proteinG, incoming.proteinG, minAbsDiff = 2.0) ||
            diverges(local.carbsG, incoming.carbsG, minAbsDiff = 3.0) ||
            diverges(local.fatG, incoming.fatG, minAbsDiff = 2.0)
    }

    /** Plan 07: optimistic version conflict check before uploading an update. */
    fun hasVersionConflict(localLink: ShareLink?, remoteItem: SharedItem?): Boolean {
        if (localLink == null || remoteItem == null) return false
        val localVer = localLink.version ?: return false
        return remoteItem.version > localVer
    }

    /** Plan 07: forked local items whose original upstream shared item has a newer update. */
    fun forksWithUpstreamUpdate(
        links: Collection<ShareLink>,
        remoteByShareId: Map<String, SharedItem>,
        me: String?,
    ): Set<ShareRef> = links
        .filter { !it.isTheirs(me) && it.basedOnShareId != null }
        .filter { link ->
            val upstream = remoteByShareId[link.basedOnShareId] ?: return@filter false
            val localTs = link.sharedAtMillis ?: 0L
            upstream.updatedAtMillis > localTs
        }
        .mapTo(mutableSetOf()) { it.ref }

    /**
     * Plans importing (or updating) [shareIds] plus whatever they depend on, dependencies first.
     *
     * - Mine (by owner or by link) and up-to-date items need no step; they already resolve.
     * - An ingredient with a barcode the device already has reuses that row ([barcodeOwner]), unless
     *   [barcodeConflict] flags a >10% macro divergence (or [importSeparateShareIds] requests a copy).
     * - A missing dependency is reported, and the item that needs it is left out.
     */
    fun planImport(
        shareIds: List<String>,
        remote: Map<String, SharedItem>,
        linksByShareId: Map<String, ShareLink>,
        me: String?,
        barcodeOwner: (String) -> String? = { null },
    ): ImportPlan = planImport(
        shareIds = shareIds,
        remote = remote,
        linksByShareId = linksByShareId,
        me = me,
        barcodeOwner = barcodeOwner,
        barcodeConflict = { _, _, _ -> null },
        importSeparateShareIds = emptySet(),
    )

    fun planImport(
        shareIds: List<String>,
        remote: Map<String, SharedItem>,
        linksByShareId: Map<String, ShareLink>,
        me: String?,
        barcodeOwner: (String) -> String? = { null },
        barcodeConflict: (barcode: String, item: SharedItem, incoming: SharePayloads.IngredientPayload) -> ImportProblem.BarcodeConflict?,
        importSeparateShareIds: Set<String> = emptySet(),
    ): ImportPlan {
        val steps = LinkedHashMap<String, ImportStep>()
        val problems = mutableListOf<ImportProblem>()
        val failed = mutableSetOf<String>()

        fun visit(id: String, stack: Set<String>): Boolean {
            if (id in steps) return true
            if (id in failed) return false
            val item = remote[id] ?: return false
            if (id in stack) return true
            val deps = SharePayloads.dependencies(item)
            var ok = true
            for (dep in deps) {
                if (remote[dep] == null) {
                    // Gone from the library, but maybe still on the device (imported earlier or mine).
                    if (linksByShareId[dep] == null) {
                        problems += ImportProblem.MissingDependency(id, dep)
                        ok = false
                    }
                } else if (!visit(dep, stack + id)) {
                    ok = false
                }
            }
            if (!ok) {
                failed += id
                return false
            }
            when (status(item, linksByShareId, me)) {
                RemoteStatus.YOURS, RemoteStatus.UP_TO_DATE -> Unit
                RemoteStatus.UPDATE_AVAILABLE ->
                    steps[id] = ImportStep.Update(item, linksByShareId.getValue(id).localKey)
                RemoteStatus.NOT_IMPORTED -> {
                    if (item.kind == ShareKind.INGREDIENT) {
                        val decoded = SharePayloads.decodeIngredient(item.payload)
                        val barcode = decoded?.barcode
                        if (barcode != null && item.shareId in importSeparateShareIds) {
                            steps[id] = ImportStep.Insert(item, reuseLocalKey = null, clearBarcode = true)
                        } else if (barcode != null && decoded != null) {
                            val conflict = barcodeConflict(barcode, item, decoded)
                            if (conflict != null) {
                                problems += conflict
                                failed += id
                                return false
                            }
                            steps[id] = ImportStep.Insert(item, reuseLocalKey = barcodeOwner(barcode))
                        } else {
                            steps[id] = ImportStep.Insert(item, reuseLocalKey = null)
                        }
                    } else {
                        steps[id] = ImportStep.Insert(item, reuseLocalKey = null)
                    }
                }
            }
            return true
        }

        shareIds.distinct().forEach { visit(it, emptySet()) }
        return ImportPlan(steps.values.toList(), problems)
    }

    /** Every imported item with a newer version in the library: what "Update all" imports. */
    fun updatable(remote: Collection<SharedItem>, linksByShareId: Map<String, ShareLink>, me: String?): List<String> =
        remote.filter { status(it, linksByShareId, me) == RemoteStatus.UPDATE_AVAILABLE }.map { it.shareId }

    /** Imported items whose document is gone: the author stopped sharing. Only theirs; mine are never marked. */
    fun gone(links: Collection<ShareLink>, remoteIds: Set<String>, me: String?): List<ShareLink> =
        links.filter { it.isTheirs(me) && !it.remoteGone && it.shareId !in remoteIds }

    /** My shared rows whose content changed since their last upload: what "Upload my changes" pushes. */
    fun changedMine(links: Collection<ShareLink>, currentHash: (ShareRef) -> String?, me: String?): List<ShareRef> =
        links.filter { it.isMineShared(me) }
            .filter { link -> currentHash(link.ref)?.let { it != link.payloadHash } == true }
            .map { it.ref }

    /** A short, stable fingerprint of a payload (64-bit FNV-1a, hex). */
    fun payloadHash(payload: String): String {
        var h = -0x340d631b7bdddcdbL
        for (b in payload.encodeToByteArray()) {
            h = h xor (b.toLong() and 0xff)
            h *= 0x100000001b3L
        }
        return h.toULong().toString(16)
    }

    /** The link for my copy ([newLocalKey]) of the theirs row [original]: credit kept, author cleared. */
    fun forkLink(original: ShareLink, originalName: String, newLocalKey: String): ShareLink = ShareLink(
        kind = original.kind,
        localKey = newLocalKey,
        basedOnShareId = original.shareId ?: original.basedOnShareId,
        basedOnName = originalName,
        basedOnAuthor = original.authorName ?: original.basedOnAuthor,
    )

    /** The link after I uploaded [ref] as [shareId] at [version]. A fork keeps its credit. */
    fun pushedLink(
        existing: ShareLink?,
        ref: ShareRef,
        shareId: String,
        me: String,
        myName: String,
        version: Long,
        nowMillis: Long,
        payload: String = "",
    ): ShareLink =
        (existing ?: ShareLink(ref.kind, ref.localKey)).copy(
            payloadHash = payloadHash(payload),
            shareId = shareId,
            authorId = me,
            authorName = myName,
            version = version,
            sharedAtMillis = nowMillis,
            remoteGone = false,
        )

    /** The link after importing [item] into [localKey]. */
    fun importedLink(item: SharedItem, localKey: String, nowMillis: Long): ShareLink = ShareLink(
        kind = item.kind,
        localKey = localKey,
        shareId = item.shareId,
        authorId = item.ownerUid,
        authorName = item.authorName,
        version = item.version,
        sharedAtMillis = nowMillis,
        payloadHash = payloadHash(item.payload),
    )
}
