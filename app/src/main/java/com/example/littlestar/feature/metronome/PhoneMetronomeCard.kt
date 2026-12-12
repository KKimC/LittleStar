package com.example.littlestar.feature.metronome

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.littlestar.core.design.components.PianoCard
import com.example.littlestar.core.design.components.SectionTitle
import com.example.littlestar.core.design.theme.Dimens

/**
 * 휴대폰 화면에서 공통으로 쓰는 메트로놈 카드.
 * 홈과 곡 화면 모두 같은 [MetronomeController] 상태를 표시/조작한다.
 */
@Composable
fun PhoneMetronomeCard(
    uiState: MetronomeUiState,
    onTogglePlay: () -> Unit,
    onBpmChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    PianoCard(modifier = modifier) {
        SectionTitle("메트로놈")
        Spacer(Modifier.height(Dimens.ItemSpacing))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            BpmStepper(uiState = uiState, onBpmChange = onBpmChange)
        }

        Spacer(Modifier.height(Dimens.ItemSpacing))

        Button(
            onClick = onTogglePlay,
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Icon(
                imageVector = if (uiState.isPlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                contentDescription = null,
            )
            Spacer(Modifier.width(Dimens.SmallSpacing))
            Text(if (uiState.isPlaying) "정지" else "재생")
        }
    }
}

@Composable
private fun BpmStepper(
    uiState: MetronomeUiState,
    onBpmChange: (Int) -> Unit,
) {
    var bpmText by remember(uiState.bpm) { mutableStateOf(uiState.bpm.toString()) }

    fun onTextChange(raw: String) {
        val digits = raw.filter { it.isDigit() }.take(3)
        bpmText = digits
        val value = digits.toIntOrNull()
        if (value != null && value in METRONOME_MIN_BPM..METRONOME_MAX_BPM) {
            onBpmChange(value)
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            onClick = { onBpmChange(uiState.bpm - 5) },
            enabled = uiState.bpm > METRONOME_MIN_BPM,
        ) {
            Icon(Icons.Filled.Remove, contentDescription = "BPM 낮추기")
        }
        OutlinedTextField(
            value = bpmText,
            onValueChange = ::onTextChange,
            singleLine = true,
            modifier = Modifier.width(128.dp),
            textStyle = LocalTextStyle.current.copy(textAlign = TextAlign.Center),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            suffix = { Text("BPM") },
        )
        IconButton(
            onClick = { onBpmChange(uiState.bpm + 5) },
            enabled = uiState.bpm < METRONOME_MAX_BPM,
        ) {
            Icon(Icons.Filled.Add, contentDescription = "BPM 높이기")
        }
    }
}
