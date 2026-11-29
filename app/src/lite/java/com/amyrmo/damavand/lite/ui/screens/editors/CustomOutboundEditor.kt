package com.amyrmo.damavand.lite.ui.screens.editors

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.amyrmo.damavand.lite.R
import com.amyrmo.damavand.lite.ui.theme.LiteColors
import com.amyrmo.damavand.lite.ui.theme.Vazirmatn

/**
 * Custom Outbound editor (1.0.6, PattNG P76,
 * ServerCustomConfigActivity for CUSTOM_OUTBOUND): one outbound
 * JSON object, typed or pasted by hand — no import control here,
 * like PattNG (the import entry point is the paste/import flow,
 * which routes a "protocol"-bearing JSON to this proto). The JSON
 * is stored as-written; the tag is forced to "proxy" at build.
 */
@Composable
internal fun CustomOutboundEditor(ctx: EditorCtx) {
    ManualField(
        labelRes = R.string.manual_outbound_json,
        value = ctx.f("outboundJson"),
        onValueChange = { ctx.setF("outboundJson", it) },
        singleLine = false,
        minLines = 6
    )
    Text(
        text = stringResource(R.string.manual_outbound_json_hint),
        fontSize = 12.sp,
        color = LiteColors.textSecondary,
        fontFamily = Vazirmatn,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}
