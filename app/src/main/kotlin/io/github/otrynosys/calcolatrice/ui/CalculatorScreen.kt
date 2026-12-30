package io.github.otrynosys.calcolatrice.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.otrynosys.calcolatrice.kernel.AngleUnit
import io.github.otrynosys.calcolatrice.kernel.EvaluationStep
import io.github.otrynosys.calcolatrice.kernel.Exactness
import io.github.otrynosys.calcolatrice.kernel.StepCategory
import io.github.otrynosys.calcolatrice.kernel.TraceLevel
import io.github.otrynosys.calcolatrice.number.DisplayMode

private data class KeySpec(
    val label: String,
    val contentDescription: String = label,
    val weight: Float = 1f,
    val primary: Boolean = false,
    val tonal: Boolean = false,
    val onClick: () -> Unit,
)

@Composable
fun CalculatorScreen(
    state: CalculatorUiState,
    onAppend: (String) -> Unit,
    onReplaceExpression: (String) -> Unit,
    onPaste: () -> Unit,
    onCopyExpression: () -> Unit,
    onCopyResult: () -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onEvaluate: () -> Unit,
    onToggleDisplayMode: () -> Unit,
    onTogglePrecisionMode: () -> Unit = {},
    onToggleAngleUnit: () -> Unit = {},
    onInsertAns: () -> Unit = {},
    onMemoryClear: () -> Unit = {},
    onMemoryRecall: () -> Unit = {},
    onMemoryAdd: () -> Unit = {},
    onMemorySubtract: () -> Unit = {},
    onRestoreHistory: (CalculationHistoryEntry) -> Unit = {},
    onClearHistory: () -> Unit = {},
    onToggleProcedurePanel: () -> Unit = {},
    onCloseProcedurePanel: () -> Unit = {},
    onSelectTraceLevel: (TraceLevel) -> Unit = {},
    onCopyProcedure: () -> Unit = {},
) {
    var isSecondary by rememberSaveable { mutableStateOf(false) }
    var isHyperbolic by rememberSaveable { mutableStateOf(false) }
    var showHistory by rememberSaveable { mutableStateOf(false) }

    val modeLabel = when (state.displayMode) {
        DisplayMode.DEC -> "DEC"
        DisplayMode.FRAZ -> "FRAZ"
    }
    val angleLabel = when (state.angleUnit) {
        AngleUnit.RADIANS -> "RAD"
        AngleUnit.DEGREES -> "DEG"
    }

    val trigRow = when {
        isHyperbolic && isSecondary -> listOf(
            KeySpec("asinh", "Seno iperbolico inverso", tonal = true, onClick = { onAppend("asinh(") }),
            KeySpec("acosh", "Coseno iperbolico inverso", tonal = true, onClick = { onAppend("acosh(") }),
            KeySpec("atanh", "Tangente iperbolica inversa", tonal = true, onClick = { onAppend("atanh(") }),
            KeySpec("exp", "Esponenziale e elevato a", tonal = true, onClick = { onAppend("exp(") }),
            KeySpec("cbrt", "Radice cubica", tonal = true, onClick = { onAppend("cbrt(") }),
        )
        isHyperbolic -> listOf(
            KeySpec("sinh", "Seno iperbolico", tonal = true, onClick = { onAppend("sinh(") }),
            KeySpec("cosh", "Coseno iperbolico", tonal = true, onClick = { onAppend("cosh(") }),
            KeySpec("tanh", "Tangente iperbolica", tonal = true, onClick = { onAppend("tanh(") }),
            KeySpec("log2", "Logaritmo in base 2", tonal = true, onClick = { onAppend("log2(") }),
            KeySpec("φ", "Sezione aurea phi", tonal = true, onClick = { onAppend("phi") }),
        )
        isSecondary -> listOf(
            KeySpec("asin", "Arcoseno", tonal = true, onClick = { onAppend("asin(") }),
            KeySpec("acos", "Arcocoseno", tonal = true, onClick = { onAppend("acos(") }),
            KeySpec("atan", "Arcotangente", tonal = true, onClick = { onAppend("atan(") }),
            KeySpec("exp", "Esponenziale e elevato a", tonal = true, onClick = { onAppend("exp(") }),
            KeySpec("cbrt", "Radice cubica", tonal = true, onClick = { onAppend("cbrt(") }),
        )
        else -> listOf(
            KeySpec("sin", "Seno", tonal = true, onClick = { onAppend("sin(") }),
            KeySpec("cos", "Coseno", tonal = true, onClick = { onAppend("cos(") }),
            KeySpec("tan", "Tangente", tonal = true, onClick = { onAppend("tan(") }),
            KeySpec("ln", "Logaritmo naturale", tonal = true, onClick = { onAppend("ln(") }),
            KeySpec("log", "Logaritmo in base 10", tonal = true, onClick = { onAppend("log(") }),
        )
    }

    val auxRow = when {
        isHyperbolic -> listOf(
            KeySpec("nCr", "Combinazioni n su k", tonal = true, onClick = { onAppend("nCr(") }),
            KeySpec("nPr", "Disposizioni n su k", tonal = true, onClick = { onAppend("nPr(") }),
            KeySpec(",", "Virgola separatore argomenti", tonal = true, onClick = { onAppend(",") }),
            KeySpec("Ans", "Inserisci risultato precedente", tonal = true, onClick = onInsertAns),
            KeySpec("HYP", "Disattiva funzioni iperboliche", primary = true, tonal = false, onClick = { isHyperbolic = false }),
        )
        isSecondary -> listOf(
            KeySpec("log2", "Logaritmo in base 2", tonal = true, onClick = { onAppend("log2(") }),
            KeySpec("φ", "Sezione aurea phi", tonal = true, onClick = { onAppend("phi") }),
            KeySpec("nCr", "Combinazioni n su k", tonal = true, onClick = { onAppend("nCr(") }),
            KeySpec("nPr", "Disposizioni n su k", tonal = true, onClick = { onAppend("nPr(") }),
            KeySpec(",", "Virgola separatore argomenti", tonal = true, onClick = { onAppend(",") }),
        )
        else -> listOf(
            KeySpec("√", "Radice quadrata", tonal = true, onClick = { onAppend("√(") }),
            KeySpec("π", "Pi greco", tonal = true, onClick = { onAppend("π") }),
            KeySpec("e", "Costante di Eulero e", tonal = true, onClick = { onAppend("e") }),
            KeySpec("Ans", "Inserisci risultato precedente", tonal = true, onClick = onInsertAns),
            KeySpec("HYP", "Attiva funzioni iperboliche e combinatoria", primary = false, tonal = true, onClick = { isHyperbolic = true }),
        )
    }

    val rows = listOf(
        listOf(
            KeySpec(
                label = "2nd",
                contentDescription = if (isSecondary) "Disattiva funzioni secondarie" else "Attiva funzioni secondarie",
                primary = isSecondary,
                tonal = !isSecondary,
                onClick = { isSecondary = !isSecondary },
            ),
            KeySpec("MC", "Cancella memoria M", tonal = true, onClick = onMemoryClear),
            KeySpec("MR", "Richiama memoria M", tonal = true, onClick = onMemoryRecall),
            KeySpec("M+", "Aggiungi risultato alla memoria M", tonal = true, onClick = onMemoryAdd),
            KeySpec("M-", "Sottrai risultato dalla memoria M", tonal = true, onClick = onMemorySubtract),
        ),
        trigRow,
        auxRow,
        listOf(
            KeySpec("C", "Pulisci tutto", tonal = true, onClick = onClear),
            KeySpec("Canc", "Cancella ultimo carattere", tonal = true, onClick = onBackspace),
            KeySpec("(", "Parentesi aperta", tonal = true, onClick = { onAppend("(") }),
            KeySpec(")", "Parentesi chiusa", tonal = true, onClick = { onAppend(")") }),
            KeySpec("abs", "Valore assoluto", tonal = true, onClick = { onAppend("abs(") }),
        ),
        listOf(
            KeySpec("7", onClick = { onAppend("7") }),
            KeySpec("8", onClick = { onAppend("8") }),
            KeySpec("9", onClick = { onAppend("9") }),
            KeySpec("/", "Divisione", tonal = true, onClick = { onAppend("/") }),
            KeySpec("mod", "Resto euclideo modulo", tonal = true, onClick = { onAppend(" mod ") }),
        ),
        listOf(
            KeySpec("4", onClick = { onAppend("4") }),
            KeySpec("5", onClick = { onAppend("5") }),
            KeySpec("6", onClick = { onAppend("6") }),
            KeySpec("×", "Moltiplicazione", tonal = true, onClick = { onAppend("×") }),
            KeySpec("^", "Elevamento a potenza", tonal = true, onClick = { onAppend("^") }),
        ),
        listOf(
            KeySpec("1", onClick = { onAppend("1") }),
            KeySpec("2", onClick = { onAppend("2") }),
            KeySpec("3", onClick = { onAppend("3") }),
            KeySpec("-", "Sottrazione o meno", tonal = true, onClick = { onAppend("-") }),
            KeySpec("!", "Fattoriale", tonal = true, onClick = { onAppend("!") }),
        ),
        listOf(
            KeySpec("0", onClick = { onAppend("0") }),
            KeySpec(".", "Punto decimale", onClick = { onAppend(".") }),
            KeySpec("+", "Addizione", tonal = true, onClick = { onAppend("+") }),
            KeySpec(
                label = "Proced.",
                contentDescription = if (state.isProcedureVisible) "Chiudi procedimento matematico" else "Mostra procedimento matematico",
                primary = state.isProcedureVisible,
                tonal = !state.isProcedureVisible,
                onClick = {
                    showHistory = false
                    onToggleProcedurePanel()
                },
            ),
            KeySpec("=", "Calcola risultato", primary = true, onClick = onEvaluate),
        ),
    )

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        color = MaterialTheme.colorScheme.background,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
        ) {
            val isLandscape = maxWidth > maxHeight
            if (state.isProcedureVisible) {
                // Modalità lettura a tutto schermo: il tastierino viene nascosto completamente
                // sia in portrait sia in landscape, lasciando spazio massimo al procedimento.
                ProcedureReadingScreen(
                    state = state,
                    modeLabel = modeLabel,
                    angleLabel = angleLabel,
                    isLandscape = isLandscape,
                    onSelectTraceLevel = onSelectTraceLevel,
                    onClose = onCloseProcedurePanel,
                    onCopyProcedure = onCopyProcedure,
                    onPaste = onPaste,
                    onCopyExpression = onCopyExpression,
                    onCopyResult = onCopyResult,
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (isLandscape) {
                Row(modifier = Modifier.fillMaxSize()) {
                    CalculatorDisplay(
                        state = state,
                        modeLabel = modeLabel,
                        angleLabel = angleLabel,
                        showHistory = showHistory,
                        onToggleDisplayMode = onToggleDisplayMode,
                        onToggleAngleUnit = onToggleAngleUnit,
                        onToggleHistory = { showHistory = !showHistory },
                        onRestoreHistory = { entry ->
                            onRestoreHistory(entry)
                            showHistory = false
                        },
                        onClearHistory = onClearHistory,
                        onReplaceExpression = onReplaceExpression,
                        onPaste = onPaste,
                        onCopyExpression = onCopyExpression,
                        onCopyResult = onCopyResult,
                        onTogglePrecisionMode = onTogglePrecisionMode,
                        modifier = Modifier
                            .weight(0.42f)
                            .fillMaxHeight(),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    VerticalDivider()
                    Spacer(modifier = Modifier.width(8.dp))
                    CalculatorKeypad(
                        rows = rows,
                        fillHeight = true,
                        modifier = Modifier
                            .weight(0.58f)
                            .fillMaxHeight(),
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    CalculatorDisplay(
                        state = state,
                        modeLabel = modeLabel,
                        angleLabel = angleLabel,
                        showHistory = showHistory,
                        onToggleDisplayMode = onToggleDisplayMode,
                        onToggleAngleUnit = onToggleAngleUnit,
                        onToggleHistory = { showHistory = !showHistory },
                        onRestoreHistory = { entry ->
                            onRestoreHistory(entry)
                            showHistory = false
                        },
                        onClearHistory = onClearHistory,
                        onReplaceExpression = onReplaceExpression,
                        onPaste = onPaste,
                        onCopyExpression = onCopyExpression,
                        onCopyResult = onCopyResult,
                        onTogglePrecisionMode = onTogglePrecisionMode,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                    CalculatorKeypad(
                        rows = rows,
                        fillHeight = false,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun CalculatorDisplay(
    state: CalculatorUiState,
    modeLabel: String,
    angleLabel: String,
    showHistory: Boolean,
    onToggleDisplayMode: () -> Unit,
    onToggleAngleUnit: () -> Unit,
    onToggleHistory: () -> Unit,
    onRestoreHistory: (CalculationHistoryEntry) -> Unit,
    onClearHistory: () -> Unit,
    onReplaceExpression: (String) -> Unit,
    onPaste: () -> Unit,
    onCopyExpression: () -> Unit,
    onCopyResult: () -> Unit,
    onTogglePrecisionMode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val actionPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
    val expressionTextStyle = MaterialTheme.typography.headlineMedium.copy(
        color = MaterialTheme.colorScheme.onBackground,
        textAlign = TextAlign.End,
    )
    val precisionLabel = when {
        state.precisionDigits >= 1_000 -> "${state.precisionDigits / 1_000}k cifre"
        else -> "${state.precisionDigits} cifre"
    }
    val precisionSpoken = when (state.precisionDigits) {
        1_000 -> "1.000 cifre"
        5_000 -> "5.000 cifre"
        10_000 -> "10.000 cifre"
        50_000 -> "50.000 cifre"
        100_000 -> "100.000 cifre"
        else -> "${state.precisionDigits} cifre"
    }
    val memoryBadge = if (state.memory != null) " · M" else ""
    val historyLabel = if (state.history.isEmpty()) "Cron." else "Cron. (${state.history.size})"
    val resultStyle = if (state.result.length > 36) {
        MaterialTheme.typography.bodyLarge
    } else {
        MaterialTheme.typography.headlineSmall
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = onToggleDisplayMode,
                        contentPadding = actionPadding,
                        modifier = Modifier.semantics {
                            contentDescription = "Modalità formato $modeLabel, tocca per cambiare tra decimale e frazione"
                        },
                    ) {
                        Text(text = modeLabel, maxLines = 1)
                    }
                    TextButton(
                        onClick = onToggleAngleUnit,
                        contentPadding = actionPadding,
                        modifier = Modifier.semantics {
                            contentDescription = "Unità angolare $angleLabel, tocca per cambiare tra radianti e gradi"
                        },
                    ) {
                        Text(text = angleLabel, maxLines = 1)
                    }
                    if (memoryBadge.isNotEmpty()) {
                        Text(
                            text = memoryBadge,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            modifier = Modifier.semantics {
                                contentDescription = "Memoria M attiva"
                            },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    TextButton(
                        onClick = onTogglePrecisionMode,
                        contentPadding = actionPadding,
                        modifier = Modifier.semantics {
                            contentDescription = "Precisione $precisionSpoken, tocca per cambiare preset fino a 100.000 cifre"
                        },
                    ) {
                        Text(text = precisionLabel, maxLines = 1)
                    }
                    TextButton(
                        onClick = onToggleHistory,
                        contentPadding = actionPadding,
                        modifier = Modifier.semantics {
                            contentDescription = if (showHistory) "Chiudi cronologia calcoli" else "Apri cronologia calcoli"
                        },
                    ) {
                        Text(text = historyLabel, maxLines = 1)
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(
                    onClick = onPaste,
                    contentPadding = actionPadding,
                    modifier = Modifier.semantics {
                        contentDescription = "Incolla espressione dagli appunti"
                    },
                ) {
                    Text(text = "Incolla", maxLines = 1)
                }
                TextButton(
                    onClick = onCopyExpression,
                    enabled = state.expression.isNotEmpty(),
                    contentPadding = actionPadding,
                    modifier = Modifier.semantics {
                        contentDescription = "Copia espressione negli appunti"
                    },
                ) {
                    Text(text = "Copia espr.", maxLines = 1)
                }
                TextButton(
                    onClick = onCopyResult,
                    enabled = state.result.isNotEmpty(),
                    contentPadding = actionPadding,
                    modifier = Modifier.semantics {
                        contentDescription = "Copia risultato negli appunti"
                    },
                ) {
                    Text(text = "Copia ris.", maxLines = 1)
                }
            }
        }

        if (showHistory) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Cronologia",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (state.history.isNotEmpty()) {
                        TextButton(onClick = onClearHistory, contentPadding = actionPadding) {
                            Text(text = "Svuota", maxLines = 1)
                        }
                    }
                }
                if (state.history.isEmpty()) {
                    Text(
                        text = "Nessun calcolo nella cronologia.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                } else {
                    for (entry in state.history) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onRestoreHistory(entry) }
                                .padding(vertical = 6.dp),
                        ) {
                            Text(
                                text = entry.expression,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.End,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = "= ${entry.result}",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                textAlign = TextAlign.End,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.Bottom,
            ) {
                // BasicTextField supporta il normale menu contestuale Android (Incolla, Copia, Seleziona)
                // e consente di modificare direttamente espressioni anche lunghe.
                BasicTextField(
                    value = normalizeDisplayExpression(state.expression),
                    onValueChange = onReplaceExpression,
                    textStyle = expressionTextStyle,
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics {
                            contentDescription = if (state.expression.isEmpty()) {
                                "Campo espressione vuoto"
                            } else {
                                "Espressione: ${state.expression}"
                            }
                        },
                    decorationBox = { innerTextField ->
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.CenterEnd,
                        ) {
                            if (state.expression.isEmpty()) {
                                Text(
                                    text = "0",
                                    style = expressionTextStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            innerTextField()
                        }
                    },
                )
                Spacer(modifier = Modifier.height(6.dp))
                when {
                    state.isCalculating -> Text(
                        text = "Calcolo in corso…",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    state.errorMessage != null -> Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.End,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    state.result.isNotEmpty() -> SelectionContainer {
                        Text(
                            text = state.result,
                            style = resultStyle,
                            color = MaterialTheme.colorScheme.primary,
                            textAlign = TextAlign.End,
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics {
                                    liveRegion = LiveRegionMode.Polite
                                    contentDescription = "Risultato: ${state.result}"
                                },
                        )
                    }
                }
                if (state.statusMessage != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = state.statusMessage,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        }
    }
}

@Composable
private fun ProcedureReadingScreen(
    state: CalculatorUiState,
    modeLabel: String,
    angleLabel: String,
    isLandscape: Boolean,
    onSelectTraceLevel: (TraceLevel) -> Unit,
    onClose: () -> Unit,
    onCopyProcedure: () -> Unit,
    onPaste: () -> Unit,
    onCopyExpression: () -> Unit,
    onCopyResult: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val trace = state.procedureTrace
    val actionPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
    val exprText = normalizeDisplayExpression(trace?.expression ?: state.expression)

    Column(modifier = modifier) {
        // Barra superiore: titolo + stato + pulsante "Proced." per uscire dalla modalità lettura.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Procedimento",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                )
                Text(
                    text = "$modeLabel · $angleLabel",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Button(
                onClick = onClose,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(text = "Proced.", maxLines = 1)
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Riepilogo espressione e risultato (compatto in landscape per lasciare più altezza ai passaggi).
        SelectionContainer {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = exprText,
                    style = if (isLandscape) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (isLandscape) 2 else 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
                when {
                    state.errorMessage != null -> Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    state.result.isNotEmpty() -> Text(
                        text = "= ${state.result}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Selettore dei 3 livelli: Essenziale | Completo | Tecnico (senza ricalcolo).
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val levels = listOf(
                TraceLevel.ESSENTIAL to "Essenziale",
                TraceLevel.COMPLETE to "Completo",
                TraceLevel.TECHNICAL to "Tecnico",
            )
            for ((level, label) in levels) {
                val selected = state.traceLevel == level
                if (selected) {
                    Button(
                        onClick = { onSelectTraceLevel(level) },
                        modifier = Modifier.weight(1f),
                        contentPadding = actionPadding,
                    ) {
                        Text(text = label, maxLines = 1)
                    }
                } else {
                    FilledTonalButton(
                        onClick = { onSelectTraceLevel(level) },
                        modifier = Modifier.weight(1f),
                        contentPadding = actionPadding,
                    ) {
                        Text(text = label, maxLines = 1)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Barra comandi appunti (scorrimento orizzontale per evitare tagli su schermi stretti).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalButton(
                onClick = onCopyProcedure,
                enabled = trace != null && !state.isTracingProcedure,
                contentPadding = actionPadding,
            ) {
                Text(text = "Copia procedimento", maxLines = 1)
            }
            TextButton(
                onClick = onPaste,
                contentPadding = actionPadding,
            ) {
                Text(text = "Incolla", maxLines = 1)
            }
            TextButton(
                onClick = onCopyExpression,
                enabled = state.expression.isNotEmpty(),
                contentPadding = actionPadding,
            ) {
                Text(text = "Copia espressione", maxLines = 1)
            }
            TextButton(
                onClick = onCopyResult,
                enabled = state.result.isNotEmpty(),
                contentPadding = actionPadding,
            ) {
                Text(text = "Copia risultato", maxLines = 1)
            }
        }

        if (state.statusMessage != null) {
            Text(
                text = state.statusMessage,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 2.dp),
            )
        }

        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))

        // Area scorrevole verticalmente dedicata ai passaggi.
        SelectionContainer(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
            ) {
                when {
                    state.isTracingProcedure -> Text(
                        text = "Elaborazione procedimento…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )

                    trace == null || trace.steps.isEmpty() -> Text(
                        text = "Nessun passaggio intermedio disponibile.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )

                    else -> {
                        if (trace.truncated) {
                            Text(
                                text = "Traccia troncata al limite di ${trace.maxSteps} passaggi.",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(bottom = 6.dp),
                            )
                        }
                        val visibleSteps = trace.stepsFor(state.traceLevel)
                        for (step in visibleSteps) {
                            ProcedureStepRow(step = step, level = state.traceLevel)
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProcedureStepRow(
    step: EvaluationStep,
    level: TraceLevel,
) {
    val isError = step.category == StepCategory.ERROR
    val badge = when {
        isError -> "Errore"
        step.exactness == Exactness.EXACT -> "Esatto"
        step.exactness == Exactness.APPROXIMATE -> "Approssimato"
        else -> ""
    }
    val headline = if (isError) {
        val formattedErr = step.error?.let { ErrorFormatter.format(it) } ?: step.description
        "${step.index}. ${step.expression} → $formattedErr"
    } else {
        "${step.index}. ${step.expression} = ${step.resultText}"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
    ) {
        Text(
            text = headline,
            style = MaterialTheme.typography.bodyMedium,
            color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = if (badge.isNotEmpty()) "${step.description} [$badge]" else step.description,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (level == TraceLevel.TECHNICAL) {
            val techText = ProcedureFormatter.formatTechnicalMetadata(step)
            if (techText != null) {
                Text(
                    text = techText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun CalculatorKeypad(
    rows: List<List<KeySpec>>,
    fillHeight: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        for (row in rows) {
            val rowModifier = if (fillHeight) {
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
            } else {
                Modifier
                    .fillMaxWidth()
                    .height(44.dp)
            }
            Row(
                modifier = rowModifier,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                for (key in row) {
                    CalculatorKey(
                        spec = key,
                        modifier = Modifier
                            .weight(key.weight)
                            .fillMaxHeight(),
                    )
                }
            }
        }
    }
}

@Composable
private fun CalculatorKey(
    spec: KeySpec,
    modifier: Modifier = Modifier,
) {
    val padding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
    val accessibleModifier = modifier.semantics {
        contentDescription = spec.contentDescription
    }
    when {
        spec.primary -> Button(
            onClick = spec.onClick,
            modifier = accessibleModifier,
            contentPadding = padding,
        ) {
            Text(text = spec.label, maxLines = 1)
        }

        spec.tonal -> FilledTonalButton(
            onClick = spec.onClick,
            modifier = accessibleModifier,
            contentPadding = padding,
        ) {
            Text(text = spec.label, maxLines = 1)
        }

        else -> FilledTonalButton(
            onClick = spec.onClick,
            modifier = accessibleModifier,
            contentPadding = padding,
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
        ) {
            Text(text = spec.label, maxLines = 1)
        }
    }
}
