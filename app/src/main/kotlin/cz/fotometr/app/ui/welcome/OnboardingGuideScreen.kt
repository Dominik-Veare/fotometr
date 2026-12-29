package cz.fotometr.app.ui.welcome

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cz.fotometr.app.R
import cz.fotometr.app.ui.icons.FotometrIcons
import cz.fotometr.app.ui.common.Motion
import cz.fotometr.app.ui.common.rememberReduceMotion
import kotlin.math.absoluteValue
import kotlinx.coroutines.launch

private data class GuidePage(
    val icon: ImageVector,
    @param:StringRes val titleRes: Int,
    val bulletRes: List<Int>
)

private val guidePages = listOf(
    GuidePage(
        icon = FotometrIcons.ArScan,
        titleRes = R.string.guide_page1_title,
        bulletRes = listOf(
            R.string.guide_page1_bullet1,
            R.string.guide_page1_bullet2,
            R.string.guide_page1_bullet3
        )
    ),
    GuidePage(
        icon = FotometrIcons.Ruler,
        titleRes = R.string.guide_page2_title,
        bulletRes = listOf(
            R.string.guide_page2_bullet1,
            R.string.guide_page2_bullet2,
            R.string.guide_page2_bullet3
        )
    ),
    GuidePage(
        icon = FotometrIcons.Apartment,
        titleRes = R.string.guide_page3_title,
        bulletRes = listOf(
            R.string.guide_page3_bullet1,
            R.string.guide_page3_bullet2
        )
    )
)

/** First-run three-page guide; also reachable from settings. */
@Composable
fun OnboardingGuideScreen(onFinish: () -> Unit) {
    val pagerState = rememberPagerState(pageCount = { guidePages.size })
    val scope = rememberCoroutineScope()
    val reduceMotion = rememberReduceMotion()
    val isLastPage = pagerState.currentPage == guidePages.lastIndex
    val pageIndicatorDescription =
        stringResource(R.string.guide_page_indicator, pagerState.currentPage + 1, guidePages.size)

    BackHandler(enabled = pagerState.currentPage > 0) {
        scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) { page ->
                GuidePageContent(
                    page = guidePages[page],
                    // Signed distance of this page from the settled position, in pages (0 = centred).
                    pageOffset = {
                        if (reduceMotion) {
                            0f
                        } else {
                            (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                        }
                    }
                )
            }

            // Thumb zone: indicator + actions
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.semantics {
                        contentDescription = pageIndicatorDescription
                    },
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    guidePages.indices.forEach { index ->
                        PageIndicatorDot(pagerState = pagerState, index = index, reduceMotion = reduceMotion)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AnimatedVisibility(
                        visible = !isLastPage,
                        enter = fadeIn(Motion.quick(reduceMotion)) + expandHorizontally(Motion.quick(reduceMotion)),
                        exit = fadeOut(Motion.quick(reduceMotion)) + shrinkHorizontally(Motion.quick(reduceMotion))
                    ) {
                        TextButton(
                            onClick = onFinish,
                            modifier = Modifier
                                .padding(end = 12.dp)
                                .heightIn(min = 56.dp)
                        ) {
                            Text(stringResource(R.string.action_skip), maxLines = 1, softWrap = false)
                        }
                    }
                    Button(
                        onClick = {
                            if (isLastPage) {
                                onFinish()
                            } else {
                                scope.launch {
                                    pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp)
                    ) {
                        AnimatedContent(
                            targetState = isLastPage,
                            transitionSpec = {
                                fadeIn(Motion.quick(reduceMotion)) togetherWith fadeOut(Motion.quick(reduceMotion))
                            },
                            label = "guide_primary_label"
                        ) { last ->
                            Text(
                                text = stringResource(if (last) R.string.guide_start_measuring else R.string.guide_next),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            imageVector = FotometrIcons.Forward,
                            contentDescription = null
                        )
                    }
                }
            }
        }
    }
}

/** Indicator dot whose width and colour follow the pager scroll position continuously. */
@Composable
private fun PageIndicatorDot(pagerState: PagerState, index: Int, reduceMotion: Boolean) {
    val position = if (reduceMotion) {
        pagerState.currentPage.toFloat()
    } else {
        pagerState.currentPage + pagerState.currentPageOffsetFraction
    }
    val selection = (1f - (position - index).absoluteValue).coerceIn(0f, 1f)
    Box(
        modifier = Modifier
            .height(8.dp)
            .width(8.dp + 16.dp * selection)
            .clip(CircleShape)
            .background(
                lerp(
                    MaterialTheme.colorScheme.outlineVariant,
                    MaterialTheme.colorScheme.primary,
                    selection
                )
            )
    )
}

/**
 * @param pageOffset signed distance from the centred position in pages; read only in the draw
 * phase so scrolling the pager does not recompose the page.
 */
@Composable
private fun GuidePageContent(page: GuidePage, pageOffset: () -> Float) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically)
    ) {
        Box(
            modifier = Modifier
                .size(136.dp)
                // Parallax: the icon travels a little further than the page, the text a little less.
                .graphicsLayer {
                    val offset = pageOffset()
                    translationX = -offset * 56.dp.toPx()
                    alpha = 1f - offset.absoluteValue.coerceIn(0f, 1f)
                }
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = page.icon,
                contentDescription = null,
                modifier = Modifier.size(68.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }

        Text(
            text = stringResource(page.titleRes),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.graphicsLayer {
                val offset = pageOffset()
                translationX = -offset * 24.dp.toPx()
                alpha = 1f - offset.absoluteValue.coerceIn(0f, 1f)
            }
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val offset = pageOffset()
                    translationX = offset * 16.dp.toPx()
                    alpha = 1f - offset.absoluteValue.coerceIn(0f, 1f)
                },
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            page.bulletRes.forEach { lineRes ->
                Row(verticalAlignment = Alignment.Top) {
                    Box(
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = stringResource(lineRes),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
