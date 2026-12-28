package com.cypher.music.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cypher.music.R
import com.cypher.music.ui.theme.IosDarkBorder
import com.cypher.music.ui.theme.IosDarkSurface
import com.cypher.music.ui.theme.IosDarkTextPrimary
import com.cypher.music.ui.theme.IosDarkTextSecondary

/**
 * Left-side navigation rail for Android TV (10-foot D-pad UX).
 * Pressing D-pad Left from screen content naturally lands on the rail,
 * and pressing D-pad Right returns focus to the active screen.
 */
@Composable
fun CypherTvNavRail(
    currentTab: CypherTab,
    isSettingsOpen: Boolean,
    hasActiveTrack: Boolean,
    activeTrackTitle: String?,
    accentColor: Color,
    onSelectTab: (CypherTab) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    modifier: Modifier = Modifier
) {
    val mainTabs = remember {
        listOf(
            CypherTab.LISTEN_NOW,
            CypherTab.LIBRARY,
            CypherTab.SEARCH
        )
    }

    Column(
        modifier = modifier
            .width(204.dp)
            .fillMaxHeight()
            .background(IosDarkSurface.copy(alpha = 0.94f))
            .border(width = 1.dp, color = IosDarkBorder)
            .padding(horizontal = 14.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Brand header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF11100E))
                    .border(1.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.app_logo),
                    contentDescription = "CYPHER",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(3.dp)
                )
            }
            Column {
                Text(
                    text = "CYPHER",
                    color = IosDarkTextPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.2.sp
                )
                Text(
                    text = "TV",
                    color = accentColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.4.sp
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        mainTabs.forEach { tab ->
            val selected = !isSettingsOpen && currentTab == tab
            TvRailItem(
                label = tab.title,
                icon = if (selected) tab.activeIcon else tab.inactiveIcon,
                selected = selected,
                accentColor = accentColor,
                onClick = { onSelectTab(tab) }
            )
        }

        HorizontalDivider(
            color = IosDarkBorder,
            thickness = 1.dp,
            modifier = Modifier.padding(vertical = 8.dp)
        )

        TvRailItem(
            label = "Ajustes",
            icon = if (isSettingsOpen) Icons.Filled.Settings else Icons.Outlined.Settings,
            selected = isSettingsOpen,
            accentColor = accentColor,
            onClick = onOpenSettings
        )

        Spacer(modifier = Modifier.weight(1f))

        if (hasActiveTrack) {
            TvRailItem(
                label = activeTrackTitle?.takeIf { it.isNotBlank() } ?: "Reproduciendo",
                icon = Icons.Filled.GraphicEq,
                selected = false,
                accentColor = accentColor,
                onClick = onOpenNowPlaying
            )
        }
    }
}

@Composable
private fun TvRailItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)

    val bgColor = when {
        isFocused -> accentColor.copy(alpha = 0.28f)
        selected -> accentColor.copy(alpha = 0.16f)
        else -> Color.Transparent
    }
    val borderColor = when {
        isFocused -> accentColor
        selected -> accentColor.copy(alpha = 0.45f)
        else -> Color.Transparent
    }
    val contentColor = when {
        isFocused -> Color.White
        selected -> accentColor
        else -> IosDarkTextSecondary
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bgColor)
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = borderColor,
                shape = shape
            )
            .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentColor,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            color = contentColor,
            fontSize = 14.sp,
            fontWeight = if (selected || isFocused) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
