package com.aismartcamera.coach.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.aismartcamera.coach.data.PostCaptureReport
import com.aismartcamera.coach.data.VoiceLanguage
import com.aismartcamera.coach.ui.theme.CoachGreen
import com.aismartcamera.coach.ui.theme.CoachYellow
import java.io.File

@Composable
fun PhotoPreviewScreen(
    photoUri: Uri,
    photoFile: File?,
    report: PostCaptureReport?,
    savedToGallery: Boolean,
    previewVersion: Int,
    language: VoiceLanguage,
    onRetake: () -> Unit,
    onFlipNow: () -> Unit,
    onSave: () -> Unit
) {
    val context = LocalContext.current

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(photoUri)
                .memoryCacheKey("${photoUri}_$previewVersion")
                .diskCacheKey("${photoUri}_$previewVersion")
                .build(),
            contentDescription = "Captured Photo",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Fit
        )

        // Real Post-Capture Quality Verdict Badge
        report?.let {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = (if (it.looksGood) CoachGreen else CoachYellow).copy(alpha = 0.90f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = 14.dp, top = 14.dp, end = 120.dp)
            ) {
                Text(
                    text = it.summaryFor(language),
                    color = Color.Black,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }
        }

        // Quick Flip / Mirror button
        OutlinedButton(
            onClick = onFlipNow,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(14.dp)
        ) {
            Icon(Icons.Default.Flip, contentDescription = "Mirror Photo", tint = Color.White)
            Text(text = if (language == VoiceLanguage.HINDI) " मिरर" else " Mirror", color = Color.White)
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.72f))
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(onClick = onRetake, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                Icon(Icons.Default.Refresh, contentDescription = null)
                Text(if (language == VoiceLanguage.HINDI) " फिर से" else " Retake")
            }

            Button(
                onClick = onSave,
                enabled = !savedToGallery,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CoachGreen)
            ) {
                Icon(if (savedToGallery) Icons.Default.Check else Icons.Default.SaveAlt, contentDescription = null)
                Text(
                    if (savedToGallery) {
                        if (language == VoiceLanguage.HINDI) " सेव हो गई" else " Saved"
                    } else {
                        if (language == VoiceLanguage.HINDI) " सेव करें" else " Save"
                    }
                )
            }

            OutlinedButton(
                onClick = {
                    val file = photoFile ?: return@OutlinedButton
                    val shareUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "image/jpeg"
                        putExtra(Intent.EXTRA_STREAM, shareUri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(intent, "Share Photo"))
                },
                modifier = Modifier.weight(0.9f),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Default.Share, contentDescription = null)
                Text(if (language == VoiceLanguage.HINDI) " शेयर" else " Share")
            }
        }
    }
}
