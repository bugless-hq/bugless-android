package com.zerobugs

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay


@Composable
internal fun ReportSelector(
    hostName: String,
    enabled: Boolean,
    darkAppearance: Boolean,
    triggerPreference: TriggerPreference?,
    onSelect: (ReportType) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp)
    ) {
        Text(
            stringResource(R.string.zerobugs_choose_type, hostName),
            Modifier.semantics { heading() },
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (type in ReportType.entries) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 58.dp).clip(CircleShape)
                        .background(if (darkAppearance) Color(0xFF444444) else Color(0xFFE4E4E4))
                        .clickable(enabled = enabled, role = Role.Button) { onSelect(type) }
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        stringResource(type.title), Modifier.weight(1f),
                        fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface
                    )
                    val tint = when (type) {
                        ReportType.BUG -> Color(0xFFFF9500)
                        ReportType.SUGGESTION -> Color(0xFF34C759)
                        ReportType.QUESTION -> colors.primary
                    }
                    Icon(painterResource(type.icon), null, Modifier.padding(start = 8.dp).size(24.dp), tint)
                }
            }
        }
        if (triggerPreference != null) {
            ReportTriggerRow(triggerPreference, enabled)
        }
    }
}

@Composable
private fun ReportTriggerRow(preference: TriggerPreference, enabled: Boolean) {
    val colors = MaterialTheme.colorScheme
    var checked by remember(preference) { mutableStateOf(preference.enabled) }
    val label = when (preference.mode) {
        ReportTrigger.SHAKE -> R.string.zerobugs_trigger_shake
        ReportTrigger.SCREENSHOT -> R.string.zerobugs_trigger_screenshot
        ReportTrigger.MANUAL -> return
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Divider(color = colors.outlineVariant)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(value = checked, enabled = enabled, role = Role.Switch) {
                    preference.setEnabled(it)
                    checked = it
                },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(label), fontSize = 17.sp, color = colors.onSurface)
                Text(stringResource(R.string.zerobugs_trigger_off), fontSize = 13.sp, color = colors.onSurfaceVariant)
            }
            Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ReportForm(
    type: ReportType,
    email: String,
    onEmail: (String) -> Unit,
    description: String,
    onDescription: (String) -> Unit,
    screenshot: Bitmap?,
    onAttachment: () -> Unit,
    busy: Boolean,
    submitting: Boolean,
    canSend: Boolean,
    onClose: () -> Unit,
    onSend: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val descriptionFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var requestedInitialFocus by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!requestedInitialFocus) {
            delay(500)
            requestedInitialFocus = true
            descriptionFocus.requestFocus()
            keyboard?.show()
        }
    }
    Column(
        Modifier.fillMaxWidth().fillMaxHeight()
            .windowInsetsPadding(
                WindowInsets.navigationBars.union(WindowInsets.displayCutout)
                    .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
            )
            .imePadding()
    ) {
        ReportToolbar(type, busy, submitting, canSend, onClose, onSend)
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                ReportField(
                    label = stringResource(R.string.zerobugs_email),
                    placeholder = stringResource(R.string.zerobugs_email_hint),
                    value = email,
                    onChange = onEmail,
                    enabled = !busy,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Next)
                )
                Divider(Modifier.padding(top = 3.dp), color = colors.outlineVariant)
            }
            ReportField(
                label = stringResource(R.string.zerobugs_description),
                placeholder = stringResource(type.placeholder),
                value = description,
                onChange = onDescription,
                enabled = !busy,
                singleLine = false,
                keyboardOptions = KeyboardOptions.Default,
                modifier = Modifier.focusRequester(descriptionFocus).heightIn(min = 60.dp)
            )
            Column {
                if (screenshot != null) {
                    val previewHeight = (200f * screenshot.height / screenshot.width).coerceAtMost(450f)
                    Image(
                        screenshot.asImageBitmap(),
                        stringResource(R.string.zerobugs_screenshot),
                        Modifier.size(width = 200.dp, height = previewHeight.dp).clip(RoundedCornerShape(8.dp))
                    )
                }
                TextButton(onClick = onAttachment, enabled = !busy) {
                    Text(stringResource(
                        if (screenshot == null) R.string.zerobugs_add_screenshot else R.string.zerobugs_remove_screenshot
                    ))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReportToolbar(
    type: ReportType,
    busy: Boolean,
    submitting: Boolean,
    canSend: Boolean,
    onClose: () -> Unit,
    onSend: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    CenterAlignedTopAppBar(
        modifier = Modifier.padding(horizontal = 12.dp),
        // The report sheet and form already apply the system insets.
        windowInsets = WindowInsets(0, 0, 0, 0),
        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = Color.Transparent),
        title = {
            Text(
                stringResource(type.title),
                Modifier.semantics { heading() },
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        navigationIcon = {
            Box(Modifier.width(72.dp), contentAlignment = Alignment.CenterStart) {
                FilledTonalIconButton(
                    onClick = onClose,
                    modifier = Modifier.size(48.dp),
                    enabled = !busy,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = colors.surfaceVariant,
                        contentColor = colors.onSurface
                    )
                ) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.zerobugs_close))
                }
            }
        },
        actions = {
            if (submitting) {
                val sending = stringResource(R.string.zerobugs_sending)
                Box(
                    Modifier.width(72.dp).heightIn(min = 48.dp).semantics {
                        contentDescription = sending
                        liveRegion = LiveRegionMode.Polite
                    },
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                }
            } else {
                Button(
                    onClick = onSend,
                    modifier = Modifier.width(72.dp).heightIn(min = 48.dp),
                    enabled = canSend,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    colors = ButtonDefaults.buttonColors(contentColor = Color.White)
                ) {
                    Text(stringResource(R.string.zerobugs_send), fontSize = 16.sp)
                }
            }
        }
    )
}

@Composable
private fun ReportField(
    label: String,
    placeholder: String,
    value: String,
    onChange: (String) -> Unit,
    enabled: Boolean,
    singleLine: Boolean,
    keyboardOptions: KeyboardOptions,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, fontSize = 15.sp, color = colors.onSurfaceVariant)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            modifier = modifier.fillMaxWidth().semantics { contentDescription = label },
            enabled = enabled,
            singleLine = singleLine,
            keyboardOptions = keyboardOptions,
            cursorBrush = SolidColor(colors.primary),
            textStyle = TextStyle(color = colors.onSurface, fontSize = 17.sp, lineHeight = 22.sp),
            decorationBox = { field ->
                Box {
                    if (value.isEmpty()) {
                        Text(
                            placeholder, fontSize = 17.sp, lineHeight = 22.sp,
                            color = colors.onSurfaceVariant.copy(alpha = 0.72f)
                        )
                    }
                    field()
                }
            }
        )
    }
}

@Composable
internal fun ReportSuccess(onClose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Canvas(Modifier.size(76.dp)) {
            drawCircle(colors.primary)
            val stroke = size.width * 0.065f
            val elbow = Offset(size.width * 0.43f, size.height * 0.63f)
            drawLine(Color.White, Offset(size.width * 0.29f, size.height * 0.49f), elbow, stroke, StrokeCap.Round)
            drawLine(Color.White, elbow, Offset(size.width * 0.71f, size.height * 0.35f), stroke, StrokeCap.Round)
        }
        Text(
            stringResource(R.string.zerobugs_success),
            Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite },
            fontSize = 22.sp, fontWeight = FontWeight.Bold, color = colors.onSurface,
            textAlign = TextAlign.Center
        )
        Text(
            stringResource(R.string.zerobugs_success_note),
            fontSize = 17.sp, color = colors.onSurfaceVariant, textAlign = TextAlign.Center
        )
        Button(
            onClick = onClose,
            modifier = Modifier.padding(top = 8.dp).widthIn(min = 128.dp).heightIn(min = 48.dp),
            colors = ButtonDefaults.buttonColors(contentColor = Color.White)
        ) {
            Text(stringResource(R.string.zerobugs_understood), fontSize = 16.sp)
        }
    }
}

@Composable
internal fun ReportFailure(message: String, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = {
            Text(stringResource(R.string.zerobugs_error), Modifier.semantics { heading() })
        },
        text = {
            Text(message, Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()))
        },
        confirmButton = {
            TextButton(onClick = onClose) {
                Text(stringResource(R.string.zerobugs_ok))
            }
        },
        properties = DialogProperties(dismissOnClickOutside = false)
    )
}
