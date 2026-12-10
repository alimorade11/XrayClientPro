package com.myname.xrayclient.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * About section shown at the bottom of Settings.
 * Creator name stays exactly in Persian in both language modes.
 */
@Composable
fun AboutSection() {
    val context = LocalContext.current
    Card(
        modifier = Modifier.fillMaxWidth().padding(16.dp),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(text = "🛡️", fontSize = 48.sp)
            Spacer(Modifier.height(8.dp))
            Text(text = "Xray Client Pro", style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold)
            Text(text = "Version: 1.1.0", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(16.dp))
            Text(text = "سازنده", style = MaterialTheme.typography.labelLarge)
            Text(
                text = "علی مرادی",
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = "برنامه‌نویس",
                fontSize = 16.sp,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(8.dp))
            Text(text = "ساخته شده با ❤️ توسط علی مرادی",
                style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    // Opens the mail app; no address is hardcoded as a server/secret.
                    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
                    runCatching { context.startActivity(intent) }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(text = "ارتباط با سازنده")
            }
        }
    }
}
