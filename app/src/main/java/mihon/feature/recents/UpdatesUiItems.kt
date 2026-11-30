// Adapted from https://github.com/mihonapp/mihon/pull/3617
// Copyright NGB-Was-Taken, Apache-2.0
package mihon.feature.recents

import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.manga.components.ChapterDownloadAction
import eu.kanade.presentation.manga.components.ChapterDownloadIndicator
import eu.kanade.presentation.manga.components.DotSeparatorText
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.updates.UpdatesUiModel
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.ui.updates.UpdatesItem
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.roundedfilled.Bookmark
import mihon.icons.materialsymbols.roundedfilled.Circle
import tachiyomi.domain.updates.model.UpdatesWithRelations
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.DISABLED_ALPHA
import tachiyomi.presentation.core.components.material.SECONDARY_ALPHA
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.selectedBackground

@Composable
fun UpdatesUiItem(
    update: UpdatesWithRelations,
    selected: Boolean,
    readProgress: String?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onClickCover: (() -> Unit)?,
    onDownloadChapter: ((ChapterDownloadAction) -> Unit)?,
    // Download Indicator
    downloadStateProvider: () -> Download.State,
    downloadProgressProvider: () -> Int,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val textAlpha = if (update.read) DISABLED_ALPHA else 1f

    Row(
        modifier = modifier
            .fillMaxWidth()
            .selectedBackground(selected)
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    onLongClick()
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                },
            )
            .padding(horizontal = MaterialTheme.padding.medium, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MangaCover.Book(
            modifier = Modifier.width(36.dp),
            data = update.coverData,
            onClick = onClickCover,
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp),
        ) {
            Text(
                text = update.mangaTitle,
                maxLines = 1,
                style = MaterialTheme.typography.bodyMedium,
                color = LocalContentColor.current.copy(alpha = textAlpha),
                overflow = TextOverflow.Ellipsis,
            )

            ChapterLine(
                update = update,
                readProgress = readProgress,
                textAlpha = textAlpha,
            )
        }

        ChapterDownloadIndicator(
            enabled = onDownloadChapter != null,
            modifier = Modifier.padding(start = 4.dp),
            downloadStateProvider = downloadStateProvider,
            downloadProgressProvider = downloadProgressProvider,
            onClick = { onDownloadChapter?.invoke(it) },
        )
    }
}

@Composable
fun GroupedUpdatesUiItem(
    modifier: Modifier = Modifier,
    updateModelItems: List<UpdatesUiModel.Item>,
    selectionMode: Boolean,
    onUpdateSelected: (UpdatesItem, Boolean, Boolean) -> Unit,
    onClickCover: (() -> Unit)?,
    onClickUpdate: (UpdatesItem) -> Unit,
    onDownloadChapter: (List<UpdatesItem>, ChapterDownloadAction) -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val textAlpha = if (updateModelItems.all { it.item.update.read }) DISABLED_ALPHA else 1f

    var expanded by rememberSaveable { mutableStateOf(false) }
    val firstItem = updateModelItems.first().item
    val firstUpdate = firstItem.update
    val remainingItems = updateModelItems.drop(1)
    val isExpandable = remainingItems.size > 1

    val chapterItem: @Composable (UpdatesUiModel.Item) -> Unit = { modelItem ->
        val item = modelItem.item
        GroupedChapterItem(
            update = item.update,
            selected = item.selected,
            readProgress = item.update.lastPageRead.takeIf { !item.update.read && it > 0L }
                ?.let { stringResource(MR.strings.chapter_progress, it + 1) },
            onClick = {
                when {
                    selectionMode -> onUpdateSelected(item, !item.selected, false)
                    else -> onClickUpdate(item)
                }
            },
            onLongClick = { onUpdateSelected(item, !item.selected, true) },
            onDownloadChapter = { action: ChapterDownloadAction ->
                onDownloadChapter(listOf(item), action)
            }.takeIf { !selectionMode },
            downloadStateProvider = item.downloadStateProvider,
            downloadProgressProvider = item.downloadProgressProvider,
        )
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = { if (isExpandable) expanded = !expanded },
                    onLongClick = {
                        updateModelItems.forEach {
                            onUpdateSelected(it.item, !it.item.selected, true)
                        }
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        if (isExpandable) expanded = true
                    },
                )
                .padding(horizontal = MaterialTheme.padding.medium, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MangaCover.Book(
                modifier = Modifier.width(36.dp),
                data = firstUpdate.coverData,
                onClick = onClickCover,
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp),
            ) {
                Text(
                    text = firstUpdate.mangaTitle,
                    maxLines = 1,
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalContentColor.current.copy(alpha = textAlpha),
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(MR.strings.new_chapters_count, updateModelItems.size),
                    maxLines = 1,
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalContentColor.current.copy(alpha = textAlpha.coerceAtMost(SECONDARY_ALPHA)),
                )
            }
            if (isExpandable) {
                val painter = rememberAnimatedVectorPainter(
                    AnimatedImageVector.animatedVectorResource(R.drawable.animated_caret_flip),
                    !expanded,
                )
                Icon(
                    painter = painter,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    contentDescription = stringResource(
                        if (expanded) MR.strings.action_collapse else MR.strings.action_expand,
                    ),
                )
            }
        }

        chapterItem(updateModelItems.first())
        if (expanded || !isExpandable) {
            remainingItems.forEach { chapterItem(it) }
        }
    }
}

@Composable
private fun ChapterLine(
    update: UpdatesWithRelations,
    readProgress: String?,
    textAlpha: Float,
    modifier: Modifier = Modifier,
) {
    val secondaryTextAlpha = textAlpha.coerceAtMost(SECONDARY_ALPHA)

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        var textHeight by remember { mutableIntStateOf(0) }
        if (!update.read) {
            Icon(
                imageVector = MaterialSymbols.RoundedFilled.Circle,
                contentDescription = stringResource(MR.strings.unread),
                modifier = Modifier
                    .height(8.dp)
                    .padding(end = 4.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        if (update.bookmark) {
            Icon(
                imageVector = MaterialSymbols.RoundedFilled.Bookmark,
                contentDescription = stringResource(MR.strings.action_filter_bookmarked),
                modifier = Modifier.sizeIn(
                    maxHeight = with(LocalDensity.current) { textHeight.toDp() - 2.dp },
                ),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(2.dp))
        }
        Text(
            text = update.chapterName,
            maxLines = 1,
            style = MaterialTheme.typography.bodySmall,
            color = LocalContentColor.current.copy(alpha = textAlpha),
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { textHeight = it.size.height },
            modifier = Modifier.weight(weight = 1f, fill = false),
        )
        if (readProgress != null) {
            DotSeparatorText(modifier = Modifier.alpha(secondaryTextAlpha))
            Text(
                text = readProgress,
                maxLines = 1,
                style = MaterialTheme.typography.bodySmall,
                color = LocalContentColor.current.copy(alpha = DISABLED_ALPHA),
                overflow = TextOverflow.Ellipsis,
            )
        }
        update.scanlator?.let {
            DotSeparatorText(modifier = Modifier.alpha(secondaryTextAlpha))
            Text(
                text = it,
                maxLines = 1,
                style = MaterialTheme.typography.bodySmall,
                color = LocalContentColor.current.copy(alpha = secondaryTextAlpha),
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun GroupedChapterItem(
    update: UpdatesWithRelations,
    selected: Boolean,
    readProgress: String?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDownloadChapter: ((ChapterDownloadAction) -> Unit)?,
    // Download Indicator
    downloadStateProvider: () -> Download.State,
    downloadProgressProvider: () -> Int,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val textAlpha = if (update.read) DISABLED_ALPHA else 1f

    Row(
        modifier = modifier
            .fillMaxWidth()
            .selectedBackground(selected)
            .combinedClickable(
                onClick = onClick,
                onLongClick = {
                    onLongClick()
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                },
            )
            .padding(start = 48.dp, end = MaterialTheme.padding.medium, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChapterLine(
            update = update,
            readProgress = readProgress,
            textAlpha = textAlpha,
            modifier = Modifier.weight(1f),
        )
        ChapterDownloadIndicator(
            enabled = onDownloadChapter != null,
            modifier = Modifier.padding(start = 4.dp),
            downloadStateProvider = downloadStateProvider,
            downloadProgressProvider = downloadProgressProvider,
            onClick = { onDownloadChapter?.invoke(it) },
        )
    }
}
