package com.amyrmo.damavand.lite

import kotlinx.serialization.Serializable

/**
 * A subscription (3.1.0, PattNG; rewritten 1.0.9 from ZedSecure
 * 3.2.0): a URL with its own name, last refresh time and auto-update
 * flag. Profiles remember which subscription they came from via
 * [Profile.subscriptionUrl] — the URL stays the profile linkage key
 * (so no other file has to change); [id] is the subscription's own
 * stable identity for rename / URL-edit / reorder / UI state.
 * `url == ""` (or a `group://<id>` URL) is a manual group, not a
 * subscription — the same convention as ZedSecure.
 */
@Serializable
data class Subscription(
    /** Stable identity (UUID); "" on files written before 1.0.9 —
     * [ProfileRepository.loadSubscriptions] assigns one on load. */
    val id: String = "",
    val url: String,
    val name: String = "",
    val lastUpdated: Long = 0,
    val autoUpdate: Boolean = true,
    /** Servers added by the last successful update (ZedSecure
     * `serverCount`); 0 = not yet updated. */
    val serverCount: Int = 0,
    /** Per-subscription User-Agent override (ZedSecure): null/blank
     * = the default UA. One of the [SubscriptionUserAgents] values
     * or a custom string. */
    val userAgent: String? = null,
    // 1.0.9 (ZedSecure): usage from the `subscription-userinfo`
    // response header — null = "the panel did not report it", which
    // is different from 0. [used] is derived, never stored.
    val upload: Long? = null,
    val download: Long? = null,
    val total: Long? = null,
    /** Expiry, epoch MILLISECONDS (ZedSecure `expireAt`); null =
     * not reported. */
    val expireAt: Long? = null,
    /** Per-subscription update interval from the
     * `profile-update-interval` header, hours, clamped ≤ 168;
     * null = use the global interval. */
    val updateIntervalHours: Int? = null,
    /** Per-subscription link rewrite, applied to every imported
     * link on every update (ZedSecure `SubscriptionPreset`). */
    val preset: SubscriptionPreset = SubscriptionPreset(),
    // 3.2.1: provider links from their own response headers
    // (`profile-web-page-url` / `support-url`); "" = not reported.
    val websiteUrl: String = "",
    val supportUrl: String = "",
    // 3.2.27 (ZedSecure Subscription.title): the panel's
    // `profile-title` response header, base64-decoded; the card
    // shows title ?: name. "" = not reported.
    val title: String = "",
    /**
     * LEGACY (pre-1.0.9): expiry in epoch SECONDS, the old `expire`
     * field. Files written before 1.0.9 decode it here and
     * [ProfileRepository.loadSubscriptions] converts it once into
     * [expireAt] (× 1000) and clears it. Never set on new objects.
     */
    val expire: Long = 0,
) {
    val displayName: String
        get() = name.ifBlank {
            url.substringAfter("://").substringBefore("/").substringBefore("?")
                .ifBlank { url }
        }
    /** Bytes used in total (upload + download), per the panel —
     * null when the panel reported neither. */
    val used: Long?
        get() = if (upload == null && download == null) null
        else (upload ?: 0L) + (download ?: 0L)
    /** A manual group, not a fetchable subscription. */
    val isGroup: Boolean get() = url.isBlank() || url.startsWith("group://")
}

/**
 * The User-Agent values a subscription may carry (1.0.9, ZedSecure
 * `ConfigRepository` UAs): the default is Damavand's own UA; the
 * v2rayNG one is what many providers require before they send their
 * JSON custom configs (see `subs_ua_hint`); sing-box is the SFA UA
 * used as the last retry. [Subscription.resolveUserAgent] maps a
 * stored value (null/blank = default) to the header string.
 */
object SubscriptionUserAgents {
    const val DEFAULT = "DamavandLite/2.0.2"
    const val V2RAYNG = "v2rayNG/2.0.2"
    const val ZEDSECURE = "ZedSecure/3.2.0"
    const val SING_BOX = "SFA/1.14.4 (sing-box 1.14.4)"

    fun resolve(stored: String?): String = when (val v = stored?.trim().orEmpty()) {
        "" -> DEFAULT
        else -> v
    }

    /** The UA retry chain (ZedSecure `updateSubscription`): the
     * primary first, then the others, skipping duplicates. */
    fun retryChain(primary: String): List<String> =
        listOf(primary, V2RAYNG, DEFAULT, SING_BOX).distinct()
}

/**
 * Parsed subscription response headers (1.0.9, ZedSecure
 * `SubscriptionHeaders.parse`): `subscription-userinfo` for the
 * numbers, `profile-title` for the title,
 * `profile-update-interval` for the interval, `support-url` /
 * `profile-web-page-url` for the provider links. All fields null
 * when the panel did not send them — a partial header must not
 * zero the stored figures (1.0.1.2 #89).
 */
data class SubUserInfo(
    val upload: Long? = null,
    val download: Long? = null,
    val total: Long? = null,
    /** Expiry, epoch MILLISECONDS. */
    val expireAt: Long? = null,
    val updateIntervalHours: Int? = null,
    val websiteUrl: String = "",
    val supportUrl: String = "",
    val title: String = "",
) {
    val isEmpty: Boolean
        get() = upload == null && download == null && total == null &&
            expireAt == null && updateIntervalHours == null &&
            websiteUrl.isBlank() && supportUrl.isBlank() && title.isBlank()
}

/**
 * One custom routing rule (3.1.0, PattNG): [pattern] is a domain
 * (example.com, *.example.com, geosite:…), an IP or a CIDR
 * (1.2.3.4, 10.0.0.0/8, geoip:…); [action] is one of
 * "proxy" / "direct" / "block".
 */
@Serializable
data class RoutingRule(
    val id: String,
    val name: String,
    val pattern: String,
    val action: String,
    val enabled: Boolean = true,
    // 1.0.6 (PattNG P76, ruleset import): a rule imported from a
    // ruleset with locked=true. Locked rules survive re-imports
    // (an import never deletes or overwrites them) and the UI
    // hides their delete button. Default false, so stored rules
    // without the key load unchanged.
    val locked: Boolean = false,
)

@Serializable
data class RoutingConfig(
    val mode: String = "bypass_lan", // global | bypass_lan | custom
    val rules: List<RoutingRule> = emptyList(),
)

@Serializable
data class PerAppConfig(
    val mode: String = "bypass", // bypass | allow_only
    val packages: Set<String> = emptySet(),
)
