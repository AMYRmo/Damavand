package com.amyrmo.damavand.lite.ui.screens.editors

import androidx.compose.runtime.Composable
import com.amyrmo.damavand.lite.R

/**
 * Trojan editor (1.0.5, PattNG's ServerTrojanActivity): password,
 * the transport section (security, SNI), the stream-security
 * section, and the finalMask section.
 */
@Composable
internal fun TrojanEditor(ctx: EditorCtx) {
    val f = ctx.f
    val setF = ctx.setF
    ManualField(
        labelRes = R.string.manual_password,
        value = f("password"),
        onValueChange = { setF("password", it) }
    )
    ManualSection(
        titleRes = R.string.manual_section_transport,
        expanded = ctx.showTransport,
        onExpandedChange = ctx.onShowTransport,
    ) {
        ManualChipRow(
            labelRes = R.string.manual_security,
            options = listOf("tls", "reality"),
            selected = f("security").ifEmpty { "tls" },
            onSelect = { setF("security", it) }
        )
        ManualField(
            labelRes = R.string.manual_sni,
            value = f("sni"),
            onValueChange = { setF("sni", it) }
        )
        // 1.0.6 (PattNG P76): TCP user timeout.
        TcpUserTimeoutField(ctx)
    }
    // 3.2.7 (PattNG stream security).
    ManualSection(
        titleRes = R.string.manual_section_security,
        expanded = ctx.showSecurity,
        onExpandedChange = ctx.onShowSecurity,
    ) {
        TlsFields(
            security = f("security").ifEmpty { "tls" },
            f = f,
            setF = setF
        )
    }
    FinalMaskFields(ctx)
}
