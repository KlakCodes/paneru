package com.klakcodes.paneru.reader

import android.animation.ValueAnimator
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.DisposableEffect
import com.klakcodes.paneru.settings.AppSettings
import com.klakcodes.paneru.settings.scaledMillis
import com.klakcodes.paneru.ui.theme.PaneruColours
import com.klakcodes.paneru.ui.theme.ReaderTheme
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.layout.union
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import com.klakcodes.paneru.R
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.panels.ReadingDirection
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val BarColour = PaneruColours.ReaderBar

/** How long a notice (such as why Edit panels can't open) stays up. */
private const val NOTICE_MILLIS = 3500L

/** How long the zoom must rest before a sharper copy of the screen is drawn. */
private const val SHARPEN_DELAY_MILLIS = 150L

/** Everything one page needs to draw itself, so a page sliding out keeps showing what it showed. */
private data class PageFrame(
    val book: String,
    val pageIndex: Int,
    /** 2 for a pair in two-page view: a different picture from the same page alone. */
    val shownPages: Int,
    val page: Bitmap,
    val pageDetail: Float,
    val focus: PanelRect,
    val spotlight: Boolean,
    val outlines: List<PanelRect>?,
)

/**
 * The reader, always in Paneru's dark palette ([ReaderTheme]). [onBackToLibrary] closes the comic and shows
 * the library folder it's in (from the end-of-comic panel). [settings] are the Settings screen's.
 */
@Composable
fun ReaderScreen(state: ReaderState, viewModel: ReaderViewModel, settings: AppSettings, onBackToLibrary: () -> Unit) {
    ReaderTheme {
        // While a comic is open (Edit panels too), and only then.
        KeepScreenOn(settings.keepScreenOn)
        Reader(state, viewModel, settings, onBackToLibrary)
    }
}

/** Keeps the screen from going off, with the window flag, while this is shown and [enabled]. */
@Composable
private fun KeepScreenOn(enabled: Boolean) {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window, enabled) {
        if (enabled) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}

@Composable
private fun Reader(state: ReaderState, viewModel: ReaderViewModel, settings: AppSettings, onBackToLibrary: () -> Unit) {
    var showControls by remember { mutableStateOf(false) }

    // Full screen while a comic is open, also in Edit panels. The system bars come and go with the controls.
    FullScreenReading(showSystemBars = showControls && state.editor == null)

    // "Edit panels" takes over the screen, with no tap zones or swipes, and handles Back itself.
    val editor = state.editor
    val editPage = state.page
    if (editor != null && editPage != null) {
        EditPanelsScreen(editPage, editor, viewModel)
        return
    }

    // Pinch-to-zoom: UI state only, never saved. It resets when the panel or page changes.
    val scope = rememberCoroutineScope()
    val zoom = remember { ReaderZoom(scope) }
    val pageKey: Any = Triple(state.title, state.pageIndex, state.shownPages)
    // How long the camera glide, page slide and zoom glides take: the chosen speed, or none at all when the
    // system's "remove animations" is on.
    val motion = settings.animationSpeed.durationScale(systemAnimationsOff = !ValueAnimator.areAnimatorsEnabled())
    SideEffect {
        zoom.currentKey = pageKey
        zoom.motionScale = motion
    }

    BackHandler { viewModel.close() }
    // Registered later, so it goes first: Back while zoomed goes back to the normal view.
    BackHandler(enabled = zoom.isZoomed) { zoom.reset() }
    // And the end-of-comic panel, while it's up, before that: Back closes it, leaving the last page.
    BackHandler(enabled = state.end != null) { viewModel.dismissEnd() }
    LaunchedEffect(state.end != null) { if (state.end != null) showControls = false }

    // Gesture handlers outlive recompositions, so they read the latest direction through this.
    val rtl by rememberUpdatedState(state.direction == ReadingDirection.RightToLeft)
    val tapZones by rememberUpdatedState(settings.tapZones)
    val swipeThreshold = with(LocalDensity.current) { 64.dp.toPx() }
    // Where a drag belongs to the system: the Back gesture zones down the sides with gesture navigation,
    // and the edges a swipe brings the hidden system bars in from. Drags starting there don't turn the
    // page or pan; taps there still count.
    val edgeZones by rememberUpdatedState(systemEdgeZones())

    // Once the zoom comes to rest, draw what's on screen again from the full-size page, if that's sharper.
    val latest by rememberUpdatedState(state)
    LaunchedEffect(zoom.restCount) {
        if (zoom.restCount == 0) return@LaunchedEffect
        delay(SHARPEN_DELAY_MILLIS)
        val key = zoom.currentKey ?: return@LaunchedEffect
        val geometry = zoom.geometry ?: return@LaunchedEffect
        val z = zoom.zoom
        if (zoom.owner != key || z.isNone) return@LaunchedEffect
        // Only worth it when the page's pixels are being enlarged and the page has more detail to give.
        if (latest.pageDetail <= 1f || geometry.place(z).scale <= 1f) return@LaunchedEffect
        val area = geometry.visibleArea(z) ?: return@LaunchedEffect
        val bitmap = viewModel.renderSharper(latest.pageIndex, area.rect, area.width, area.height) ?: return@LaunchedEffect
        if (zoom.owner == key && zoom.currentKey == key && !zoom.zoom.isNone) {
            zoom.sharper = SharperArea(key, area.rect, bitmap.asImageBitmap())
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                // Tap the outer thirds to move, the middle to show or hide the controls; swipe to move;
                // pinch, double-tap and (while zoomed) drag to zoom. See readerGestures.
                // In manga mode the left side moves forward, like turning a manga's pages.
                readerGestures(
                    zoom = zoom,
                    swipeThreshold = swipeThreshold,
                    edgeZones = { edgeZones },
                    actions = ReaderGestureActions(
                        onEdgeTap = { right ->
                            zoom.reset() // also when there's nowhere left to go
                            if (tapZones.isForward(right, rtl)) viewModel.next() else viewModel.previous()
                        },
                        onSwipe = { left -> if (left != rtl) viewModel.next() else viewModel.previous() },
                        onMiddleTap = { showControls = !showControls },
                    ),
                )
            },
    ) {
        val page = state.page
        val layout = state.layout
        if (page != null && layout != null) {
            val inPanels = state.mode == ViewMode.Panels && !layout.isFullPage
            val frame = PageFrame(
                book = state.title,
                pageIndex = state.pageIndex,
                shownPages = state.shownPages,
                page = page,
                pageDetail = state.pageDetail,
                focus = if (inPanels) layout.panels[state.panelIndex.coerceIn(layout.panels.indices)] else PanelRect.FullPage,
                spotlight = inPanels,
                outlines = if (state.showOutlines && !layout.isFullPage) layout.panels else null,
            )
            // Moving to another panel or page glides the zoom back to normal, alongside the camera's
            // glide or the page slide, so zoom never carries over.
            LaunchedEffect(pageKey, frame.focus) { zoom.reset() }

            // Each page gets its own PageView, so the camera only glides between panels on the
            // same page. Moving to another page slides the pages sideways instead, and the new
            // page's camera starts on its first panel (or its last, when going back).
            AnimatedContent(
                targetState = frame,
                contentKey = { Triple(it.book, it.pageIndex, it.shownPages) },
                transitionSpec = {
                    val forward = targetState.pageIndex >= initialState.pageIndex
                    // The new page comes from the side the reader is heading towards:
                    // the right in Western comics, the left in manga.
                    val fromRight = forward != rtl
                    val spec = tween<IntOffset>(durationMillis = scaledMillis(300, motion), easing = FastOutSlowInEasing)
                    slideInHorizontally(spec) { width -> if (fromRight) width else -width } togetherWith
                        slideOutHorizontally(spec) { width -> if (fromRight) -width else width }
                },
                label = "page turn",
                modifier = Modifier.fillMaxSize(),
            ) { f ->
                val image = remember(f.page) { f.page.asImageBitmap() }
                val key: Any = Triple(f.book, f.pageIndex, f.shownPages)
                PageView(
                    page = image,
                    focus = f.focus,
                    spotlight = f.spotlight,
                    outlines = f.outlines,
                    modifier = Modifier.fillMaxSize(),
                    // Only the page the zoom belongs to is zoomed: a page sliding in starts at its normal view.
                    zoom = zoom.zoomFor(key),
                    maxScale = Zoom.MAX_SOURCE_MAGNIFICATION * f.pageDetail,
                    sharper = zoom.sharper?.takeIf { it.pageKey == key },
                    motionScale = motion,
                    onGeometry = { zoom.reportGeometry(key, it) },
                )
            }
        }


        if (state.loading && page == null) {
            CircularProgressIndicator(Modifier.align(Alignment.Center))
        }

        AnimatedVisibility(showControls, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) {
            TopBar(state.title, onBack = viewModel::close)
        }
        AnimatedVisibility(showControls, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            BottomBar(state, viewModel)
        }
        // A spread shown whole on an upright phone: suggest turning it, once per comic. It goes with the page.
        val portrait = LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT
        val wholeSpread = state.wideSpread && (state.mode == ViewMode.Page || state.layout?.isFullPage == true)
        val wantsHint = wholeSpread && portrait && !state.spreadHinted && state.end == null
        var hintFor by remember { mutableStateOf<Any?>(null) }
        LaunchedEffect(wantsHint, pageKey) {
            if (wantsHint) {
                hintFor = pageKey
                viewModel.spreadHintShown()
            }
        }
        AnimatedVisibility(
            hintFor == pageKey && !showControls,
            Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            SpreadHint(onDismiss = { hintFor = null })
        }

        state.notice?.let { notice ->
            LaunchedEffect(notice) {
                delay(NOTICE_MILLIS)
                viewModel.clearNotice()
            }
            Text(
                notice,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp)
                    .background(BarColour, MaterialTheme.shapes.medium)
                    .padding(16.dp),
            )
        }

        state.error?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(BarColour, MaterialTheme.shapes.medium)
                    .padding(16.dp),
            )
        }

        // Kept while fading out, after the state has let go of it.
        var shownEnd by remember { mutableStateOf<EndOfComic?>(null) }
        LaunchedEffect(state.end) { state.end?.let { shownEnd = it } }
        AnimatedVisibility(state.end != null, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) {
            shownEnd?.let { end ->
                EndPanel(
                    title = state.title,
                    end = end,
                    loadCover = viewModel::cover,
                    onReadNext = viewModel::readNext,
                    onBackToLibrary = onBackToLibrary,
                    onDismiss = viewModel::dismissEnd,
                )
            }
        }
    }
}

/** "Turn your phone for this spread", with a button to close it. */
@Composable
private fun SpreadHint(onDismiss: () -> Unit) {
    Row(
        Modifier
            .windowInsetsPadding(WindowInsets.controlsOverPage.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(16.dp)
            .background(BarColour, MaterialTheme.shapes.large)
            .swallowTaps()
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_screen_rotation), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(
            "Turn your phone for this spread",
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(start = 12.dp),
        )
        IconButton(onClick = onDismiss) {
            Icon(painterResource(R.drawable.ic_close), contentDescription = "Close hint", tint = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun TopBar(title: String, onBack: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(BarColour)
            .swallowTaps()
            .windowInsetsPadding(WindowInsets.controlsOverPage.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Close comic", tint = MaterialTheme.colorScheme.onSurface)
        }
        Text(title, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BottomBar(state: ReaderState, viewModel: ReaderViewModel) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(BarColour)
            .swallowTaps()
            .windowInsetsPadding(WindowInsets.controlsOverPage.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        val edited = state.layout?.isEdited == true
        val panelText = when {
            state.layout?.isFullPage == true -> " · full page"
            state.mode == ViewMode.Panels -> " · panel ${state.panelIndex + 1} of ${state.panelCount}"
            edited -> " · ${state.panelCount} panels"
            else -> " · ${state.panelCount} panels found"
        }
        val editedText = if (edited) " · edited" else ""
        val pagesText = if (state.shownPages > 1) "Pages ${state.pageIndex + 1}–${state.pageIndex + state.shownPages}" else "Page ${state.pageIndex + 1}"
        Text("$pagesText of ${state.pageCount}$panelText$editedText", color = MaterialTheme.colorScheme.onSurface)

        if (state.pageCount > 1) {
            // Track the thumb while dragging and only load the page when the finger lifts.
            var dragging by remember { mutableStateOf(false) }
            var position by remember { mutableFloatStateOf(0f) }
            val shown = if (dragging) position else state.pageIndex.toFloat()
            Slider(
                value = shown,
                onValueChange = { dragging = true; position = it },
                onValueChangeFinished = { dragging = false; viewModel.jumpToPage(position.roundToInt()) },
                valueRange = 0f..(state.pageCount - 1).toFloat(),
                steps = (state.pageCount - 2).coerceIn(0, 200),
            )
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = state.mode == ViewMode.Panels,
                onClick = viewModel::toggleMode,
                label = { Text("Panel by panel") },
            )
            FilterChip(
                selected = state.direction == ReadingDirection.RightToLeft,
                onClick = viewModel::toggleDirection,
                label = { Text("Manga (right to left)") },
            )
            FilterChip(
                selected = state.twoPage,
                onClick = viewModel::toggleTwoPage,
                label = { Text("Two-page view") },
            )
            if (state.twoPage) {
                AssistChip(onClick = viewModel::toggleShift, label = { Text("Shift pairing by one page") })
            }
            FilterChip(
                selected = state.showOutlines,
                onClick = viewModel::toggleOutlines,
                label = { Text("Show detected panels") },
            )
            AssistChip(
                onClick = viewModel::startEditing,
                enabled = state.page != null && !state.loading,
                label = { Text("Edit panels") },
                leadingIcon = {
                    Icon(
                        painterResource(R.drawable.ic_edit),
                        contentDescription = null,
                        modifier = Modifier.size(AssistChipDefaults.IconSize),
                    )
                },
            )
        }
    }
}

/** Stops taps on empty parts of a bar from reaching the page underneath and turning it. */
private fun Modifier.swallowTaps() = pointerInput(Unit) { detectTapGestures { } }

/** The system's edge zones in pixels: its gesture insets, and where the system bars are (even when hidden). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun systemEdgeZones(): EdgeInsets {
    val insets = WindowInsets.systemGestures.union(WindowInsets.systemBarsIgnoringVisibility)
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    return EdgeInsets(
        left = insets.getLeft(density, direction).toFloat(),
        top = insets.getTop(density).toFloat(),
        right = insets.getRight(density, direction).toFloat(),
        bottom = insets.getBottom(density).toFloat(),
    )
}

/**
 * Shown over the last page after going forward past it: the comic is finished, what to read next (the next
 * comic in its folder, by name), and the way back to the library. Tapping outside closes it.
 */
@Composable
private fun EndPanel(
    title: String,
    end: EndOfComic,
    loadCover: suspend (String) -> ImageBitmap?,
    onReadNext: () -> Unit,
    onBackToLibrary: () -> Unit,
    onDismiss: () -> Unit,
) {
    val dismiss by rememberUpdatedState(onDismiss)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            // Every gesture on the dimmed page is the panel's: a tap closes it, and nothing reaches the page.
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    val up = waitForUpOrCancellation()
                    if (up != null) {
                        up.consume()
                        dismiss()
                    }
                }
            }
            .windowInsetsPadding(WindowInsets.controlsOverPage)
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .widthIn(max = 400.dp)
                .fillMaxWidth()
                .background(BarColour, MaterialTheme.shapes.large)
                .swallowTaps()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column {
                Text("Finished", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                Text(
                    title,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleLarge,
                    fontStyle = FontStyle.Italic,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            end.next?.let { next ->
                val cover by produceState<ImageBitmap?>(null, next.bookId) { value = loadCover(next.bookId) }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(onClickLabel = "Read next", onClick = onReadNext)
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .width(56.dp)
                            .aspectRatio(2f / 3f)
                            .clip(MaterialTheme.shapes.extraSmall)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    ) {
                        cover?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                    }
                    Column(Modifier.weight(1f).padding(start = 16.dp)) {
                        Text("Read next", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                        Text(
                            next.title,
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.titleMedium,
                            fontStyle = FontStyle.Italic,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            OutlinedButton(onClick = onBackToLibrary, modifier = Modifier.fillMaxWidth()) {
                Text("Back to library")
            }
        }
    }
}
