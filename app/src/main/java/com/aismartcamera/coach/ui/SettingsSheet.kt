package com.aismartcamera.coach.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aismartcamera.coach.data.CameraUiState
import com.aismartcamera.coach.data.VoiceLanguage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    state: CameraUiState,
    onDismiss: () -> Unit,
    onToggleAutoCapture: () -> Unit,
    onToggleVoice: () -> Unit,
    onToggleGrid: () -> Unit,
    onToggleMirrorFront: () -> Unit,
    onToggleMirrorBack: () -> Unit,
    onSelectLanguage: (VoiceLanguage) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Text(
                text = if (state.language == VoiceLanguage.HINDI) "AI कैमरा सेटिंग्स" else "AI Camera Settings",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(14.dp))

            SettingToggleRow(
                title = if (state.language == VoiceLanguage.HINDI) "ऑटो फोटो क्लिक (Auto Capture)" else "Auto Capture",
                subtitle = if (state.language == VoiceLanguage.HINDI) "सही फ्रेम मिलने पर 2 सेकंड में खुद क्लिक करे" else "Click automatically after 2s when perfect",
                checked = state.autoCaptureEnabled,
                onCheckedChange = { onToggleAutoCapture() }
            )
            SettingToggleRow(
                title = if (state.language == VoiceLanguage.HINDI) "आवाज गाइडेंस (Voice AI)" else "Voice Guidance",
                subtitle = if (state.language == VoiceLanguage.HINDI) "बोलकर दिशा बताए" else "Speak live framing tips",
                checked = state.voiceEnabled,
                onCheckedChange = { onToggleVoice() }
            )
            SettingToggleRow(
                title = if (state.language == VoiceLanguage.HINDI) "मिरर फोटो — फ्रंट कैमरा" else "Mirror Front Camera Photo",
                subtitle = if (state.language == VoiceLanguage.HINDI) "OFF = असली सीधी फोटो, ON = मिरर (उल्टी) फोटो" else "OFF = true-to-life, ON = mirrored selfie",
                checked = state.mirrorFrontCamera,
                onCheckedChange = { onToggleMirrorFront() }
            )
            SettingToggleRow(
                title = if (state.language == VoiceLanguage.HINDI) "मिरर फोटो — बैक कैमरा" else "Mirror Back Camera Photo",
                subtitle = if (state.language == VoiceLanguage.HINDI) "OFF = नॉर्मल फोटो, ON = मिरर फोटो" else "OFF = normal photo, ON = flipped horizontally",
                checked = state.mirrorBackCamera,
                onCheckedChange = { onToggleMirrorBack() }
            )
            SettingToggleRow(
                title = if (state.language == VoiceLanguage.HINDI) "कंपोजिशन ग्रिड" else "Composition Grid",
                subtitle = if (state.language == VoiceLanguage.HINDI) "Rule of Thirds लाइनें दिखाएं" else "Show rule-of-thirds lines",
                checked = state.showGrid,
                onCheckedChange = { onToggleGrid() }
            )

            Spacer(Modifier.height(10.dp))
            Text(
                text = if (state.language == VoiceLanguage.HINDI) "भाषा (Language)" else "Language",
                fontWeight = FontWeight.SemiBold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                VoiceLanguage.entries.forEach { lang ->
                    FilterChip(
                        selected = state.language == lang,
                        onClick = { onSelectLanguage(lang) },
                        label = { Text(lang.label) }
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                text = "Privacy: 100% on-device AI. No INTERNET permission, no uploads.",
                fontSize = 12.sp,
                color = Color.LightGray
            )
            Spacer(Modifier.height(22.dp))
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(subtitle, fontSize = 12.sp, color = Color.LightGray)
        }
        Switch(checked = checked, onCheckedChange = { onCheckedChange() })
    }
}
