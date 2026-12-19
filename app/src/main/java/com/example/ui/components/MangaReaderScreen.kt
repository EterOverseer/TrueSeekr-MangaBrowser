package com.example.ui.components

import android.app.Activity
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.ViewDay
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.R
import com.example.manga.CbzChapterItem
import com.example.manga.MangaReaderUiState
import com.example.manga.ReaderMode
import com.example.manga.ReaderPageItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun MangaReaderScreen(
    state: MangaReaderUiState,
    onClose: () -> Unit,
    onPageChanged: (Int) -> Unit,
    onSetReaderMode: (ReaderMode) -> Unit,
    onToggleRightToLeft: () -> Unit,
    onToggleFullscreen: (Boolean) -> Unit,
    onOpenNextChapter: () -> Unit,
    onEditChapterInfo: (CbzChapterItem) -> Unit,
) {
    BackHandler {
        onClose()
    }

    val view = LocalView.current
    val showHud = !state.isFullscreen

    // Sync system bars with fullscreen state and always restore on exit
    DisposableEffect(view, state.isFullscreen) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (controller != null) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (state.isFullscreen) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    val bitmapCache = remember(state.session?.chapter?.documentUri) {
        object : LruCache<Int, ImageBitmap>(8) {}
    }

    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var zoomScale by remember(state.session?.chapter?.documentUri) { mutableFloatStateOf(1f) }
    var panOffset by remember(state.session?.chapter?.documentUri) { mutableStateOf(Offset.Zero) }
    val scope = rememberCoroutineScope()

    fun clampOffset(raw: Offset, scale: Float): Offset {
        if (scale <= 1.01f || viewportSize.width == 0 || viewportSize.height == 0) {
            return Offset.Zero
        }
        val maxX = ((viewportSize.width * (scale - 1f)) / 2f).coerceAtLeast(0f)
        val maxY = ((viewportSize.height * (scale - 1f)) / 2f).coerceAtLeast(0f)
        return Offset(
            x = raw.x.coerceIn(-maxX, maxX),
            y = raw.y.coerceIn(-maxY, maxY),
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { viewportSize = it }
            .testTag("manga_reader_root"),
    ) {
        when {
            state.isLoading -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.reader_loading),
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.White,
                        )
                    }
                }
            }

            state.errorMessage != null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = state.errorMessage,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Button(onClick = onClose) {
                            Text(stringResource(R.string.reader_back_to_library))
                        }
                    }
                }
            }

            state.session != null -> {
                val session = state.session
                val pages = session.pages
                val listState = rememberLazyListState(
                    initialFirstVisibleItemIndex = state.initialPageIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0)),
                )
                val pagerState = rememberPagerState(
                    initialPage = state.initialPageIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0)),
                    pageCount = { pages.size + 1 },
                )

                // Keep initial scroll/pager index synced when switching modes or chapters
                LaunchedEffect(session.chapter.documentUri, state.readerMode) {
                    val target = state.initialPageIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                    if (state.readerMode == ReaderMode.VERTICAL_SCROLL) {
                        listState.scrollToItem(target)
                    } else {
                        pagerState.scrollToPage(target)
                    }
                }

                // Observe visible page index for saving progress
                LaunchedEffect(listState, state.readerMode, session.chapter.documentUri) {
                    if (state.readerMode == ReaderMode.VERTICAL_SCROLL) {
                        snapshotFlow {
                            val first = listState.firstVisibleItemIndex
                            val layoutInfo = listState.layoutInfo
                            val lastItem = layoutInfo.visibleItemsInfo.lastOrNull()
                            if (lastItem != null && lastItem.index == pages.lastIndex && !listState.canScrollForward) {
                                pages.lastIndex
                            } else {
                                first.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                            }
                        }
                            .distinctUntilChanged()
                            .collect { idx -> onPageChanged(idx) }
                    }
                }

                LaunchedEffect(pagerState, state.readerMode, session.chapter.documentUri) {
                    if (state.readerMode == ReaderMode.PAGE_BY_PAGE) {
                        snapshotFlow {
                            pagerState.currentPage.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                        }
                            .distinctUntilChanged()
                            .collect { idx ->
                                zoomScale = 1f
                                panOffset = Offset.Zero
                                onPageChanged(idx)
                            }
                    }
                }

                // Zoom + tap gesture container around content viewport
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(state.readerMode, state.rightToLeft, pages.size) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (zoomScale > 1.05f) {
                                        zoomScale = 1f
                                        panOffset = Offset.Zero
                                    } else {
                                        zoomScale = 2.2f
                                        panOffset = Offset.Zero
                                    }
                                },
                                onTap = { tapOffset ->
                                    if (state.readerMode == ReaderMode.PAGE_BY_PAGE &&
                                        zoomScale <= 1.05f &&
                                        viewportSize.width > 0
                                    ) {
                                        val xFrac = tapOffset.x / viewportSize.width.toFloat()
                                        if (xFrac < 0.25f) {
                                            val targetPage = if (state.rightToLeft) {
                                                (pagerState.currentPage + 1).coerceAtMost(pages.size)
                                            } else {
                                                (pagerState.currentPage - 1).coerceAtLeast(0)
                                            }
                                            scope.launch { pagerState.animateScrollToPage(targetPage) }
                                            return@detectTapGestures
                                        } else if (xFrac > 0.75f) {
                                            val targetPage = if (state.rightToLeft) {
                                                (pagerState.currentPage - 1).coerceAtLeast(0)
                                            } else {
                                                (pagerState.currentPage + 1).coerceAtMost(pages.size)
                                            }
                                            scope.launch { pagerState.animateScrollToPage(targetPage) }
                                            return@detectTapGestures
                                        }
                                    }
                                    onToggleFullscreen(!state.isFullscreen)
                                },
                            )
                        }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                do {
                                    val event = awaitPointerEvent()
                                    val pressedCount = event.changes.count { it.pressed }
                                    if (pressedCount >= 2) {
                                        val zoomChange = event.calculateZoom()
                                        val panChange = event.calculatePan()
                                        val nextScale = (zoomScale * zoomChange).coerceIn(1f, 4f)
                                        zoomScale = nextScale
                                        panOffset = clampOffset(panOffset + panChange, nextScale)
                                        event.changes.forEach { it.consume() }
                                    } else if (pressedCount == 1 && zoomScale > 1.03f) {
                                        val panChange = event.calculatePan()
                                        if (panChange != Offset.Zero) {
                                            panOffset = clampOffset(panOffset + panChange, zoomScale)
                                            event.changes.forEach { it.consume() }
                                        }
                                    }
                                } while (event.changes.any { it.pressed })
                            }
                        }
                        .graphicsLayer {
                            scaleX = zoomScale
                            scaleY = zoomScale
                            translationX = panOffset.x
                            translationY = panOffset.y
                        },
                ) {
                    if (state.readerMode == ReaderMode.VERTICAL_SCROLL) {
                        LazyColumn(
                            state = listState,
                            userScrollEnabled = zoomScale <= 1.03f,
                            contentPadding = PaddingValues(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("reader_vertical_list"),
                        ) {
                            items(pages, key = { it.index }) { page ->
                                ReaderPageBitmapImage(
                                    page = page,
                                    cache = bitmapCache,
                                    contentScale = ContentScale.FillWidth,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(
                                            (page.width.toFloat() / page.height.coerceAtLeast(1).toFloat())
                                                .coerceIn(0.25f, 3.0f),
                                        ),
                                )
                            }

                            item(key = "chapter_end_card") {
                                EndOfChapterFooterCard(
                                    nextChapter = state.nextChapter,
                                    onOpenNextChapter = onOpenNextChapter,
                                    onBackToLibrary = onClose,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                )
                            }
                        }
                    } else {
                        HorizontalPager(
                            state = pagerState,
                            reverseLayout = state.rightToLeft,
                            userScrollEnabled = zoomScale <= 1.03f,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("reader_horizontal_pager"),
                        ) { pageIdx ->
                            if (pageIdx < pages.size) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    ReaderPageBitmapImage(
                                        page = pages[pageIdx],
                                        cache = bitmapCache,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(24.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    EndOfChapterFooterCard(
                                        nextChapter = state.nextChapter,
                                        onOpenNextChapter = onOpenNextChapter,
                                        onBackToLibrary = onClose,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }
                }

                // Compact floating page pill even in fullscreen
                if (state.isFullscreen) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp),
                    ) {
                        Text(
                            text = "${state.currentPageIndex + 1} / ${pages.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }

                // Top HUD
                AnimatedVisibility(
                    visible = showHud,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.TopCenter),
                ) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.82f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = onClose,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("reader_close_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = stringResource(R.string.action_back),
                                    tint = Color.White,
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                val seriesTitle = session.comicInfo?.series?.ifBlank { null }
                                    ?: session.chapter.seriesFolder.ifBlank { session.chapter.fileName }
                                Text(
                                    text = seriesTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = session.chapter.displayTitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White.copy(alpha = 0.78f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (session.chapter.isCbz) {
                                IconButton(
                                    onClick = { onEditChapterInfo(session.chapter) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("reader_edit_info_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = stringResource(R.string.library_edit_info),
                                        tint = Color.White,
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onToggleFullscreen(true) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("reader_fullscreen_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Fullscreen,
                                    contentDescription = stringResource(R.string.reader_fullscreen),
                                    tint = Color.White,
                                )
                            }
                        }
                    }
                }

                // Bottom HUD
                AnimatedVisibility(
                    visible = showHud,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.85f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.reader_page_indicator,
                                        state.currentPageIndex + 1,
                                        pages.size,
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White,
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                if (pages.size > 1) {
                                    Slider(
                                        value = state.currentPageIndex.toFloat(),
                                        onValueChange = { raw ->
                                            val idx = raw.toInt().coerceIn(0, pages.lastIndex)
                                            scope.launch {
                                                if (state.readerMode == ReaderMode.VERTICAL_SCROLL) {
                                                    listState.scrollToItem(idx)
                                                } else {
                                                    pagerState.scrollToPage(idx)
                                                }
                                            }
                                            onPageChanged(idx)
                                        },
                                        valueRange = 0f..pages.lastIndex.toFloat(),
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                FilterChip(
                                    selected = state.readerMode == ReaderMode.VERTICAL_SCROLL,
                                    onClick = { onSetReaderMode(ReaderMode.VERTICAL_SCROLL) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.ViewDay,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    label = { Text(stringResource(R.string.reader_mode_vertical)) },
                                    modifier = Modifier.testTag("reader_mode_vertical"),
                                )

                                FilterChip(
                                    selected = state.readerMode == ReaderMode.PAGE_BY_PAGE,
                                    onClick = { onSetReaderMode(ReaderMode.PAGE_BY_PAGE) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    label = { Text(stringResource(R.string.reader_mode_paged)) },
                                    modifier = Modifier.testTag("reader_mode_paged"),
                                )

                                FilterChip(
                                    selected = state.rightToLeft,
                                    onClick = onToggleRightToLeft,
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.SwapHoriz,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    label = {
                                        Text(
                                            stringResource(
                                                if (state.rightToLeft) R.string.reader_dir_rtl
                                                else R.string.reader_dir_ltr,
                                            ),
                                        )
                                    },
                                    modifier = Modifier.testTag("reader_direction_toggle"),
                                )

                                if (zoomScale > 1.05f) {
                                    OutlinedButton(
                                        onClick = {
                                            zoomScale = 1f
                                            panOffset = Offset.Zero
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.FullscreenExit,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(stringResource(R.string.reader_reset_zoom))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderPageBitmapImage(
    page: ReaderPageItem,
    cache: LruCache<Int, ImageBitmap>,
    contentScale: ContentScale,
    modifier: Modifier = Modifier,
) {
    val cached = cache.get(page.index)
    val bitmap by produceState<ImageBitmap?>(
        initialValue = cached,
        key1 = page.file.absolutePath,
    ) {
        if (value == null) {
            val loaded = withContext(Dispatchers.IO) {
                decodeReaderBitmap(page.file, maxDimPx = 2600)
            }
            if (loaded != null) {
                cache.put(page.index, loaded)
            }
            value = loaded
        }
    }

    if (bitmap != null) {
        Image(
            bitmap = bitmap!!,
            contentDescription = stringResource(R.string.reader_page_cd, page.index + 1),
            contentScale = contentScale,
            modifier = modifier,
        )
    } else {
        Box(
            modifier = modifier.background(Color(0xFF141418)),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
        }
    }
}

@Composable
private fun EndOfChapterFooterCard(
    nextChapter: CbzChapterItem?,
    onOpenNextChapter: () -> Unit,
    onBackToLibrary: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = if (nextChapter != null) {
                    stringResource(R.string.reader_end_of_chapter)
                } else {
                    stringResource(R.string.reader_end_no_next)
                },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )

            if (nextChapter != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = nextChapter.displayTitle,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(14.dp))
                Button(
                    onClick = onOpenNextChapter,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("reader_next_chapter_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.reader_next_chapter_button))
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onBackToLibrary,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text(stringResource(R.string.reader_back_to_library))
            }
        }
    }
}

private fun decodeReaderBitmap(file: File, maxDimPx: Int): ImageBitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var inSampleSize = 1
        while (bounds.outWidth / inSampleSize > maxDimPx ||
            bounds.outHeight / inSampleSize > maxDimPx
        ) {
            inSampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
        }
        BitmapFactory.decodeFile(file.absolutePath, opts)?.asImageBitmap()
    } catch (_: Throwable) {
        null
    }
}
