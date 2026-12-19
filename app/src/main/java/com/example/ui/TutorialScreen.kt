package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.AccentBlue
import com.example.ui.theme.AmoledBlack
import com.example.ui.theme.CharcoalSurface
import com.example.ui.theme.MutedGray
import com.example.ui.theme.PureWhite
import com.example.ui.theme.SolidDivider
import com.example.ui.theme.SubtleGray
import kotlinx.coroutines.launch

private data class TutorialSlide(
    val titleRes: Int,
    val descRes: Int,
    val index: Int,
)

private val tutorialSlides = listOf(
    TutorialSlide(R.string.tutorial_slide1_title, R.string.tutorial_slide1_desc, 0),
    TutorialSlide(R.string.tutorial_slide2_title, R.string.tutorial_slide2_desc, 1),
    TutorialSlide(R.string.tutorial_slide3_title, R.string.tutorial_slide3_desc, 2),
    TutorialSlide(R.string.tutorial_slide4_title, R.string.tutorial_slide4_desc, 3),
)

@Composable
fun TutorialScreen(
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)

    val pagerState = rememberPagerState(pageCount = { tutorialSlides.size })
    val scope = rememberCoroutineScope()
    val isLastSlide = pagerState.currentPage == tutorialSlides.lastIndex

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .statusBarsPadding()
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier.testTag("tutorial_back_button"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = PureWhite,
                )
            }

            if (!isLastSlide) {
                TextButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("tutorial_skip_button"),
                ) {
                    Text(
                        text = stringResource(R.string.tutorial_skip),
                        color = MutedGray,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            } else {
                Spacer(modifier = Modifier.width(48.dp))
            }
        }

        // 4-slide horizontally swipeable carousel
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("tutorial_pager"),
        ) { page ->
            val slide = tutorialSlides[page]
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    modifier = Modifier
                        .widthIn(max = 320.dp)
                        .fillMaxWidth()
                        .height(340.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(CharcoalSurface)
                        .border(1.dp, SolidDivider, RoundedCornerShape(24.dp))
                        .padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when (slide.index) {
                        0 -> PartialTutorialIllustration()
                        1 -> FullScreenTutorialIllustration()
                        2 -> ScrollingTutorialIllustration()
                        else -> DragDeleteTutorialIllustration()
                    }
                }

                Spacer(modifier = Modifier.height(36.dp))

                Text(
                    text = stringResource(slide.titleRes),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = PureWhite,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = stringResource(slide.descRes),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MutedGray,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 340.dp),
                )
            }
        }

        // 4 pagination dots
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(vertical = 24.dp),
        ) {
            repeat(tutorialSlides.size) { index ->
                val isSelected = pagerState.currentPage == index
                val dotWidth by animateDpAsState(
                    targetValue = if (isSelected) 24.dp else 8.dp,
                    label = "dot_width_$index",
                )
                val dotColor by animateColorAsState(
                    targetValue = if (isSelected) AccentBlue else SubtleGray,
                    label = "dot_color_$index",
                )
                Box(
                    modifier = Modifier
                        .size(width = dotWidth, height = 8.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }
        }

        // Primary action button (Next / Done)
        Button(
            onClick = {
                if (isLastSlide) {
                    onClose()
                } else {
                    scope.launch {
                        pagerState.animateScrollToPage(pagerState.currentPage + 1)
                    }
                }
            },
            colors = ButtonDefaults.buttonColors(
                containerColor = AccentBlue,
                contentColor = PureWhite,
            ),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
                .height(52.dp)
                .testTag("tutorial_primary_button"),
        ) {
            Text(
                text = stringResource(
                    if (isLastSlide) R.string.tutorial_done else R.string.tutorial_next
                ),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}
