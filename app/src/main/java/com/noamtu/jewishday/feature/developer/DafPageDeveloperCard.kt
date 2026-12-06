// SPDX-License-Identifier: GPL-3.0-or-later

package com.noamtu.jewishday.feature.developer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.noamtu.jewishday.core.dafpage.Amud
import com.noamtu.jewishday.core.dafpage.ShasPage
import com.noamtu.jewishday.core.dafpage.VilnaShas
import com.noamtu.jewishday.ui.components.InfoCard

/**
 * The page view of any amud, to hold beside a printed Gemara; and the same amud on Portal HaDaf HaYomi,
 * to check the link lands on it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DafPageDeveloperCard(onOpenPageView: (ShasPage) -> Unit, onOpenPortal: (ShasPage) -> Unit) {
    var tractateName by rememberSaveable { mutableStateOf(VilnaShas.first().english) }
    var amudText by rememberSaveable { mutableStateOf("2a") }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val tractate = VilnaShas.first { it.english == tractateName }
    val amud = Amud.parse(amudText.trim().lowercase())?.takeIf { it in tractate }
    InfoCard(modifier = Modifier.fillMaxWidth()) {
        SectionTitle("Page view")
        Box {
            ValueRow(label = "Tractate", value = "${tractate.english} (${tractate.first.key}–${tractate.last.key})", onClick = { choosing = true })
            DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                VilnaShas.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.english) },
                        onClick = {
                            tractateName = option.english
                            amudText = option.first.key
                            choosing = false
                        },
                    )
                }
            }
        }
        OutlinedTextField(
            value = amudText,
            onValueChange = { amudText = it },
            label = { Text("Amud (e.g. 12a, 12b)") },
            singleLine = true,
            isError = amud == null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
            modifier = Modifier.fillMaxWidth(),
        )
        if (amud == null) {
            Text(
                "Not an amud of ${tractate.english}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Spacer(Modifier.height(8.dp))
        // Wrapped, not squeezed: side by side the two buttons are wider than a 360dp phone's card.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = amud != null && tractate.book != null, onClick = { amud?.let { onOpenPageView(ShasPage(tractate, it)) } }) {
                Text("Page view")
            }
            OutlinedButton(enabled = amud != null, onClick = { amud?.let { onOpenPortal(ShasPage(tractate, it)) } }) {
                Text("Portal HaDaf HaYomi")
            }
        }
    }
}
