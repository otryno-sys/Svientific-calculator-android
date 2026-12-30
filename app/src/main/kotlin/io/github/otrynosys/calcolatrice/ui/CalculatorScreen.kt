package io.github.otrynosys.calcolatrice.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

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
) {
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
            KeySpec("*", tonal = true, onClick = { onAppend("*") }),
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
            KeySpec("=", weight = 2f, primary = true, onClick = onEvaluate),
        ),
    )

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.Bottom,
            ) {
                Text(
                    text = state.expression.ifEmpty { "0" },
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

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (row in rows) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (key in row) {
                            CalculatorKey(
                                spec = key,
                                modifier = Modifier
                                    .weight(key.weight)
                                    .height(54.dp),
                            )
                        }
                    }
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
    when {
        spec.primary -> Button(
            onClick = spec.onClick,
            modifier = modifier,
        ) {
            Text(text = spec.label, maxLines = 1)
        }

        spec.tonal -> FilledTonalButton(
            onClick = spec.onClick,
            modifier = modifier,
        ) {
            Text(text = spec.label, maxLines = 1)
        }

        else -> FilledTonalButton(
            onClick = spec.onClick,
            modifier = modifier,
            colors = ButtonDefaults.filledTonalButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
        ) {
            Text(text = spec.label, maxLines = 1)
        }
    }
}
