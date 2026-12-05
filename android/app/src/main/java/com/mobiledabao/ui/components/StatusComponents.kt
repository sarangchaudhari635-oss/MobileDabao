package com.mobiledabao.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mobiledabao.core.model.CapabilityEntry
import com.mobiledabao.core.model.FeatureAvailabilityState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun StatusBadge(
    state: FeatureAvailabilityState,
    modifier: Modifier = Modifier
) {
    val (bg, fg) = when (state) {
        FeatureAvailabilityState.AVAILABLE -> Color(0xFF1B5E20) to Color.White
        FeatureAvailabilityState.UNAVAILABLE -> Color(0xFF8E24AA) to Color.White
        FeatureAvailabilityState.PERMISSION_REQUIRED -> Color(0xFFE65100) to Color.White
        FeatureAvailabilityState.HARDWARE_REQUIRED -> Color(0xFF455A64) to Color.White
        FeatureAvailabilityState.NOT_VERIFIED -> Color(0xFFF9A825) to Color.Black
        FeatureAvailabilityState.NOT_IMPLEMENTED -> Color(0xFF546E7A) to Color.White
        FeatureAvailabilityState.ERROR -> Color(0xFFB71C1C) to Color.White
    }

    Surface(
        color = bg,
        shape = MaterialTheme.shapes.small,
        modifier = modifier
    ) {
        Text(
            text = state.name,
            color = fg,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun InfoBannerCard(
    title: String,
    body: String,
    status: FeatureAvailabilityState? = null,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (status != null) {
                    StatusBadge(status)
                }
            }
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun CapabilityCard(entry: CapabilityEntry, modifier: Modifier = Modifier) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                StatusBadge(entry.status)
            }
            Text(
                text = "Owner: ${entry.owner.name} | Module: ${entry.moduleId.displayName}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "Detection: ${entry.detectionMethod}",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = "Evidence: ${entry.evidenceSource}",
                style = MaterialTheme.typography.bodySmall
            )
            if (!entry.unavailabilityReason.isNullOrBlank()) {
                Text(
                    text = "Note: ${entry.unavailabilityReason}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Text(
                text = "Last verified: ${formatEpoch(entry.lastVerifiedEpochMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

fun formatEpoch(epochMs: Long?): String {
    if (epochMs == null) return "Never"
    val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    return fmt.format(Date(epochMs))
}
