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
    onToggleAutoScene: () -> Unit,
    onToggleAutoSwitchMode: () -> Unit,
    onToggleVoice: () -> Unit,
    onSetVoiceSpeed: (Float) -> Unit,
    onToggleGrid: () -> Unit,
    onToggleMirrorFront: () -> Unit,
    onToggleMirrorBack: () -> Unit,
    onSelectLanguage: (VoiceLanguage) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
            Text(
                text = if (state.language == VoiceLanguage.HINDI) "Pro AI कैमरा सेटिंग्स" else "Pro AI Camera Settings",
                fontSize = 20.sp, fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(10.dp))

            SettingToggleRow(
                title = if (state.language == VoiceLanguage.HINDI) "ऑटो फोटो क्लिक (Auto Capture)" else "Auto Capture",
                subtitle = if (state.language == VoiceLanguage.HINDI) "सही फ्रेम पर 2s में खुद क्लिक करे" else "Click after 2s when ready",
                checked = state.autoCaptureEnabled,
                onCheckedChange = { onToggleAutoCapture() }
            )
            SettingToggleRow(
                title = if (state.language == VoiceLanguage.HINDI) "ऑटो सीन पहचान (Auto Scene)" else "Auto Scene Detection",
                subtitle = if (state.language == VoiceLanguage.HINDI) "फ़ूड, पेट, नेचर, डॉक्यूमेंट आदि खुद पहचाने" else "Detect food, pet, nature, document, etc.",
                checked = state.autoSceneEnabled,
                onCheckedChange = { onToggleAutoScene() }
            )
            if (state.autoSceneEnabled) {
                SettingToggleRow(
                    title = if (state.language == VoiceLanguage.HINDI) "मोड अपने-आप बदलें (Auto-Switch)" else "Auto-Switch Mode",
                    subtitle = if (state.language == VoiceLanguage.HINDI) "OFF = सुझाव पिल दिखाए, ON = खुद बदले" else "OFF = show suggestion chip, ON = switch automatically",
                    checked = state.autoSwitchMode,
                    onCheckedChange = { onToggleAutoSwitchMode() }
                )
            }
            SettingToggleRow(
                title = if (state.language == VoiceLanguage.HINDI) "आवाज गाइडेंस (Voice Coach)" else "Voice Guidance",
                subtitle = if (state.language == VoiceLanguage.HINDI) "बोलकर स्टेप-बाय-स्टेप गाइड करे" else "Speak step-by-step coaching",
                checked = state.voiceEnabled,
                onCheckedChange = { onToggleVoice() }
            )
            SettingToggleRow(
                title = if (state.language == VoiceLanguage.HINDI) "मिरर फोटो — फ्रंट कैमरा" else "Mirror Front Camera",
                subtitle = if (state.language == VoiceLanguage.HINDI) "OFF = सीधी असली फोटो, ON = मिरर" else "OFF = true-to-life, ON = mirrored",
                checked = state.mirrorFrontCamera,
                onCheckedChange = { onToggleMirrorFront() }
            )
            SettingToggleRow(
                title = if (state.language == VoiceLanguage.HINDI) "मिरर फोटो — बैक कैमरा" else "Mirror Back Camera",
                subtitle = if (state.language == VoiceLanguage.HINDI) "OFF = नॉर्मल, ON = मिरर" else "OFF = normal, ON = flipped",
                checked = state.mirrorBackCamera,
                onCheckedChange = { onToggleMirrorBack() }
            )
            SettingToggleRow(
                title = if (state.language == VoiceLanguage.HINDI) "कंपोजिशन ग्रिड" else "Composition Grid",
                subtitle = if (state.language == VoiceLanguage.HINDI) "Rule of Thirds लाइनें" else "Rule-of-thirds overlay",
                checked = state.showGrid,
                onCheckedChange = { onToggleGrid() }
            )

            Spacer(Modifier.height(8.dp))
            Text(
                text = if (state.language == VoiceLanguage.HINDI) "आवाज की गति (Voice Speed)" else "Voice Speed",
                fontWeight = FontWeight.SemiBold, fontSize = 13.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                listOf(0.85f to "Slow", 1.0f to "Normal", 1.2f to "Fast").forEach { (spd, label) ->
                    FilterChip(
                        selected = kotlin.math.abs(state.voiceSpeed - spd) < 0.05f,
                        onClick = { onSetVoiceSpeed(spd) },
                        label = { Text(label) }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = if (state.language == VoiceLanguage.HINDI) "भाषा (Language)" else "Language",
                fontWeight = FontWeight.SemiBold, fontSize = 13.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 6.dp)) {
                VoiceLanguage.entries.forEach { lang ->
                    FilterChip(
                        selected = state.language == lang,
                        onClick = { onSelectLanguage(lang) },
                        label = { Text(lang.label) }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(
                text = "Privacy: 100% on-device AI. No INTERNET permission, no server uploads.",
                fontSize = 11.sp, color = Color.LightGray
            )
            Spacer(Modifier.height(20.dp))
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
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium, fontSize = 14.sp)
            Text(subtitle, fontSize = 11.sp, color = Color.LightGray)
        }
        Switch(checked = checked, onCheckedChange = { onCheckedChange() })
    }
}
