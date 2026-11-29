package com.amyrmo.damavand.lite.ui.screens.editors

import androidx.compose.runtime.Composable
import com.amyrmo.damavand.lite.R

/**
 * Shadowsocks editor (1.0.5, PattNG's ServerShadowsocksActivity):
 * password, encryption method, and the finalMask section.
 */
@Composable
internal fun SsEditor(ctx: EditorCtx) {
    val f = ctx.f
    val setF = ctx.setF
    ManualField(
        labelRes = R.string.manual_password,
        value = f("password"),
        onValueChange = { setF("password", it) }
    )
    ManualField(
        labelRes = R.string.manual_method,
        value = f("method").ifEmpty { "aes-256-gcm" },
        onValueChange = { setF("method", it) }
    )
    // 1.0.6 (PattNG P76): TCP user timeout (SS rides TCP here).
    TcpUserTimeoutField(ctx)
    FinalMaskFields(ctx)
}
