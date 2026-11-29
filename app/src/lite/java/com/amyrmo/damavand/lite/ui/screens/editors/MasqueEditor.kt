package com.amyrmo.damavand.lite.ui.screens.editors

import androidx.compose.runtime.Composable
import com.amyrmo.damavand.lite.R

/**
 * MASQUE editor (1.0.6, PattNG P76, ServerMasqueActivity): ALPN
 * (h3/h2), host/path, request headers (JSON), remote DNS, local
 * address, the WARP section (private key = link userinfo, public
 * key), the stream-security section (fingerprint + cipher suites
 * only on h2 — the fork dials h3 with Go crypto/tls), the
 * finalMask section, and the TCP timeout (h2 only).
 */
@Composable
internal fun MasqueEditor(ctx: EditorCtx) {
    val f = ctx.f
    val setF = ctx.setF
    ManualChipRow(
        labelRes = R.string.manual_alpn,
        options = listOf("h3", "h2"),
        selected = f("alpn").ifEmpty { "h3" },
        onSelect = { setF("alpn", it) }
    )
    ManualField(
        labelRes = R.string.manual_host,
        value = f("host"),
        onValueChange = { setF("host", it) }
    )
    ManualField(
        labelRes = R.string.manual_path,
        value = f("path"),
        onValueChange = { setF("path", it) }
    )
    ManualField(
        labelRes = R.string.manual_request_headers,
        value = f("headers"),
        onValueChange = { setF("headers", it) }
    )
    ManualField(
        labelRes = R.string.manual_remote_dns,
        value = f("remoteDNS"),
        onValueChange = { setF("remoteDNS", it) }
    )
    ManualField(
        labelRes = R.string.manual_local_address,
        value = f("localAddress"),
        onValueChange = { setF("localAddress", it) }
    )
    TcpUserTimeoutField(ctx)
    // WARP over MASQUE (PattNG's MasqueProtocolFields): the keys
    // are empty when the profile is a plain MASQUE tunnel.
    ManualSection(
        titleRes = R.string.manual_section_masque_warp,
        expanded = ctx.showAdvanced,
        onExpandedChange = ctx.onShowAdvanced,
    ) {
        ManualField(
            labelRes = R.string.manual_warp_private_key,
            value = f("secretKey"),
            onValueChange = { setF("secretKey", it) }
        )
        ManualField(
            labelRes = R.string.manual_warp_public_key,
            value = f("publicKey"),
            onValueChange = { setF("publicKey", it) }
        )
    }
    ManualSection(
        titleRes = R.string.manual_section_security,
        expanded = ctx.showSecurity,
        onExpandedChange = ctx.onShowSecurity,
    ) {
        TlsFields(
            security = "tls",
            f = f,
            setF = setF,
            showFingerprint = f("alpn").ifEmpty { "h3" } == "h2",
            showCipherSuites = f("alpn").ifEmpty { "h3" } == "h2",
            showAllowInsecure = false,
            showAlpn = false,
            onFetchPin = ctx.onFetchPin,
            fetchingPin = ctx.fetchingPin,
        )
    }
    FinalMaskFields(ctx)
}
