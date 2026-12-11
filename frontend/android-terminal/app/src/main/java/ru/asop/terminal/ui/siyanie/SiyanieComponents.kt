package ru.asop.terminal.ui.siyanie

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SiyanieBackRow(
    onBack: () -> Unit,
    label: String = "Назад",
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onBack)
            .padding(vertical = 4.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
            contentDescription = null,
            tint = SiyanieColors.TextSecondary,
            modifier = Modifier.size(24.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = SiyanieColors.TextSecondary
        )
    }
}

@Composable
fun SiyanieTitle(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = SiyanieColors.TextPrimary
) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.displayMedium,
        color = color
    )
}

@Composable
fun SiyanieSubtitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        style = MaterialTheme.typography.titleLarge,
        color = SiyanieColors.TextSecondary
    )
}

@Composable
fun SiyanieLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp),
        color = SiyanieColors.TextMuted
    )
}

@Composable
fun SiyanieField(
    label: String,
    value: String?,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    placeholder: String = "Выберите"
) {
    Column(modifier = modifier.fillMaxWidth()) {
        SiyanieLabel(label)
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(SiyanieDimens.FieldHeight)
                .clip(RoundedCornerShape(SiyanieDimens.RadiusField))
                .background(SiyanieColors.Surface)
                .border(
                    BorderStroke(1.dp, SiyanieColors.Stroke),
                    RoundedCornerShape(SiyanieDimens.RadiusField)
                )
                .clickable(enabled = enabled && onClick != null) { onClick?.invoke() }
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = value?.takeIf { it.isNotBlank() } ?: placeholder,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge,
                color = when {
                    !enabled -> SiyanieColors.TextDisabled
                    value.isNullOrBlank() -> SiyanieColors.TextMuted
                    else -> SiyanieColors.TextPrimary
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = if (enabled) SiyanieColors.TextSecondary else SiyanieColors.TextDisabled
            )
        }
    }
}

@Composable
fun SiyanieButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false
) {
    val shape = RoundedCornerShape(SiyanieDimens.RadiusField)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(SiyanieDimens.ButtonHeight)
            .clip(shape)
            .background(
                if (enabled) {
                    Brush.horizontalGradient(
                        listOf(SiyanieColors.PrimaryBright, SiyanieColors.Primary, SiyanieColors.PrimaryDeep)
                    )
                } else {
                    Brush.horizontalGradient(
                        listOf(
                            SiyanieColors.Primary.copy(alpha = 0.35f),
                            SiyanieColors.PrimaryDeep.copy(alpha = 0.35f)
                        )
                    )
                }
            )
            .border(BorderStroke(1.dp, Color.White.copy(alpha = if (enabled) 0.18f else 0.08f)), shape)
            .clickable(enabled = enabled && !loading, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (loading) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(24.dp)
            )
        } else {
            Text(
                text = text,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = if (enabled) Color.White else SiyanieColors.TextDisabled
            )
        }
    }
}

@Composable
fun SiyanieGhostButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val shape = RoundedCornerShape(SiyanieDimens.RadiusField)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(SiyanieDimens.ButtonHeight)
            .clip(shape)
            .background(Color.White.copy(alpha = 0.04f))
            .border(BorderStroke(1.dp, SiyanieColors.StrokeStrong), shape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleLarge,
            color = if (enabled) SiyanieColors.TextPrimary else SiyanieColors.TextDisabled
        )
    }
}

/** Капсула «Осталось поездок: 83» с линией прогресса. */
@Composable
fun SiyanieCapsule(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
    progress: Float? = null
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(SiyanieColors.Surface)
            .border(BorderStroke(1.dp, SiyanieColors.Stroke), RoundedCornerShape(20.dp))
            .padding(horizontal = 18.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = SiyanieColors.TextMuted
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = SiyanieColors.TextPrimary
            )
        }
        if (progress != null) {
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(White10)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(SiyanieColors.Cyan, SiyanieColors.Primary)
                            )
                        )
                )
            }
        }
    }
}

/** Большая цифра с подписью: «48 проходов». */
@Composable
fun SiyanieNumberStat(value: String, caption: String, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.Bottom) {
        Text(
            text = value,
            style = MaterialTheme.typography.displayLarge,
            color = SiyanieColors.TextPrimary
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = caption,
            style = MaterialTheme.typography.headlineSmall,
            color = SiyanieColors.TextMuted,
            modifier = Modifier.padding(bottom = 8.dp)
        )
    }
}

data class SiyanieOption(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val badge: String? = null,
    val badgeOk: Boolean = true,
    val available: Boolean = true,
    val selected: Boolean = false
)

/** Нижний лист выбора (маршрут / направление / транспорт / терминал). */
@Composable
fun SiyanieSheet(
    visible: Boolean,
    title: String,
    options: List<SiyanieOption>,
    onDismiss: () -> Unit,
    onPick: (SiyanieOption) -> Unit
) {
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable(onClick = onDismiss)
            )
        }
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(
                        RoundedCornerShape(
                            topStart = SiyanieDimens.RadiusSheet,
                            topEnd = SiyanieDimens.RadiusSheet
                        )
                    )
                    .background(SiyanieColors.SurfaceElevated)
                    .border(
                        BorderStroke(1.dp, SiyanieColors.Stroke),
                        RoundedCornerShape(
                            topStart = SiyanieDimens.RadiusSheet,
                            topEnd = SiyanieDimens.RadiusSheet
                        )
                    )
                    .padding(horizontal = 20.dp, vertical = 16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(40.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(White20)
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = SiyanieColors.TextPrimary
                )
                Spacer(Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    options.forEach { option ->
                        SheetRow(option = option, onClick = { onPick(option) })
                    }
                }
                Spacer(Modifier.height(18.dp))
            }
        }
    }
}

@Composable
private fun SheetRow(option: SiyanieOption, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(SiyanieColors.SurfaceSunken)
            .border(
                BorderStroke(
                    1.dp,
                    if (option.selected) SiyanieColors.Primary.copy(alpha = 0.75f) else SiyanieColors.Stroke
                ),
                RoundedCornerShape(20.dp)
            )
            .clickable(enabled = option.available, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = option.title,
                style = MaterialTheme.typography.titleLarge,
                color = if (option.available) SiyanieColors.TextPrimary else SiyanieColors.TextDisabled,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            option.subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SiyanieColors.TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        option.badge?.let { badge ->
            Spacer(Modifier.width(10.dp))
            Text(
                text = badge,
                style = MaterialTheme.typography.labelMedium,
                color = if (option.badgeOk) SiyanieColors.SuccessBright else SiyanieColors.ErrorBright,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (option.badgeOk) SiyanieColors.Success.copy(alpha = 0.16f)
                        else SiyanieColors.Error.copy(alpha = 0.16f)
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        if (option.selected) {
            Spacer(Modifier.width(10.dp))
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = SiyanieColors.PrimaryBright,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/** Карточка-статистика (безнал/QR/льготные). */
@Composable
fun SiyanieStatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.titleLarge, color = SiyanieColors.TextMuted)
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            color = SiyanieColors.TextPrimary
        )
    }
}

@Composable
fun SiyanieHint(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.fillMaxWidth(),
        style = MaterialTheme.typography.bodyMedium,
        color = SiyanieColors.TextMuted,
        textAlign = TextAlign.Center
    )
}

internal val White10 = Color.White.copy(alpha = 0.10f)
internal val White20 = Color.White.copy(alpha = 0.20f)
internal val White06 = Color.White.copy(alpha = 0.06f)
