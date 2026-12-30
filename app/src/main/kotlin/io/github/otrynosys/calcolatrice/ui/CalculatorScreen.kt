package io.github.otrynosys.calcolatrice.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.otrynosys.calcolatrice.number.DisplayMode

private data class KeySpec(
    val label: String,
    val weight: Float = 1f,
    val primary: Boolean = false,
    val tonal: Boolean = false,
    val onClick: () -> Unit,
)

@Composable
fun CalculatorScreen(
    state: CalculatorUiState,
    onAppend: (String) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    onEvaluate: () -> Unit,
    onToggleDisplayMode: () -> Unit,
) {
    val modeLabel = when (state.displayMode) {
        DisplayMode.DEC -> "DEC"
        DisplayMode.FRAZ -> "FRAZ"
    }

    val rows = listOf(
        listOf(
            KeySpec("C", tonal = true, onClick = onClear),
            KeySpec("Canc", tonal = true, onClick = onBackspace),
            KeySpec("(", tonal = true, onClick = { onAppend("(") }),
            KeySpec(")", tonal = true, onClick = { onAppend(")") }),
            KeySpec("abs", tonal = true, onClick = { onAppend("abs(") }),
        ),
        listOf(
            KeySpec("7", onClick = { onAppend("7") }),
            KeySpec("8", onClick = { onAppend("8") }),
            KeySpec("9", onClick = { onAppend("9") }),
            KeySpec("/", tonal = true, onClick = { onAppend("/") }),
            KeySpec("mod", tonal = true, onClick = { onAppend(" mod ") }),
        ),
        listOf(
            KeySpec("4", onClick = { onAppend("4") }),
            KeySpec("5", onClick = { onAppend("5") }),
            KeySpec("6", onClick = { onAppend("6") }),
            KeySpec("×", tonal = true, onClick = { onAppend("×") }),
            KeySpec("^", tonal = true, onClick = { onAppend("^") }),
        ),
        listOf(
            KeySpec("1", onClick = { onAppend("1") }),
            KeySpec("2", onClick = { onAppend("2") }),
            KeySpec("3", onClick = { onAppend("3") }),
            KeySpec("-", tonal = true, onClick = { onAppend("-") }),
            KeySpec("!", tonal = true, onClick = { onAppend("!") }),
        ),
        listOf(
            KeySpec("0", onClick = { onAppend("0") }),
            KeySpec(".", onClick = { onAppend(".") }),
            KeySpec("+", tonal = true, onClick = { onAppend("+") }),
            KeySpec(modeLabel, tonal = true, onClick = onToggleDisplayMode),
            KeySpec("=", primary = true, onClick = onEvaluate),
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
                .padding(12.dp),
        ) {
            val isLandscape = maxWidth > maxHeight
            if (isLandscape) {
                Row(modifier = Modifier.fillMaxSize()) {
                    CalculatorDisplay(
                        state = state,
                        modeLabel = modeLabel,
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
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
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
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "Modalità: $modeLabel",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Bottom,
        ) {
            Text(
                text = normalizeDisplayExpression(state.expression).ifEmpty { "0" },
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.End,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(8.dp))
            when {
                state.isCalculating -> Text(
                    text = "Calcolo in corso…",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    modifier = Modifier.fillMaxWidth(),
                )
                state.errorMessage != null -> Text(
                    text = state.errorMessage,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.End,
                    modifier = Modifier.fillMaxWidth(),
                )
                state.result.isNotEmpty() -> Text(
                    text = state.result,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.End,
                    modifier = Modifier.fillMaxWidth(),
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
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (row in rows) {
            val rowModifier = if (fillHeight) {
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
            } else {
                Modifier
                    .fillMaxWidth()
                    .height(54.dp)
            }
            Row(
                modifier = rowModifier,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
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
    when {
        spec.primary -> Button(
            onClick = spec.onClick,
            modifier = modifier,
            contentPadding = padding,
        ) {
            Text(text = spec.label, maxLines = 1)
        }

        spec.tonal -> FilledTonalButton(
            onClick = spec.onClick,
            modifier = modifier,
            contentPadding = padding,
        ) {
            Text(text = spec.label, maxLines = 1)
        }

        else -> FilledTonalButton(
            onClick = spec.onClick,
            modifier = modifier,
            contentPadding = padding,
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
        ) {
            Text(text = spec.label, maxLines = 1)
        }
    }
}
