package com.amyrmo.damavand.lite.ui.screens.editors

import androidx.compose.runtime.Composable
import com.amyrmo.damavand.lite.R

/**
 * SOCKS / HTTP editor (1.0.5, PattNG's ServerSocksActivity /
 * ServerHttpActivity): username + password, the finalMask section
 * and the TCP timeout (1.0.6, PattNG P76, fbc3b76a — the backend
 * already emitted finalMask for these protos; only the editor
 * field and the link round-trip were missing).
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
    TcpUserTimeoutField(ctx)
    FinalMaskFields(ctx)
}
