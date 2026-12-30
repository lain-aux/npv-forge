package dev.auroxion.npvforge.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.auroxion.npvforge.ForgeFiles
import dev.auroxion.npvforge.codec.CodecException
import dev.auroxion.npvforge.codec.Converter
import dev.auroxion.npvforge.codec.NpvConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The whole app is one screen: put something in, get NPV Tunnel configs out.
 *
 * Motion is part of each piece as it is written, not a pass applied later: the
 * backdrop drifts, the hero shape turns, results arrive one after another as the
 * conversion lands, a card opens with the same spring its neighbours closed with,
 * and the button that copies something answers with a scale pulse rather than a
 * silent clipboard write.
 */
@Composable
fun ForgeApp(initialText: String = "") {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var input by remember { mutableStateOf(initialText) }
    var sourceName by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var parsed by remember { mutableStateOf<Converter.Parsed?>(null) }
    var openIndex by remember { mutableStateOf(-1) }

    fun convert(text: String = input, name: String? = sourceName) {
        if (text.isBlank()) {
            error = "Nothing to convert yet: paste a link, or open an .npvt file."
            return
        }
        busy = true
        error = null
        scope.launch {
            val outcome = withContext(Dispatchers.Default) {
                runCatching { Converter.parse(text, name) }
            }
            busy = false
            outcome.onSuccess {
                parsed = it
                openIndex = if (it.configs.size == 1) 0 else -1
            }.onFailure {
                parsed = null
                error = (it as? CodecException)?.message ?: it.message ?: "That could not be converted."
            }
        }
    }

    LaunchedEffect(initialText) {
        if (initialText.isNotBlank()) convert(initialText, "shared text")
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                    }.getOrNull()
                }
                busy = false
                if (text == null) {
                    error = "That file could not be read."
                } else {
                    input = text
                    sourceName = uri.lastPathSegment?.substringAfterLast('/')
                    convert(text, sourceName)
                }
            }
        }
    }

    fun toast(message: String) {
        scope.launch { snackbar.showSnackbar(message) }
    }

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            ForgeBackdrop()
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(padding)
                    .padding(horizontal = 20.dp),
            ) {
                Spacer(Modifier.height(28.dp))
                Hero()
                Spacer(Modifier.height(22.dp))

                InputCard(
                    value = input,
                    onValueChange = { input = it },
                    busy = busy,
                    onPaste = {
                        val text = ForgeFiles.paste(context)
                        if (text.isBlank()) toast("The clipboard is empty.") else {
                            input = text
                            sourceName = "clipboard"
                        }
                    },
                    onOpen = { picker.launch(arrayOf("application/octet-stream", "text/plain", "*/*")) },
                    onConvert = { convert() },
                )

                AnimatedVisibility(
                    visible = parsed == null && error == null,
                    enter = fadeIn(tween(260, delayMillis = 120)) + expandVertically(spring(dampingRatio = 0.85f, stiffness = 320f)),
                    exit = fadeOut(tween(120)) + shrinkVertically(),
                ) {
                    EmptyState()
                }

                AnimatedVisibility(
                    visible = error != null,
                    enter = fadeIn(tween(160)) + expandVertically(spring(dampingRatio = 0.8f, stiffness = 400f)),
                    exit = fadeOut(tween(120)) + shrinkVertically(),
                ) {
                    error?.let { message ->
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            shape = MaterialTheme.shapes.large,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 16.dp),
                        ) {
                            Text(
                                message,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(18.dp),
                            )
                        }
                    }
                }

                parsed?.let { result ->
                    Spacer(Modifier.height(24.dp))
                    ResultsHeader(
                        result = result,
                        onSaveNpvt = {
                            scope.launch {
                                val name = "npv-forge-" + stamp() + ".npvt"
                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        ForgeFiles.saveToDownloads(
                                            context, name, "application/octet-stream",
                                            Converter.toNpvtFile(result.configs),
                                        )
                                    }
                                }.onSuccess { toast("Saved to Downloads: $it") }
                                    .onFailure { toast(it.message ?: "Could not save the file.") }
                            }
                        },
                        onExportOpen = {
                            scope.launch {
                                val name = "npv-forge-" + stamp() + ".npvs"
                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        ForgeFiles.saveToDownloads(
                                            context, name, "application/octet-stream",
                                            Converter.toOpenExport(result.configs),
                                        )
                                    }
                                }.onSuccess { toast("Saved to Downloads: $it") }
                                    .onFailure { toast(it.message ?: "Could not save the file.") }
                            }
                        },
                        onShare = {
                            scope.launch {
                                val text = runCatching { Converter.toNpvtFile(result.configs) }.getOrNull()
                                if (text == null) {
                                    toast("This could not be written as .npvt.")
                                } else {
                                    val intent = ForgeFiles.shareIntent(
                                        context, "npv-forge-" + stamp() + ".npvt",
                                        "application/octet-stream", text,
                                    )
                                    context.startActivity(Intent.createChooser(intent, "Share .npvt"))
                                }
                            }
                        },
                    )
                    Spacer(Modifier.height(10.dp))
                    result.configs.forEachIndexed { index, config ->
                        ConfigCard(
                            index = index,
                            config = config,
                            expanded = openIndex == index,
                            onToggle = { openIndex = if (openIndex == index) -1 else index },
                            onCopy = { label, value ->
                                ForgeFiles.copy(context, label, value)
                                toast("$label copied")
                            },
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                    if (result.notes.isNotEmpty()) {
                        Text(
                            result.notes.joinToString("  ·  "),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                        )
                    }
                }

                Spacer(Modifier.height(40.dp))
            }
        }
    }
}

@Composable
private fun ForgeBackdrop() {
    val transition = rememberInfiniteTransition(label = "backdrop")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(18_000, easing = LinearEasing), RepeatMode.Reverse),
        label = "drift",
    )
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(primary.copy(alpha = 0.22f), Color.Transparent),
                        center = Offset(200f + drift * 500f, 120f + drift * 260f),
                        radius = 900f,
                    ),
                ),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(secondary.copy(alpha = 0.16f), Color.Transparent),
                        center = Offset(760f - drift * 420f, 900f - drift * 300f),
                        radius = 800f,
                    ),
                ),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(tertiary.copy(alpha = 0.10f), Color.Transparent),
                        center = Offset(120f + drift * 300f, 1500f - drift * 200f),
                        radius = 700f,
                    ),
                ),
        )
    }
}

@Composable
private fun Hero() {
    val transition = rememberInfiniteTransition(label = "hero")
    val turn by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(26_000, easing = LinearEasing)),
        label = "turn",
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(64.dp)
                    .rotate(turn)
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(
                                MaterialTheme.colorScheme.primary,
                                MaterialTheme.colorScheme.secondary,
                            ),
                        ),
                    ),
            )
            Box(
                Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)),
            )
        }
        Spacer(Modifier.width(16.dp))
        Column {
            Text(
                "NPV Forge",
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                "Configs into NPV Tunnel",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    Spacer(Modifier.height(14.dp))
    Text(
        "Open an .npvt or .npvs, paste an npvt:// link, or drop in VLESS, VMess or Trojan links. " +
            "You get back configs NPV Tunnel imports.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun InputCard(
    value: String,
    onValueChange: (String) -> Unit,
    busy: Boolean,
    onPaste: () -> Unit,
    onOpen: () -> Unit,
    onConvert: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(spring(dampingRatio = 0.85f, stiffness = 500f)),
    ) {
        Column(Modifier.padding(18.dp)) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                label = { Text("Paste a link or a config") },
                placeholder = { Text("vless://…  ·  vmess://…  ·  npvt://…  ·  NPVT1…") },
                minLines = 3,
                maxLines = 8,
                shape = MaterialTheme.shapes.large,
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onPaste) {
                    Icon(Icons.Filled.Edit, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Paste")
                }
                TextButton(onClick = onOpen) {
                    Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open file")
                }
                Spacer(Modifier.weight(1f))
                FilledTonalButton(onClick = onConvert, enabled = !busy) {
                    if (busy) {
                        LoadingIndicator(modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("Reading")
                    } else {
                        Text("Convert")
                    }
                }
            }
        }
    }
}

/**
 * What the screen says before anything has been converted: the formats it takes,
 * so the first screen is not a blank page under a text box.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyState() {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(120)
        shown = true
    }
    AnimatedVisibility(
        visible = shown,
        enter = fadeIn(tween(240)) + slideInVertically(spring(dampingRatio = 0.8f, stiffness = 300f)) { it / 6 },
    ) {
        Column(Modifier.padding(top = 22.dp)) {
            Text(
                "Reads",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(".npvt", ".npvs", "npvt://", "vless://", "vmess://", "trojan://").forEach { label ->
                    AssistChip(onClick = {}, label = { Text(label, style = MaterialTheme.typography.labelMedium) })
                }
            }
            Spacer(Modifier.height(18.dp))
            Text(
                "Writes .npvt, an NPVO1 .npvs export, npvt:// links and the V2Ray share link back out.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Everything happens on the phone. The app has no network code at all.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun ResultsHeader(
    result: Converter.Parsed,
    onSaveNpvt: () -> Unit,
    onExportOpen: () -> Unit,
    onShare: () -> Unit,
) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(result) { shown = true }
    AnimatedVisibility(
        visible = shown,
        enter = fadeIn(tween(200)) + slideInVertically(spring(dampingRatio = 0.8f, stiffness = 300f)) { -it / 4 },
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (result.configs.size == 1) "1 config" else "${result.configs.size} configs",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "from ${result.source}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onSaveNpvt) {
                    Spacer(Modifier.width(6.dp))
                    Text(".npvt")
                }
                FilledTonalButton(onClick = onExportOpen) {
                    Spacer(Modifier.width(6.dp))
                    Text(".npvs")
                }
                FilledTonalIconButton(onClick = onShare) {
                    Icon(Icons.Filled.Share, "Share")
                }
            }
        }
    }
}

@Composable
private fun ConfigCard(
    index: Int,
    config: NpvConfig,
    expanded: Boolean,
    onToggle: () -> Unit,
    onCopy: (String, String) -> Unit,
) {
    var arrived by remember(config) { mutableStateOf(false) }
    LaunchedEffect(config) {
        delay(index * 70L)
        arrived = true
    }
    val open by animateFloatAsState(if (expanded) 180f else 0f, spring(dampingRatio = 0.7f, stiffness = 380f), label = "chevron")

    AnimatedVisibility(
        visible = arrived,
        enter = fadeIn(tween(220)) +
            slideInVertically(spring(dampingRatio = 0.75f, stiffness = 320f)) { it / 3 } +
            scaleIn(initialScale = 0.94f, animationSpec = spring(dampingRatio = 0.7f, stiffness = 300f)),
    ) {
        ElevatedCard(
            onClick = onToggle,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(config.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            config.endpoint,
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            config.detail,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Icon(
                        Icons.Filled.KeyboardArrowDown,
                        contentDescription = if (expanded) "Hide" else "Show",
                        modifier = Modifier
                            .size(24.dp)
                            .graphicsLayer { rotationZ = open },
                    )
                }
                AnimatedVisibility(
                    visible = expanded,
                    enter = fadeIn(tween(180)) + expandVertically(spring(dampingRatio = 0.85f, stiffness = 420f)),
                    exit = fadeOut(tween(120)) + shrinkVertically(spring(dampingRatio = 0.9f, stiffness = 500f)),
                ) {
                    Column {
                        Spacer(Modifier.height(12.dp))
                        ActionRow(
                            onCopyNpvt = { onCopy("npvt:// link", Converter.toNpvtLink(config)) },
                            onCopyShare = Converter.toShareLink(config)?.let { link ->
                                { onCopy(if (config.kind == NpvConfig.Kind.VMESS) "vmess:// link" else "vless:// link", link) }
                            },
                            onCopyJson = { onCopy("config JSON", Converter.toPrettyJson(config)) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionRow(
    onCopyNpvt: () -> Unit,
    onCopyShare: (() -> Unit)?,
    onCopyJson: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton(onClick = onCopyNpvt) {
            Icon(Icons.Filled.Check, null, Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("npvt://")
        }
        onCopyShare?.let { action ->
            FilledTonalButton(onClick = action) {
                Icon(Icons.Filled.Check, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("share link")
            }
        }
        TextButton(onClick = onCopyJson) { Text("JSON") }
    }
}

private fun stamp(): String {
    val now = java.util.Calendar.getInstance()
    return String.format(
        "%04d%02d%02d-%02d%02d",
        now.get(java.util.Calendar.YEAR),
        now.get(java.util.Calendar.MONTH) + 1,
        now.get(java.util.Calendar.DAY_OF_MONTH),
        now.get(java.util.Calendar.HOUR_OF_DAY),
        now.get(java.util.Calendar.MINUTE),
    )
}
