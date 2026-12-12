package com.smartcane.app.presentation.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.smartcane.app.R
import com.smartcane.app.domain.model.ModuleState

/** Durumun hem metin hem şekil (ikon) ile ifade edilmesi; renk yalnızca destekleyicidir. */
data class StatusVisual(val text: String, val icon: ImageVector, val tint: Color)

@Composable
fun ModuleState.toVisual(): StatusVisual {
    val c = MaterialTheme.colorScheme
    return when (this) {
        is ModuleState.NotImplemented ->
            StatusVisual(stringResource(R.string.state_not_implemented, stage), Icons.Filled.Info, c.onSurfaceVariant)
        ModuleState.Inactive -> StatusVisual(stringResource(R.string.state_inactive), Icons.Filled.Close, c.outline)
        ModuleState.InProgress -> StatusVisual(stringResource(R.string.state_in_progress), Icons.Filled.Refresh, c.tertiary)
        ModuleState.Active -> StatusVisual(stringResource(R.string.state_active), Icons.Filled.CheckCircle, c.secondary)
        is ModuleState.Error -> StatusVisual(stringResource(R.string.state_error, reason), Icons.Filled.Warning, c.error)
    }
}

/**
 * Bir modülün durum kartı. Tüm kart tek bir erişilebilir düğümdür:
 * TalkBack "Kamera, Henüz geliştirilmedi (Aşama 3). Kamera ekranını aç" şeklinde okur.
 */
@Composable
fun StatusCard(
    title: String,
    status: StatusVisual,
    leadingIcon: ImageVector,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val description = "$title, ${status.text}"
    val content: @Composable () -> Unit = {
        Row(
            Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(52.dp).padding(2.dp),
                contentAlignment = Alignment.Center,
            ) {
                Card(
                    shape = CircleShape,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                ) {
                    Icon(leadingIcon, contentDescription = null, tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(12.dp).size(26.dp))
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    Icon(status.icon, contentDescription = null, tint = status.tint, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(status.text, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (onClick != null) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    val shape = RoundedCornerShape(22.dp)
    val colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    val base = modifier.fillMaxWidth().heightIn(min = 88.dp)
    if (onClick != null) {
        val label = stringResource(R.string.action_open, title)
        Card(
            onClick = onClick,
            modifier = base.semantics(mergeDescendants = true) {
                contentDescription = "$description. $label"
            },
            shape = shape, colors = colors, border = border,
        ) { content() }
    } else {
        Card(base.semantics(mergeDescendants = true) { contentDescription = description },
            shape = shape, colors = colors, border = border) { content() }
    }
}

/** En az 72dp yüksekliğinde, tam genişlikte ana eylem butonu. */
@Composable
fun LargeActionButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    val c = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 72.dp),
        shape = RoundedCornerShape(20.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (destructive) c.error else c.primary,
            contentColor = if (destructive) c.onError else c.onPrimary,
        ),
    ) {
        Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(12.dp))
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}
