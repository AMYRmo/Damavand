package com.amyrmo.damavand.lite.ui.screens.editors

import androidx.compose.runtime.Composable
import com.amyrmo.damavand.lite.R

/**
 * SOCKS / HTTP editor (1.0.5, PattNG's ServerSocksActivity /
 * ServerHttpActivity): username + password only — no network or
 * security sections, like PattNG (only dialMode/targetStrategy,
 * which Damavand's config does not carry, are missing).
 */
@Composable
internal fun SocksHttpEditor(ctx: EditorCtx) {
    val f = ctx.f
    val setF = ctx.setF
    ManualField(
        labelRes = R.string.manual_username,
        value = f("username"),
        onValueChange = { setF("username", it) }
    )
    ManualField(
        labelRes = R.string.manual_password,
        value = f("password"),
        onValueChange = { setF("password", it) }
    )
}
