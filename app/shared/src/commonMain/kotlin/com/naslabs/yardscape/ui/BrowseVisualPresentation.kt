package com.naslabs.yardscape.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal enum class BrowseMarketplaceLayout {
    Compact,
    Expanded,
}

internal fun browseMarketplaceLayoutFor(width: Dp): BrowseMarketplaceLayout =
    if (width >= 760.dp) BrowseMarketplaceLayout.Expanded else BrowseMarketplaceLayout.Compact

internal fun browseControlsStacked(width: Dp): Boolean = width < 280.dp

internal fun marketplaceNavigationRowsFor(width: Dp): List<List<YardScapePrimaryDestination>> =
    if (width < 296.dp) YardScapePrimaryDestination.entries.chunked(3)
    else listOf(YardScapePrimaryDestination.entries.toList())

internal fun marketplaceNavigationLabelFor(
    destination: YardScapePrimaryDestination,
    layout: BrowseMarketplaceLayout,
): String = when {
    destination == YardScapePrimaryDestination.MyFinds && layout == BrowseMarketplaceLayout.Compact -> "Saved"
    else -> destination.label
}

internal fun marketplaceDateLabelFor(filter: DiscoveryDateFilter): String = when (filter) {
    DiscoveryDateFilter.Any -> "All dates"
    DiscoveryDateFilter.Today -> "Today"
    DiscoveryDateFilter.Tomorrow -> "Tomorrow"
    DiscoveryDateFilter.Weekend -> "This weekend"
}

internal fun marketplaceDisplayModeOrder(): List<DiscoveryDisplayMode> =
    listOf(DiscoveryDisplayMode.Map, DiscoveryDisplayMode.List)
