package com.amyrmo.damavand.lite

import android.content.Context
import android.util.Base64
import com.amyrmo.damavand.lite.aether.AetherFmt
import com.amyrmo.damavand.lite.aether.AetherSettings
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONObject
import java.io.File

/**
 * Profiles + subscriptions, stored as plain JSON files.
 *
 * Subscriptions are NEVER shown as a browsable list (Khazar rule carried
 * over): they are imported, their profiles appear in the Servers tab, and
 * that is all the user ever sees of them.
 */
class ProfileRepository(private val context: Context) {

    private val json = Json { ignoreUnknownKeys = true }
    private val profilesFile: File get() = File(context.filesDir, "profiles.json")
    private val subscriptionsFile: File get() = File(context.filesDir, "subscriptions.json")
    private val chainsFile: File get() = File(context.filesDir, "chains.json")
    private val deletedLinksFile: File get() = File(context.filesDir, "deleted-links.json")

    /**
     * 3.1.1 — the ping-wipe race: test-all ran one updatePing per
     * profile IN PARALLEL, each a load → modify → save on profiles.json
     * with a plain writeText. A load landing mid-write saw a truncated
     * file, decoded to [], and saved [] — every config gone. So:
     * (a) every read-modify-write runs under [fileLock], and
     * (b) every write is atomic (temp file + rename), so a reader
     * never sees a torn file. synchronized() is reentrant, so nested
     * calls (deleteProfile → markDeleted → pruneChains) are safe.
     */
    private val fileLock: Any get() = FILE_LOCK

    companion object {
        /**
         * ONE lock for the whole process. It used to be a per-instance
         * field, but the ViewModel, SubRefreshWorker, the share/deep-link
         * activity, the tile, Tasker and the service each create their
         * own ProfileRepository — so a background subscription refresh
         * and a test-all ping save did not exclude each other, and both
         * wrote the SAME "<file>.tmp" at once (torn JSON -> load() == []
         * -> the next save wipes every profile).
         */
        internal val FILE_LOCK = Any()
    }

    /**
     * 1.0.4 (C-4): a file that exists but does not parse is CORRUPT,
     * not missing — preserve its bytes under a .corrupt-<time> name
     * instead of silently returning the default. Without this the
     * next read-modify-write save overwrote every profile with the
     * default, and the data was gone for good.
     */
    private fun preserveCorrupt(file: File) {
        runCatching {
            val bad = File(
                file.parent,
                file.name + ".corrupt-" + System.currentTimeMillis(),
            )
            file.renameTo(bad)
        }
    }

    /** Write [text] to [file] atomically via temp + rename. */
    private fun atomicWrite(file: File, text: String) {
        synchronized(fileLock) {
            try {
                val tmp = File(file.parent, file.name + ".tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(file)) {
                    // Same-directory rename failed (rare): try via a
                    // second temp. NEVER writeText the live file — a
                    // failure part-way would truncate it (1.0.1.18, L1).
                    val tmp2 = File(file.parent, file.name + ".tmp2")
                    tmp.copyTo(tmp2, overwrite = true)
                    if (!tmp2.renameTo(file)) {
                        tmp.delete()
                        tmp2.delete()
                    } else {
                        tmp.delete()
                    }
                }
            } catch (_: Exception) {
                // Keep the old file: a failed save must never destroy
                // the last good profiles/subscriptions/chains.
                runCatching { File(file.parent, file.name + ".tmp").delete() }
                runCatching { File(file.parent, file.name + ".tmp2").delete() }
            }
            Unit
        }
    }

    // ---- profiles ----

    fun loadProfiles(): List<Profile> {
        return try {
            if (!profilesFile.exists()) return emptyList()
            json.decodeFromString<List<Profile>>(profilesFile.readText())
        } catch (_: Exception) {
            // 1.0.4 (C-4): corrupt, not missing — keep the bytes.
            preserveCorrupt(profilesFile)
            emptyList()
        }
    }

    fun saveProfiles(profiles: List<Profile>) {
        try {
            atomicWrite(profilesFile, json.encodeToString(profiles))
        } catch (_: Exception) {
        }
    }

    fun selectedProfile(selectedId: String?): Profile? {
        val profiles = loadProfiles()
        if (profiles.isEmpty()) return null
        // 1.0.4 (C-3): a missing id used to silently return the FIRST
        // profile, so the app connected to a server the user never
        // picked (e.g. after that profile was deleted). No profile is
        // better than the wrong one — callers must handle null.
        return profiles.firstOrNull { it.id == selectedId }
    }

    fun updateProfile(updated: Profile) {
        synchronized(fileLock) {
            val profiles = loadProfiles().map { if (it.id == updated.id) updated else it }
            saveProfiles(profiles)
        }
    }

    /**
     * Load, transform and save the profile list as ONE step under the
     * process-wide lock (3.2.16, #53): the old load-then-save pairs in
     * the ViewModel let a subscription refresh or a ping save landing
     * in between be overwritten. Same shape as updateProfile.
     */
    fun updateProfiles(transform: (List<Profile>) -> List<Profile>) {
        synchronized(fileLock) {
            saveProfiles(transform(loadProfiles()))
        }
    }

    fun updatePing(profileId: String, pingMs: Long) {
        synchronized(fileLock) {
            val now = System.currentTimeMillis()
            val profiles = loadProfiles().map {
                if (it.id == profileId) it.copy(lastPingMs = pingMs, lastTestedAt = now) else it
            }
            saveProfiles(profiles)
        }
    }

    /**
     * 3.1.1 — test-all's batched ping save: ONE load, apply every
     * result, ONE save. No per-profile file rewrite, no race at all.
     */
    fun updatePings(pings: Map<String, Long>) {
        if (pings.isEmpty()) return
        synchronized(fileLock) {
            val now = System.currentTimeMillis()
            val profiles = loadProfiles().map {
                val ping = pings[it.id]
                if (ping != null) it.copy(lastPingMs = ping, lastTestedAt = now) else it
            }
            saveProfiles(profiles)
        }
    }

    /**
     * Delete one profile for good: it leaves the list, its link goes on
     * the deleted-links blocklist (so a subscription refresh does NOT
     * resurrect it), and every chain loses it as a member.
     */
    fun deleteProfile(id: String) {
        synchronized(fileLock) {
            val profiles = loadProfiles()
            val profile = profiles.firstOrNull { it.id == id } ?: return
            val remaining = profiles.filter { it.id != id }
            saveProfiles(remaining)
            // 1.0.4 (C-5): a duplicate shares the original's link — only
            // block the link when NO profile with it is left, or
            // deleting the copy deletes the original on the next refresh.
            if (remaining.none { it.link == profile.link }) {
                markDeleted(profile.link)
            }
            pruneChains(id)
        }
    }

    /** A copy of [profile] with a fresh id and a localized «copy» suffix in its name. */
    fun duplicateProfile(profile: Profile): Profile {
        synchronized(fileLock) {
            val copy = profile.copy(
                id = Profile.idFor(profile.link) + "-c" + System.currentTimeMillis().toString(16),
                name = profile.name + context.getString(R.string.profile_copy_suffix),
            )
            saveProfiles(loadProfiles() + copy)
            return copy
        }
    }

    /** Rename a profile (its link is untouched). */
    fun renameProfile(id: String, name: String) {
        synchronized(fileLock) {
            val profiles = loadProfiles().map {
                if (it.id == id) it.copy(name = name.trim().ifEmpty { it.name }, userRenamed = true) else it
            }
            saveProfiles(profiles)
        }
    }

    /**
     * Replace a profile's link: re-parse the new link and update the
     * protocol/address/port from it. Returns false when the new link
     * does not parse.
     */
    fun updateProfileLink(id: String, newLink: String): Boolean {
        val parsed = XrayConfig.parse(newLink.trim()) ?: return false
        val remark = newLink.trim().substringAfter("#", "").let {
            try {
                java.net.URLDecoder.decode(it, "UTF-8")
            } catch (_: Exception) {
                it
            }
        }.trim()
        synchronized(fileLock) {
            val profiles = loadProfiles().map {
                if (it.id == id) {
                    it.copy(
                        link = newLink.trim(),
                        proto = parsed.proto,
                        address = parsed.addr,
                        port = parsed.port,
                        name = remark.ifEmpty { it.name },
                        // A remark the user typed is their chosen name.
                        userRenamed = if (remark.isNotEmpty()) true else it.userRenamed,
                    )
                } else it
            }
            saveProfiles(profiles)
        }
        return true
    }

    /** Move a profile into another subscription group ("" = دستی). */
    fun moveProfile(id: String, subscriptionUrl: String) {
        synchronized(fileLock) {
            val profiles = loadProfiles().map {
                if (it.id == id) it.copy(subscriptionUrl = subscriptionUrl) else it
            }
            saveProfiles(profiles)
        }
    }

    // ---- deleted-links blocklist (3.0.0, PattNG delete) ----

    private fun loadDeletedLinkIds(): Set<String> {
        return try {
            if (!deletedLinksFile.exists()) emptySet()
            else json.decodeFromString<Set<String>>(deletedLinksFile.readText())
        } catch (_: Exception) {
            // 1.0.4 (C-4): a corrupt blocklist used to read as empty, so
            // the next refresh resurrected every profile the user deleted.
            preserveCorrupt(deletedLinksFile)
            emptySet()
        }
    }

    private fun markDeleted(link: String) {
        try {
            val ids = loadDeletedLinkIds().toMutableSet()
            // The fragment-free id (issue #91): a panel rename must
            // not resurrect this server on the next refresh.
            ids.add(Profile.idForStable(link))
            atomicWrite(deletedLinksFile, json.encodeToString(ids.toList()))
        } catch (_: Exception) {
        }
    }

    /** A re-pasted single link is explicit intent: lift the block. */
    private fun unmarkDeleted(link: String) {
        try {
            val ids = loadDeletedLinkIds().toMutableSet()
            val changed = ids.remove(Profile.idFor(link)) || ids.remove(Profile.idForStable(link))
            if (changed) {
                atomicWrite(deletedLinksFile, json.encodeToString(ids.toList()))
            }
        } catch (_: Exception) {
        }
    }

    /**
     * True when the link is on the deleted-links blocklist — by its
     * full-link id (entries written before 1.0.1.2) or its
     * fragment-free id (issue #91).
     */
    private fun isDeletedLink(blocked: Set<String>, link: String): Boolean =
        Profile.idFor(link) in blocked || Profile.idForStable(link) in blocked

    // ---- chains (3.0.0, PattNG PROXYCHAIN) ----

    fun loadChains(): List<Chain> {
        return try {
            if (!chainsFile.exists()) emptyList()
            else json.decodeFromString<List<Chain>>(chainsFile.readText())
        } catch (_: Exception) {
            // 1.0.4 (C-4): see loadProfiles — preserve the corrupt bytes.
            preserveCorrupt(chainsFile)
            emptyList()
        }
    }

    private fun saveChains(chains: List<Chain>) {
        try {
            atomicWrite(chainsFile, json.encodeToString(chains))
        } catch (_: Exception) {
        }
    }

    /** Create a chain from the picked member ids (entry first, exit last). */
    fun addChain(memberIds: List<String>): Chain {
        synchronized(fileLock) {
            val chains = loadChains()
            var n = 1
            while (chains.any { it.name == context.getString(R.string.chain_default_name, n) }) n++
            val chain = Chain(
                id = "chain-" + System.currentTimeMillis().toString(16),
                name = context.getString(R.string.chain_default_name, n),
                memberIds = memberIds
            )
            saveChains(chains + chain)
            return chain
        }
    }

    fun deleteChain(id: String) {
        synchronized(fileLock) {
            saveChains(loadChains().filter { it.id != id })
        }
    }

    /**
     * Replace a chain's members (1.0.6, PattNG P76 chain detail
     * editor): the caller owns the order. A list shorter than two
     * members is refused here — the VM deletes the chain instead
     * (same rule as pruneChains).
     */
    fun updateChain(id: String, memberIds: List<String>): Boolean {
        if (memberIds.size < 2) return false
        synchronized(fileLock) {
            val chains = loadChains()
            if (chains.none { it.id == id }) return false
            saveChains(chains.map { if (it.id == id) it.copy(memberIds = memberIds) else it })
            return true
        }
    }

    /**
     * Drop [profileId] from every chain. A chain left with fewer than
     * two members is deleted outright — a one-member chain is just the
     * profile itself (PattNG treats a one-member chain as NORMAL).
     */
    fun pruneChains(profileId: String) {
        synchronized(fileLock) {
            val pruned = loadChains().mapNotNull { chain ->
                val members = chain.memberIds.filter { it != profileId }
                if (members.size < 2) null else chain.copy(memberIds = members)
            }
            saveChains(pruned)
        }
    }

    // ---- subscriptions (3.1.0: full PattNG management) ----

    /**
     * Result of a subscription fetch, so the UI can say WHY it failed
     * instead of one generic error (2.0.1 — on-device 2.0.0 gave no
     * usable reason when a GitHub-hosted sub would not load).
     */
    sealed interface FetchResult {
        /** [profiles] are the newly parsed ones; [skippedUnsupported] counts
         *  links whose protocol Lite does not speak (tuic, …). */
        data class Ok(
            val profiles: List<Profile>,
            val skippedUnsupported: Int,
            val userInfo: SubUserInfo? = null,
        ) : FetchResult
        /** Nothing could be downloaded from any candidate URL. */
        data object NetworkError : FetchResult
        /** The server answered, but with an HTTP error (404/403 for a
         *  dead subscription URL) — not a network failure (1.0.1.2,
         *  #111). */
        data class HttpError(val status: Int) : FetchResult
        /** A body downloaded, but it held no usable link at all. */
        data class NoUsableLinks(val skippedUnsupported: Int) : FetchResult
        /** A pasted config link (not a subscription URL) that Lite cannot parse. */
        data object SingleLinkInvalid : FetchResult
    }

    /**
     * Stored subscriptions. The file used to hold a plain list of URL
     * strings (3.0.0); an old file migrates to [Subscription] objects
     * on first read.
     */
    fun loadSubscriptions(): List<Subscription> {
        return try {
            if (!subscriptionsFile.exists()) return emptyList()
            val text = subscriptionsFile.readText()
            try {
                json.decodeFromString<List<Subscription>>(text)
            } catch (_: Exception) {
                json.decodeFromString<List<String>>(text).map { Subscription(url = it) }
            }
        } catch (_: Exception) {
            // 1.0.4 (C-4): see loadProfiles — preserve the corrupt bytes.
            preserveCorrupt(subscriptionsFile)
            emptyList()
        }
    }

    private fun saveSubscriptions(subs: List<Subscription>) {
        try {
            atomicWrite(subscriptionsFile, json.encodeToString(subs))
        } catch (_: Exception) {
        }
    }

    fun renameSubscription(url: String, name: String) {
        synchronized(fileLock) {
            saveSubscriptions(loadSubscriptions().map {
                if (it.url == url) it.copy(name = name.trim()) else it
            })
        }
    }

    fun setSubscriptionAutoUpdate(url: String, autoUpdate: Boolean) {
        synchronized(fileLock) {
            saveSubscriptions(loadSubscriptions().map {
                if (it.url == url) it.copy(autoUpdate = autoUpdate) else it
            })
        }
    }

    /**
     * Delete a subscription and every profile that came from it. The
     * profiles are NOT blocklisted — the subscription itself is gone,
     * so a refresh can never resurrect them.
     */
    fun deleteSubscription(url: String) {
        synchronized(fileLock) {
            saveSubscriptions(loadSubscriptions().filter { it.url != url })
            val remaining = loadProfiles().filter { it.subscriptionUrl != url }
            saveProfiles(remaining)
            // Drop any chain member that no longer exists; a chain left
            // with fewer than two members is deleted outright.
            val alive = remaining.map { it.id }.toSet()
            val pruned = loadChains().mapNotNull { chain ->
                val members = chain.memberIds.filter { it in alive }
                if (members.size < 2) null else chain.copy(memberIds = members)
            }
            saveChains(pruned)
        }
    }

    /** Re-fetch ONE subscription and merge (dedupe by link). */
    fun refreshOne(url: String): FetchResult {
        // Network first, OUTSIDE the lock — the merge below is the
        // only part that touches files (3.1.1).
        return when (val fetched = fetchSubscription(url)) {
            is FetchResult.Ok -> {
                synchronized(fileLock) {
                    val existing = loadProfiles()
                    val blocked = loadDeletedLinkIds()
                    val fresh = fetched.profiles.filter { !isDeletedLink(blocked, it.link) }
                    // 1.0.1.2 (#90): REPLACE this subscription's
                    // profiles instead of appending — servers removed
                    // or renamed on the panel used to linger forever,
                    // and a renamed server duplicated (old link + new
                    // link side by side). Other subscriptions stay.
                    // A surviving link keeps its last ping result.
                    val kept = existing.filter { it.subscriptionUrl != url }
                    val keptLinks = kept.map { it.link }.toHashSet()
                    val byLink = existing.associateBy { it.link }
                    // 1.0.1.18 (H4): the same link served by two
                    // subscriptions shares one id — keep only this sub's
                    // copy, or the Servers All tab crashes on the
                    // duplicate key. Dedupe within the fetch too.
                    val freshDeduped = fresh.distinctBy { it.link }
                        .filter { it.link !in keptLinks }
                    // 1.0.1.18 (M2): a surviving link keeps its last
                    // ping AND its last test time; a name the user chose
                    // in the app wins over the panel's name.
                    val freshWithPing = freshDeduped.map { p ->
                        val old = byLink[p.link] ?: return@map p
                        p.copy(
                            lastPingMs = if (old.lastPingMs >= 0) old.lastPingMs else p.lastPingMs,
                            lastTestedAt = old.lastTestedAt,
                            name = if (old.userRenamed) old.name else p.name,
                            userRenamed = old.userRenamed,
                        )
                    }
                    saveProfiles(kept + freshWithPing)
                    // Prune chains whose members vanished with the
                    // removed servers (same rule as deleteSubscription).
                    val alive = (kept + freshWithPing).map { it.id }.toSet()
                    val pruned = loadChains().mapNotNull { chain ->
                        val members = chain.memberIds.filter { it in alive }
                        if (members.size < 2) null else chain.copy(memberIds = members)
                    }
                    saveChains(pruned)
                    val info = fetched.userInfo
                    saveSubscriptions(loadSubscriptions().map {
                        if (it.url == url) it.copy(
                            lastUpdated = System.currentTimeMillis(),
                            upload = info?.upload ?: it.upload,
                            download = info?.download ?: it.download,
                            total = info?.total ?: it.total,
                            expire = info?.expire ?: it.expire,
                            websiteUrl = info?.websiteUrl?.ifBlank { it.websiteUrl } ?: it.websiteUrl,
                            supportUrl = info?.supportUrl?.ifBlank { it.supportUrl } ?: it.supportUrl,
                            title = info?.title?.ifBlank { it.title } ?: it.title,
                        ) else it
                    })
                    // 1.0.7 (C-19): report what was actually STORED
                    // (post-dedupe, post-deleted-filter), not the
                    // pre-dedupe fetch — the UI showed more "added"
                    // than was really saved.
                    FetchResult.Ok(freshWithPing, fetched.skippedUnsupported, info)
                }
            }
            else -> fetched
        }
    }

    /**
     * GitHub file-page URLs pasted from a browser do not serve the raw
     * file — normalize them to raw.githubusercontent.com first:
     * - github.com/u/r/blob/b/p → raw.githubusercontent.com/u/r/b/p
     * - github.com/u/r/raw/refs/heads/b/p → raw.githubusercontent.com/u/r/b/p
     * - raw.githubusercontent.com/u/r/refs/heads/b/p → raw.githubusercontent.com/u/r/b/p
     */
    fun normalizeSubUrl(url: String): String {
        val u = url.trim()
        val ghBlob = Regex("^https://github\\.com/([^/]+)/([^/]+)/blob/([^/]+)/(.+)$").matchEntire(u)
        if (ghBlob != null) {
            val (user, repo, branch, path) = ghBlob.destructured
            return "https://raw.githubusercontent.com/$user/$repo/$branch/$path"
        }
        val ghRaw = Regex("^https://github\\.com/([^/]+)/([^/]+)/raw/(?:refs/heads/)?([^/]+)/(.+)$").matchEntire(u)
        if (ghRaw != null) {
            val (user, repo, branch, path) = ghRaw.destructured
            return "https://raw.githubusercontent.com/$user/$repo/$branch/$path"
        }
        val rawRef = Regex("^https://raw\\.githubusercontent\\.com/([^/]+)/([^/]+)/refs/heads/([^/]+)/(.+)$").matchEntire(u)
        if (rawRef != null) {
            val (user, repo, branch, path) = rawRef.destructured
            return "https://raw.githubusercontent.com/$user/$repo/$branch/$path"
        }
        return u
    }

    /**
     * jsDelivr mirror for a raw.githubusercontent.com URL — the same
     * file from a CDN that is reachable when GitHub itself is not
     * (seen on-device: github.com would not load without a VPN).
     * Returns null for non-GitHub URLs.
     */
    fun jsDelivrMirror(rawUrl: String): String? {
        val m = Regex("^https://raw\\.githubusercontent\\.com/([^/]+)/([^/]+)/([^/]+)/(.+)$").matchEntire(rawUrl)
            ?: return null
        val (user, repo, branch, path) = m.destructured
        return "https://cdn.jsdelivr.net/gh/$user/$repo@$branch/$path"
    }

    /**
     * Plain download of one URL; null body on any failure. Uses [HttpFetch],
     * which tries the default route first and then every non-VPN network
     * underneath it — so a subscription loads whether the VPN is on or
     * off, even when one of the two paths is broken (2.0.2). Also
     * returns the parsed `subscription-userinfo` header when the
     * panel sends one (3.2.0, subscription card). The third element is
     * the HTTP status when the server answered with an error (1.0.1.2,
     * #111) — null on transport failure or success.
     */
    private fun fetchBody(url: String): Triple<String?, SubUserInfo?, Int?> {
        val outcome = HttpFetch.openConnectionDetailed(context, url, 15_000, 30_000, "DamavandLite/2.0.2")
        if (outcome is HttpFetch.Outcome.HttpError) return Triple(null, null, outcome.status)
        val conn = (outcome as? HttpFetch.Outcome.Ok)?.connection
            ?: return Triple(null, null, null)
        return try {
            val userInfo = parseUserInfo(conn.getHeaderField("subscription-userinfo"))
            // 3.2.27 (ZedSecure SubscriptionHeaders): `profile-title`
            // is its own header, not part of subscription-userinfo.
            val title = decodeProfileTitle(conn.getHeaderField("profile-title"))
            // 1.0.1.2 (#76): the title used to ride only on a
            // userInfo — with no subscription-userinfo header the
            // panel's profile-title was dropped entirely. Attach it
            // even when userInfo is null.
            val info = userInfo?.copy(title = title)
                ?: title.takeIf { it.isNotBlank() }?.let { SubUserInfo(title = it) }
            // 1.0.7 (C-20): never load an unbounded body into memory
            // — a hostile/misbehaving panel could OOM the app. A
            // subscription is text; 10 MB is far above any real one.
            val body = conn.inputStream.use { HttpFetch.readTextCapped(it, 10 * 1024 * 1024) }
                ?: return Triple(null, null, null)
            Triple(body, info, null)
        } catch (_: Exception) {
            Triple(null, null, null)
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Decode a `profile-title` header value (3.2.27, ZedSecure
     * SubscriptionHeaders.decodeTitle verbatim): a `base64:` prefix
     * decodes as standard Base64, then URL-safe; a Latin-1 string
     * with high bytes re-decodes as UTF-8; anything else is used
     * raw. At most 60 chars, whitespace collapsed.
     */
    private fun decodeProfileTitle(header: String?): String {
        val raw = header?.trim().orEmpty()
        if (raw.isEmpty()) return ""
        val decoded = if (raw.startsWith("base64:", ignoreCase = true)) {
            val payload = raw.substring("base64:".length).trim()
            runCatching {
                java.util.Base64.getDecoder().decode(payload).decodeToString()
            }.recoverCatching {
                java.util.Base64.getUrlDecoder().decode(payload).decodeToString()
            }.getOrNull() ?: return ""
        } else if (raw.all { it.code < 256 } && raw.any { it.code >= 128 }) {
            val bytes = ByteArray(raw.length) { raw[it].code.toByte() }
            bytes.decodeToString().takeIf { '�' !in it } ?: raw
        } else {
            raw
        }
        return decoded.trim().replace(Regex("\\s+"), " ").take(60).takeIf { it.isNotEmpty() } ?: ""
    }

    /** Parse `upload=…; download=…; total=…; expire=…` (bytes, epoch s),
     *  plus `profile-web-page-url=…` / `support-url=…` (3.2.1). */
    private fun parseUserInfo(header: String?): SubUserInfo? {
        if (header.isNullOrBlank()) return null
        var upload: Long? = null
        var download: Long? = null
        var total: Long? = null
        var expire: Long? = null
        var websiteUrl = ""
        var supportUrl = ""
        for (part in header.split(';')) {
            val kv = part.trim().split('=', limit = 2)
            if (kv.size != 2) continue
            val key = kv[0].trim().lowercase()
            val raw = kv[1].trim()
            when (key) {
                "profile-web-page-url" -> websiteUrl = raw
                "support-url" -> supportUrl = raw
                else -> {
                    val value = raw.toLongOrNull() ?: continue
                    when (key) {
                        "upload" -> upload = value
                        "download" -> download = value
                        "total" -> total = value
                        "expire" -> expire = value
                    }
                }
            }
        }
        return SubUserInfo(upload, download, total, expire, websiteUrl, supportUrl)
    }

    /**
     * Fetch one subscription URL and return the profiles it contains.
     * The body may be plain text (one link per line) or base64-encoded.
     * Tries the URL as given (normalized), then its jsDelivr mirror.
     */
    fun fetchSubscription(url: String): FetchResult {
        val normalized = normalizeSubUrl(url)
        val candidates = listOfNotNull(normalized, jsDelivrMirror(normalized)).distinct()
        var anyBody = false
        var maxSkipped = 0
        var lastHttpStatus: Int? = null
        for (candidate in candidates) {
            val (body, userInfo, httpStatus) = fetchBody(candidate)
            if (httpStatus != null) lastHttpStatus = httpStatus
            if (body == null) continue
            anyBody = true
            val text = decodeSubscriptionBody(body)
            val (profiles, skippedHere) = parseLinks(text, url)
            // 1.0.7 (C-22): the Ok count belongs to THIS candidate's
            // body (#112 — a failed candidate's count must not ride
            // on a successful fetch). But when NO candidate yields
            // profiles, the NoUsableLinks count is the largest seen,
            // not the last candidate's — a mirror with 0 links used
            // to hide the primary's 5 unsupported ones.
            maxSkipped = maxOf(maxSkipped, skippedHere)
            if (profiles.isNotEmpty()) return FetchResult.Ok(profiles, skippedHere, userInfo)
        }
        return if (anyBody) {
            FetchResult.NoUsableLinks(maxSkipped)
        } else if (lastHttpStatus != null) {
            FetchResult.HttpError(lastHttpStatus)
        } else {
            FetchResult.NetworkError
        }
    }

    private fun decodeSubscriptionBody(body: String): String {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return ""
        // Plain text already contains share links.
        if (trimmed.contains("://")) return trimmed
        // Otherwise try base64 (standard, then URL-safe).
        for (flags in listOf(Base64.DEFAULT, Base64.URL_SAFE)) {
            try {
                val decoded = String(Base64.decode(trimmed, flags), Charsets.UTF_8)
                if (decoded.contains("://")) return decoded
            } catch (_: Exception) {
            }
        }
        return trimmed
    }

    private fun parseLinks(text: String, subscriptionUrl: String): Pair<List<Profile>, Int> {
        val out = ArrayList<Profile>()
        val seen = HashSet<String>()
        var skippedUnsupported = 0
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.isEmpty() || !line.contains("://")) continue
            if (!seen.add(line)) continue
            // 3.2.13 (PattNG AngConfigManager dispatch): an aether://
            // share link parses into an Aether profile — the same parser
            // serves the subscription body, the manual add, the Add
            // subscription dialog and the URL scheme alike, so a pasted
            // aether:// link is accepted everywhere a config link is.
            if (line.substringBefore("://").lowercase() == "aether") {
                val (settings, name) = AetherFmt.parse(line) ?: continue
                out.add(
                    Profile(
                        id = Profile.idFor(line),
                        link = line,
                        name = name,
                        proto = "aether",
                        address = "",
                        port = 0,
                        core = "Aether",
                        aetherJson = AetherSettings.toJson(settings),
                        subscriptionUrl = subscriptionUrl,
                    )
                )
                continue
            }
            val parsed = XrayConfig.parse(line)
            if (parsed == null) {
                // Count only links whose scheme Lite does not speak at
                // all; malformed lines of a supported scheme stay silent.
                val scheme = line.substringBefore("://").lowercase()
                if (scheme !in setOf(
                        "vless", "vmess", "trojan", "ss",
                        "socks", "http", "hysteria2", "wg", "custom",
                        "aether", "masque", "custom-outbound"
                    )
                ) skippedUnsupported++
                continue
            }
            val remark = line.substringAfter("#", "").let {
                try {
                    java.net.URLDecoder.decode(it, "UTF-8")
                } catch (_: Exception) {
                    it
                }
            }.trim()
            val name = remark.ifEmpty {
                // 1.0.6 (PattNG P76): a custom outbound has no
                // address/port — name it after its protocol instead
                // of the meaningless ":0" fallback.
                if (parsed.proto == "custom-outbound") {
                    runCatching { JSONObject(parsed.customOutboundJson).optString("protocol") }
                        .getOrNull()?.takeIf { it.isNotEmpty() } ?: "custom"
                } else {
                    "${parsed.addr}:${parsed.port}"
                }
            }
            out.add(
                Profile(
                    id = Profile.idFor(line),
                    link = line,
                    name = name,
                    proto = parsed.proto,
                    address = parsed.addr,
                    port = parsed.port,
                    subscriptionUrl = subscriptionUrl,
                )
            )
        }
        return out to skippedUnsupported
    }

    /**
     * Add one pasted config link — or several, one per line — directly,
     * without any subscription (2.0.2, asked on-device 2026-11-15:
     * «به جز ساب کانفیگ تکی هم قبول کنه»). Lines are parsed with the
     * same parser as subscriptions; unparseable lines are skipped.
     * Returns [FetchResult.Ok] with the newly added profiles (possibly
     * empty when they were already imported), or
     * [FetchResult.SingleLinkInvalid] when nothing at all parsed.
     */
    fun addSingleLinks(text: String): FetchResult {
        // 1.0.6 (PattNG P76, CustomOutboundFmt): a pasted JSON object
        // holding ONE outbound — {"protocol": ...} with no "outbounds"
        // key — is a custom outbound, not a share link. (A string with
        // inbounds+outbounds+routing is a whole config, "custom://",
        // and goes through the normal link path below.)
        val trimmed = text.trim()
        if (trimmed.startsWith("{") && trimmed.contains("\"protocol\"") &&
            !trimmed.contains("\"outbounds\"")
        ) {
            val valid = runCatching { JSONObject(trimmed) }.isSuccess
            if (valid) {
                val link = "custom-outbound://" + Base64.encodeToString(
                    trimmed.toByteArray(Charsets.UTF_8),
                    Base64.URL_SAFE or Base64.NO_WRAP
                )
                return addSingleLinks(link)
            }
        }
        val (profiles, skipped) = parseLinks(text, "")
        if (profiles.isEmpty()) return FetchResult.SingleLinkInvalid
        synchronized(fileLock) {
            val existing = loadProfiles()
            val existingLinks = existing.map { it.link }.toHashSet()
            val fresh = profiles.filter { it.link !in existingLinks }
            fresh.forEach { unmarkDeleted(it.link) }
            saveProfiles(existing + fresh)
            return FetchResult.Ok(fresh, skipped)
        }
    }

    /**
     * Add a subscription: fetch it, merge its profiles (dedupe by link),
     * remember the URL. Returns the fetch result; on [FetchResult.Ok]
     * the profiles are already merged (the list holds the newly added
     * ones, which may be empty when everything was already imported).
     * Anything that is not an http(s) URL is treated as pasted config
     * link(s) instead (2.0.2).
     */
    fun addSubscription(url: String): FetchResult {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return FetchResult.NetworkError
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
            return addSingleLinks(trimmed)
        }
        // Network first, OUTSIDE the lock — the merge below is the
        // only part that touches files (3.1.1).
        return when (val fetched = fetchSubscription(trimmed)) {
            is FetchResult.Ok -> {
                synchronized(fileLock) {
                    val existing = loadProfiles()
                    val existingLinks = existing.map { it.link }.toHashSet()
                    val blocked = loadDeletedLinkIds()
                    val fresh = fetched.profiles.filter {
                        it.link !in existingLinks && !isDeletedLink(blocked, it.link)
                    }
                    saveProfiles(existing + fresh)
                    val subs = loadSubscriptions()
                    val info = fetched.userInfo
                    if (subs.none { it.url == trimmed }) {
                        val name = trimmed.substringAfter("://").substringBefore("/").substringBefore("?")
                        saveSubscriptions(
                            subs + Subscription(
                                url = trimmed,
                                name = name,
                                lastUpdated = System.currentTimeMillis(),
                                upload = info?.upload ?: 0,
                                download = info?.download ?: 0,
                                total = info?.total ?: 0,
                                expire = info?.expire ?: 0,
                                websiteUrl = info?.websiteUrl ?: "",
                                supportUrl = info?.supportUrl ?: "",
                                title = info?.title ?: "",
                            )
                        )
                    } else if (info != null) {
                        saveSubscriptions(subs.map {
                            if (it.url == trimmed) it.copy(
                                lastUpdated = System.currentTimeMillis(),
                                upload = info.upload ?: it.upload,
                                download = info.download ?: it.download,
                                total = info.total ?: it.total,
                                expire = info.expire ?: it.expire,
                                websiteUrl = info.websiteUrl.ifBlank { it.websiteUrl },
                                supportUrl = info.supportUrl.ifBlank { it.supportUrl },
                                // 1.0.1.2 (#76): re-adding an existing
                                // subscription kept every userinfo field
                                // except the title.
                                title = info.title.ifBlank { it.title },
                            ) else it
                        })
                    }
                    FetchResult.Ok(fresh, fetched.skippedUnsupported, info)
                }
            }
            else -> fetched
        }
    }

    /**
     * One-time migration (1.0.3): the built-in "Psiphon" group is
     * removed — delete its subscription (marker URL
     * "builtin://psiphon") and every standalone Psiphon profile
     * (proto "psiphon", whatever group it sits in), and prune chains
     * the same way [deleteSubscription] does. Safe to run on every
     * launch: a second run finds nothing to delete.
     */
    fun removeBuiltInPsiphon() {
        // The built-in group's marker URL (was BuiltInPsiphon.URL).
        val builtinUrl = "builtin://psiphon"
        synchronized(fileLock) {
            saveSubscriptions(loadSubscriptions().filter { it.url != builtinUrl })
            val remaining = loadProfiles().filter {
                it.proto != "psiphon" && it.subscriptionUrl != builtinUrl
            }
            saveProfiles(remaining)
            val alive = remaining.map { it.id }.toSet()
            val pruned = loadChains().mapNotNull { chain ->
                val members = chain.memberIds.filter { it in alive }
                if (members.size < 2) null else chain.copy(memberIds = members)
            }
            saveChains(pruned)
        }
    }

    /** Per-subscription results of a [refreshAll] run. */
    data class RefreshAllResult(
        /** Profiles newly added across all subscriptions. */
        val added: Int,
        /** The fetch result per subscription URL. */
        val perSub: Map<String, FetchResult>,
    )

    /** Re-fetch every stored subscription (that has auto-update on) and merge (dedupe by link). */
    fun refreshAll(): Int = refreshAllDetailed().added

    /** [refreshAll], also reporting each subscription's fetch result (issue #98). */
    fun refreshAllDetailed(): RefreshAllResult {
        // Fetch everything first (network, OUTSIDE the lock), then
        // merge once under the lock (3.1.1).
        val subs = loadSubscriptions()
        val fetched = subs.filter { it.autoUpdate }.map { it to fetchSubscription(it.url) }
        synchronized(fileLock) {
            var added = 0
            val existing = loadProfiles()
            val existingLinks = existing.map { it.link }.toHashSet()
            val blocked = loadDeletedLinkIds()
            val byLink = existing.associateBy { it.link }
            val merged = existing.toMutableList()
            val mergedLinks = merged.map { it.link }.toMutableSet()
            // 1.0.1.18 (M3): the subscriptions list is re-read under
            // the lock — a sub deleted while the fetches ran must not
            // have its servers merged back from the stale fetch list.
            // (The same fresh list is used for the subscriptions
            // write-back below, so a concurrent add/rename is not
            // undone either.)
            val currentSubs = loadSubscriptions()
            val currentUrls = currentSubs.map { it.url }.toSet()
            for ((sub, result) in fetched) {
                if (result !is FetchResult.Ok) continue
                if (sub.url !in currentUrls) continue
                // 1.0.1.2 (#90): REPLACE this subscription's profiles
                // instead of appending — removed/renamed servers on
                // the panel used to linger and duplicate.
                merged.removeAll { it.subscriptionUrl == sub.url }
                mergedLinks.retainAll(merged.map { it.link }.toSet())
                for (p in result.profiles) {
                    if (isDeletedLink(blocked, p.link)) continue
                    // 1.0.1.18 (H4): skip a link another subscription
                    // already contributed — same id, duplicate key crash.
                    if (p.link in mergedLinks) continue
                    if (p.link !in existingLinks) added++
                    val old = byLink[p.link]
                    merged.add(
                        if (old == null) p else p.copy(
                            lastPingMs = if (old.lastPingMs >= 0) old.lastPingMs else p.lastPingMs,
                            lastTestedAt = old.lastTestedAt,
                            name = if (old.userRenamed) old.name else p.name,
                            userRenamed = old.userRenamed,
                        )
                    )
                    mergedLinks.add(p.link)
                }
            }
            // 1.0.1.18 (M2): save whenever the content changed, not
            // only on size/add count — a pure panel rename (same links,
            // same count) never landed before. Compared by id so the
            // refresh's order churn alone does not force a write.
            val changed = merged.map { it.id to it }.toMap() !=
                existing.map { it.id to it }.toMap()
            if (changed) saveProfiles(merged)
            // Prune chains whose members vanished with removed servers.
            val alive = merged.map { it.id }.toSet()
            val pruned = loadChains().mapNotNull { chain ->
                val members = chain.memberIds.filter { it in alive }
                if (members.size < 2) null else chain.copy(memberIds = members)
            }
            saveChains(pruned)
            if (currentSubs.isNotEmpty()) {
                val infoByUrl = fetched.mapNotNull { (sub, result) ->
                    (result as? FetchResult.Ok)?.userInfo?.let { sub.url to it }
                }.toMap()
                // 1.0.1.2 (#97): only subscriptions whose fetch actually
                // succeeded get a new "last updated" stamp — failed
                // ones and auto-update-off ones kept being stamped
                // before, which hid that they had never refreshed.
                val okUrls = fetched.filter { it.second is FetchResult.Ok }.map { it.first.url }.toSet()
                saveSubscriptions(currentSubs.map { sub ->
                    if (sub.url !in okUrls) sub
                    else {
                        val info = infoByUrl[sub.url]
                        sub.copy(
                            lastUpdated = System.currentTimeMillis(),
                            upload = info?.upload ?: sub.upload,
                            download = info?.download ?: sub.download,
                            total = info?.total ?: sub.total,
                            expire = info?.expire ?: sub.expire,
                            websiteUrl = info?.websiteUrl?.ifBlank { sub.websiteUrl } ?: sub.websiteUrl,
                            supportUrl = info?.supportUrl?.ifBlank { sub.supportUrl } ?: sub.supportUrl,
                            // 1.0.1.2 (#76): the background merge copied
                            // every userinfo field except the title — a
                            // refresh silently dropped it.
                            title = info?.title?.ifBlank { sub.title } ?: sub.title,
                        )
                    }
                })
            }
            return RefreshAllResult(added, fetched.associate { it.first.url to it.second })
        }
    }
}
