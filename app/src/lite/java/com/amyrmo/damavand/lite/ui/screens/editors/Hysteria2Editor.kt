package com.amyrmo.damavand.lite.ui.screens.editors

import androidx.compose.runtime.Composable
import com.amyrmo.damavand.lite.R

/**
 * Hysteria2 editor (1.0.5, PattNG's ServerHysteria2Activity):
 * password, SNI, insecure, salamander obfs password, the ECH &
 * pinning section, and the finalMask section.
 *
 * Not ported: bandwidth (brutalUp/Down) and port hopping — the
 * fork's QuicParamsConfig has brutalUp/Down but its Bandwidth
 * string format is unverified, and it has no quicParams.udpHop
 * field at all (port hopping would be silently dropped), so
 * neither gets a field until the fork mapping is verified.
 */
@Composable
internal fun Hysteria2Editor(ctx: EditorCtx) {
    val f = ctx.f
    val setF = ctx.setF
    ManualField(
        labelRes = R.string.manual_password,
        value = f("password"),
        onValueChange = { setF("password", it) }
    )
    ManualField(
        labelRes = R.string.manual_sni,
        value = f("sni"),
        onValueChange = { setF("sni", it) }
    )
    ManualChipRow(
        labelRes = R.string.manual_insecure,
        options = listOf("0", "1"),
        selected = f("insecure").ifEmpty { "0" },
        onSelect = { setF("insecure", it) }
    )
    // 1.0.2: salamander obfs password (PattNG Hysteria2Fmt writes
    // obfs=salamander + obfs-password when it is set).
    ManualField(
        labelRes = R.string.manual_obfs_password,
        value = f("obfsPassword"),
        onValueChange = { setF("obfsPassword", it) }
    )
    // 3.2.9 (PattNG): ECH + pinning ride on Hysteria2 too (its
    // blank security is TLS).
    ManualSection(
        titleRes = R.string.manual_section_ech,
        expanded = ctx.showEch,
        onExpandedChange = ctx.onShowEch,
    ) {
        ManualField(
            labelRes = R.string.manual_ech,
            value = f("ech"),
            onValueChange = { setF("ech", it) }
        )
        ManualField(
            labelRes = R.string.manual_ech_outbound,
            value = f("echOutbound"),
            onValueChange = { setF("echOutbound", it) }
        )
        ManualField(
            labelRes = R.string.manual_vcn,
            value = f("vcn"),
            onValueChange = { setF("vcn", it) }
        )
        ManualField(
            labelRes = R.string.manual_pcs,
            value = f("pcs"),
            onValueChange = { setF("pcs", it) }
        )
    }
    FinalMaskFields(ctx)
}
