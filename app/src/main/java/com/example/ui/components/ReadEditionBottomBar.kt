package com.example.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun ReadEditionBottomBar(
    isCached: Boolean,
    hasPdf: Boolean = true,
    downloadProgress: Float?,
    onButtonClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
        ) {
            HorizontalDivider(
                thickness = EditorialBarDimensions.BottomDividerThickness,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(EditorialBarDimensions.BottomContentHeight)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                ReadEditionProgressButton(
                    isCached = isCached,
                    hasPdf = hasPdf,
                    downloadProgress = downloadProgress,
                    onClick = onButtonClick,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun ReadEditionProgressButton(
    isCached: Boolean,
    hasPdf: Boolean,
    downloadProgress: Float?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isLoading = downloadProgress != null
    val animatedProgress by animateFloatAsState(
        targetValue = (downloadProgress ?: 0f).coerceIn(0f, 1f),
        animationSpec = spring(
            stiffness = Spring.StiffnessLow,
            dampingRatio = Spring.DampingRatioNoBouncy
        ),
        label = "edition_load_progress"
    )

    val buttonShape = RoundedCornerShape(24.dp)
    val primaryColor = MaterialTheme.colorScheme.primary
    val darkerOutlineColor = MaterialTheme.colorScheme.onPrimaryContainer
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary

    val labelText = when {
        isLoading -> "Downloading edition · ${(animatedProgress * 100).toInt()}%"
        isCached -> "Read this edition"
        !hasPdf -> "Read page images"
        else -> "Download to read this edition"
    }

    val buttonIcon = if (isCached || !hasPdf) {
        Icons.AutoMirrored.Filled.MenuBook
    } else {
        Icons.Default.Download
    }

    Box(
        modifier = modifier
            .height(48.dp)
            .clip(buttonShape)
            .background(
                if (isLoading) primaryColor.copy(alpha = 0.14f) else primaryColor
            )
            .border(
                width = 1.5.dp,
                color = if (isLoading) darkerOutlineColor.copy(alpha = 0.55f) else darkerOutlineColor,
                shape = buttonShape
            )
            .clickable(onClick = onClick)
            .testTag("read_edition_btn"),
        contentAlignment = Alignment.Center
    ) {
        if (!isLoading) {
            ReadButtonLabelRow(
                label = labelText,
                contentColor = onPrimaryColor,
                icon = buttonIcon
            )
        } else {
            // Base track label (burgundy on light tint)
            ReadButtonLabelRow(
                label = labelText,
                contentColor = primaryColor,
                icon = null
            )

            // Filled progress sweep clipped cleanly to live progress width
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        val fillWidth = (size.width * animatedProgress).coerceIn(0f, size.width)
                        clipRect(left = 0f, top = 0f, right = fillWidth, bottom = size.height) {
                            this@drawWithContent.drawContent()
                        }
                    }
                    .background(primaryColor),
                contentAlignment = Alignment.Center
            ) {
                ReadButtonLabelRow(
                    label = labelText,
                    contentColor = onPrimaryColor,
                    icon = null
                )
            }
        }
    }
}

@Composable
private fun ReadButtonLabelRow(
    label: String,
    contentColor: Color,
    icon: ImageVector?
) {
    Row(
        modifier = Modifier.padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = label,
            color = contentColor,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
