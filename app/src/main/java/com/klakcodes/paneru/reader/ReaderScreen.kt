package com.klakcodes.paneru.reader

import androidx.activity.compose.BackHandler
import android.graphics.Bitmap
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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import com.klakcodes.paneru.R
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.panels.ReadingDirection
import kotlin.math.abs
import kotlin.math.roundToInt

private val BarColour = Color(0xE6141218)

/** Everything one page needs to draw itself, so a page sliding out keeps showing what it showed. */
private data class PageFrame(
    val book: String,
    val pageIndex: Int,
    val page: Bitmap,
    val focus: PanelRect,
    val spotlight: Boolean,
    val outlines: List<PanelRect>?,
)

@Composable
fun ReaderScreen(state: ReaderState, viewModel: ReaderViewModel) {
    var showControls by remember { mutableStateOf(false) }

    // "Edit panels" takes over the screen, with no tap zones or swipes, and handles Back itself.
    val editor = state.editor
    val editPage = state.page
    if (editor != null && editPage != null) {
        EditPanelsScreen(editPage, editor, viewModel)
        return
    }

    BackHandler { viewModel.close() }

    // Gesture handlers outlive recompositions, so they read the latest direction through this.
    val rtl by rememberUpdatedState(state.direction == ReadingDirection.RightToLeft)
    val swipeThreshold = with(LocalDensity.current) { 64.dp.toPx() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                // Tap the outer thirds to move, the middle to show or hide the controls.
                // In manga mode the left side moves forward, like turning a manga's pages.
                detectTapGestures { tap ->
                    val x = tap.x / size.width
                    when {
                        x < 0.3f -> if (rtl) viewModel.next() else viewModel.previous()
                        x > 0.7f -> if (rtl) viewModel.previous() else viewModel.next()
                        else -> showControls = !showControls
                    }
                }
            }
            .pointerInput(Unit) {
                var dragged = 0f
                detectHorizontalDragGestures(
                    onDragStart = { dragged = 0f },
                    onHorizontalDrag = { _, dx -> dragged += dx },
                    onDragEnd = {
                        if (abs(dragged) > swipeThreshold) {
                            val swipedLeft = dragged < 0
                            if (swipedLeft != rtl) viewModel.next() else viewModel.previous()
                        }
                    },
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
                page = page,
                focus = if (inPanels) layout.panels[state.panelIndex.coerceIn(layout.panels.indices)] else PanelRect.FullPage,
                spotlight = inPanels,
                outlines = if (state.showOutlines && !layout.isFullPage) layout.panels else null,
            )
            // Each page gets its own PageView, so the camera only glides between panels on the
            // same page. Moving to another page slides the pages sideways instead, and the new
            // page's camera starts on its first panel (or its last, when going back).
            AnimatedContent(
                targetState = frame,
                contentKey = { it.book to it.pageIndex },
                transitionSpec = {
                    val forward = targetState.pageIndex >= initialState.pageIndex
                    // The new page comes from the side the reader is heading towards:
                    // the right in Western comics, the left in manga.
                    val fromRight = forward != rtl
                    val spec = tween<IntOffset>(durationMillis = 300, easing = FastOutSlowInEasing)
                    slideInHorizontally(spec) { width -> if (fromRight) width else -width } togetherWith
                        slideOutHorizontally(spec) { width -> if (fromRight) -width else width }
                },
                label = "page turn",
                modifier = Modifier.fillMaxSize(),
            ) { f ->
                val image = remember(f.page) { f.page.asImageBitmap() }
                PageView(
                    page = image,
                    focus = f.focus,
                    spotlight = f.spotlight,
                    outlines = f.outlines,
                    modifier = Modifier.fillMaxSize(),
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
        state.error?.let {
            Text(
                it,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(BarColour, MaterialTheme.shapes.medium)
                    .padding(16.dp),
            )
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
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Close comic", tint = Color.White)
        }
        Text(title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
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
        Text("Page ${state.pageIndex + 1} of ${state.pageCount}$panelText$editedText", color = Color.White)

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
