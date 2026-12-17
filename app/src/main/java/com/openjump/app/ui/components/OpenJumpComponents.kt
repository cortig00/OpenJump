package com.openjump.app.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openjump.app.R
import com.openjump.app.protocol.ProtocolAvailability
import com.openjump.app.protocol.ProtocolDefinition
import com.openjump.app.ui.theme.OpenJumpTheme
import com.openjump.app.ui.theme.OpenJumpTypes
import com.openjump.app.ui.theme.ShapeTokens
import com.openjump.app.ui.theme.Spacing

@Composable
fun OpenJumpIconBadge(
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    size: Dp = 34.dp,
    iconSize: Dp = 20.dp,
) {
    val isDark = OpenJumpTheme.isDark
    Surface(
        modifier = modifier.size(size),
        shape = ShapeTokens.small,
        color = if (isDark) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
        } else {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (isDark) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)
            } else {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
            },
        ),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize(),
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(iconSize),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
fun OpenJumpBrandBadge(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    iconSize: Dp = 23.dp,
) {
    val isDark = OpenJumpTheme.isDark
    Surface(
        modifier = modifier.size(size),
        shape = ShapeTokens.small,
        color = if (isDark) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (isDark) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
            } else {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
            },
        ),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize(),
        ) {
            Image(
                painter = painterResource(R.drawable.ic_openjump_logo),
                contentDescription = null,
                modifier = Modifier.size(iconSize),
                colorFilter = ColorFilter.tint(
                    if (isDark) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                ),
            )
        }
    }
}

@Composable
fun OpenJumpLogoMark(
    modifier: Modifier = Modifier,
) {
    OpenJumpBrandBadge(modifier = modifier, size = 32.dp, iconSize = 23.dp)
}

@Composable
fun TopBarInfoButton(
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(onClick = onClick, modifier = modifier) {
        Icon(
            painter = painterResource(R.drawable.ic_info),
            contentDescription = contentDescription,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpenJumpTopAppBar(
    title: String,
    onNavigationClick: (() -> Unit)? = null,
    navigationContentDescription: String? = null,
    showBrandLogo: Boolean = false,
    iconBadge: Int? = null,
    titleLeadingContent: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    subtitle: String? = null,
    compactTitle: Boolean = false,
) {
    OpenJumpTopAppBarImpl(
        title = title,
        onNavigationClick = onNavigationClick,
        navigationContentDescription = navigationContentDescription,
        showBrandLogo = showBrandLogo,
        iconBadge = iconBadge,
        titleLeadingContent = titleLeadingContent,
        actions = actions,
        subtitle = subtitle,
        compactTitle = compactTitle,
        scrollBehavior = null,
    )
}

@ExperimentalMaterial3Api
@Composable
fun OpenJumpTopAppBar(
    title: String,
    scrollBehavior: TopAppBarScrollBehavior,
    onNavigationClick: (() -> Unit)? = null,
    navigationContentDescription: String? = null,
    showBrandLogo: Boolean = false,
    iconBadge: Int? = null,
    titleLeadingContent: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    subtitle: String? = null,
    compactTitle: Boolean = false,
) {
    OpenJumpTopAppBarImpl(
        title = title,
        onNavigationClick = onNavigationClick,
        navigationContentDescription = navigationContentDescription,
        showBrandLogo = showBrandLogo,
        iconBadge = iconBadge,
        titleLeadingContent = titleLeadingContent,
        actions = actions,
        subtitle = subtitle,
        compactTitle = compactTitle,
        scrollBehavior = scrollBehavior,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OpenJumpTopAppBarImpl(
    title: String,
    onNavigationClick: (() -> Unit)?,
    navigationContentDescription: String?,
    showBrandLogo: Boolean,
    iconBadge: Int?,
    titleLeadingContent: (@Composable () -> Unit)?,
    actions: @Composable RowScope.() -> Unit,
    subtitle: String?,
    compactTitle: Boolean,
    scrollBehavior: TopAppBarScrollBehavior?,
) {
    val leading = titleLeadingContent ?: when {
        showBrandLogo -> {
            {
                OpenJumpBrandBadge(size = 32.dp, iconSize = 23.dp)
            }
        }
        iconBadge != null -> {
            {
                OpenJumpIconBadge(icon = iconBadge, size = 30.dp, iconSize = 18.dp)
            }
        }
        else -> null
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        TopAppBar(
            title = {
                if (leading != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        leading()
                        Column {
                            Text(
                                text = title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = OpenJumpTypes.ScreenTitle.copy(
                                    fontSize = 20.sp,
                                    lineHeight = 26.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.3).sp,
                                ),
                            )
                            subtitle?.let {
                                Text(
                                    text = it,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    Column {
                        if (compactTitle) {
                            Text(
                                modifier = Modifier.fillMaxWidth(),
                                text = title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                autoSize = TextAutoSize.StepBased(
                                    minFontSize = 15.sp,
                                    maxFontSize = 20.sp,
                                    stepSize = 1.sp,
                                ),
                                style = OpenJumpTypes.ScreenTitle.copy(
                                    fontSize = 20.sp,
                                    lineHeight = 26.sp,
                                    letterSpacing = (-0.4).sp,
                                ),
                            )
                        } else {
                            Text(
                                modifier = Modifier.fillMaxWidth(),
                                text = title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = OpenJumpTypes.ScreenTitle.copy(letterSpacing = (-0.3).sp),
                            )
                        }
                        subtitle?.let {
                            Text(
                                text = it,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            },
            navigationIcon = {
                if (onNavigationClick != null) {
                    IconButton(onClick = onNavigationClick) {
                        Icon(
                            painter = painterResource(R.drawable.ic_arrow_back),
                            contentDescription = navigationContentDescription,
                        )
                    }
                }
            },
            actions = actions,
            scrollBehavior = scrollBehavior,
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
                scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
                actionIconContentColor = MaterialTheme.colorScheme.onSurface,
            ),
        )
        if (scrollBehavior == null) {
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f),
                thickness = 0.75.dp,
            )
        }
    }
}

@Composable
fun StatusPill(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    leadingDot: Color? = null,
) {
    Surface(
        modifier = modifier,
        shape = ShapeTokens.full,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (leadingDot != null) {
                Box(
                    modifier = Modifier.size(8.dp).clip(CircleShape).background(leadingDot),
                )
            }
            Text(
                text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
fun ProtocolCard(
    definition: ProtocolDefinition,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val available = definition.availability == ProtocolAvailability.AVAILABLE
    val cardModifier = modifier.fillMaxWidth()
    val border = BorderStroke(
        width = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
    )
    if (available) {
        Surface(
            onClick = onClick,
            modifier = cardModifier,
            shape = ShapeTokens.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = border,
        ) {
            ProtocolCardContent(definition, available = true)
        }
    } else {
        Surface(
            modifier = cardModifier,
            shape = ShapeTokens.medium,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = border,
        ) {
            ProtocolCardContent(definition, available = false)
        }
    }
}

@Composable
private fun ProtocolCardContent(definition: ProtocolDefinition, available: Boolean) {
    Row(
        modifier = Modifier.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier.size(56.dp).clip(CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.size(56.dp),
                shape = CircleShape,
                color = if (available) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surface
                },
            ) {}
            Text(
                definition.shortName,
                color = if (available) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
        }
        Column(Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    definition.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (available) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (!available) StatusPill(stringResource(R.string.common_coming_soon))
            }
            Spacer(Modifier.height(4.dp))
            Text(
                definition.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun MetricCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    unit: String? = null,
) {
    Surface(
        modifier = modifier.semantics(mergeDescendants = true) {},
        shape = if (primary) ShapeTokens.extraLarge else ShapeTokens.large,
        color = if (primary) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
    ) {
        Column(Modifier.padding(Spacing.lg)) {
            Text(
                label.uppercase(),
                style = OpenJumpTypes.MetricLabel,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(Spacing.xs + Spacing.xs))
            val valueColor = if (primary) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurface
            }
            val unitColor = MaterialTheme.colorScheme.onSurfaceVariant
            if (unit != null) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = value,
                        style = (if (primary) OpenJumpTypes.MetricHero else OpenJumpTypes.MetricValue)
                            .copy(fontFeatureSettings = "tnum"),
                        color = valueColor,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        autoSize = TextAutoSize.StepBased(
                            minFontSize = if (primary) 22.sp else 16.sp,
                            maxFontSize = if (primary) 44.sp else 24.sp,
                            stepSize = if (primary) 2.sp else 1.sp,
                        ),
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Text(
                        text = unit,
                        style = OpenJumpTypes.MetricUnit,
                        color = unitColor,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(bottom = if (primary) 6.dp else 2.dp),
                    )
                }
            } else {
                Text(
                    text = value,
                    style = (if (primary) OpenJumpTypes.MetricHero else OpenJumpTypes.MetricValue)
                        .copy(fontFeatureSettings = "tnum"),
                    color = valueColor,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = if (primary) 20.sp else 15.sp,
                        maxFontSize = if (primary) 44.sp else 24.sp,
                        stepSize = if (primary) 2.sp else 1.sp,
                    ),
                )
            }
        }
    }
}

@Composable
fun InfoBanner(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    warning: Boolean = false,
) {
    // Non-warning banners stay on the shared neutral surface so result screens
    // keep at most two main surfaces (primary hero + neutral). The lavender
    // secondaryContainer role stays reserved for data/nav tokens, not banners.
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = ShapeTokens.medium,
        color = if (warning) {
            MaterialTheme.colorScheme.tertiaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        contentColor = if (warning) {
            MaterialTheme.colorScheme.onTertiaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        },
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalAlignment = Alignment.Top,
        ) {
            if (warning) {
                Icon(
                    painter = painterResource(R.drawable.ic_info),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.padding(top = 2.dp).size(18.dp),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(body, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
