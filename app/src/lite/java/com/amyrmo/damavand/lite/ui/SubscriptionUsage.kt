package com.amyrmo.damavand.lite.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.amyrmo.damavand.lite.R
import com.amyrmo.damavand.lite.Subscription
import com.amyrmo.damavand.lite.ui.theme.LiteFormat

/**
 * The subscription usage/expiry math (1.0.9, ZedSecure 3.2.0 §2.1),
 * computed ONCE and shared by the provider card (Servers), the
 * manager rows (Subscriptions screen) and the home strip — the
 * three places used to compute it slightly differently.
 *
 * - `used` is null when the panel reported neither upload nor
 *   download; `fraction` is null when no total was reported.
 * - `daysLeft` is a FLOOR division and may be negative.
 * - Warning tier (sheet): fraction ≥ 0.8 OR daysLeft ≤ 3.
 * - Alert tier (home strip, stricter): expired OR exhausted OR
 *   daysLeft ≤ 3 OR fraction ≥ 0.9.
 */
data class SubscriptionUsageMath(
    val used: Long?,
    val total: Long?,
    val fraction: Float?,
    val expired: Boolean,
    val exhausted: Boolean,
    val daysLeft: Int?,
    val warning: Boolean,
    val alert: Boolean,
)

fun subscriptionUsageMath(sub: Subscription, now: Long = System.currentTimeMillis()): SubscriptionUsageMath {
    val used = sub.used
    val total = sub.total
    val fraction = if (used != null && total != null && total > 0) {
        (used.toDouble() / total).toFloat()
    } else null
    val expireAt = sub.expireAt
    val expired = expireAt != null && expireAt <= now
    val daysLeft = expireAt?.let { ((it - now) / 86_400_000L).toInt() }
    val exhausted = fraction != null && fraction >= 1f
    val warning = !expired && !exhausted &&
        (fraction != null && fraction >= 0.8f || daysLeft != null && daysLeft <= 3)
    val alert = expired || exhausted ||
        (daysLeft != null && daysLeft <= 3) || (fraction != null && fraction >= 0.9f)
    return SubscriptionUsageMath(used, total, fraction, expired, exhausted, daysLeft, warning, alert)
}

/**
 * The usage + expiry texts for a subscription, from the shared math.
 * Usage: "X of Y used" when a total is reported, "X used" when only
 * usage is reported, nothing when the panel reported neither.
 * Expiry ladder: expired / quota exhausted / today / 1 day / N days.
 * 1.0.6 (PattNG P76, Damavand-only): the panel reports usage but no
 * expiry — show ∞ instead of a blank; a sub with no usage info at
 * all keeps no expiry text, so it does not gain a lone-∞ row.
 */
@Composable
fun subscriptionUsageTexts(
    sub: Subscription,
    math: SubscriptionUsageMath = subscriptionUsageMath(sub),
): Pair<String?, String?> {
    val usageText = when {
        math.used != null && math.total != null -> stringResource(
            R.string.subs_usage,
            LiteFormat.formatVolume(math.used),
            LiteFormat.formatVolume(math.total)
        )
        math.used != null -> stringResource(
            R.string.subs_usage_unlimited,
            LiteFormat.formatVolume(math.used)
        )
        else -> null
    }
    val expiryText = when {
        math.expired -> stringResource(R.string.subs_expired)
        math.exhausted -> stringResource(R.string.subs_quota_exhausted)
        math.daysLeft == null -> if (usageText != null) "∞" else null
        math.daysLeft <= 0 -> stringResource(R.string.subs_expires_today)
        math.daysLeft == 1 -> stringResource(R.string.subs_one_day_left)
        else -> stringResource(
            R.string.subs_days_left,
            LiteFormat.toPersian(math.daysLeft.toString())
        )
    }
    return usageText to expiryText
}
