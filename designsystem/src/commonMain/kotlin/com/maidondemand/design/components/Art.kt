package com.maidondemand.design.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.maidondemand.design.motion.LightStatusBarIcons
import com.maidondemand.design.theme.Spacing
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import com.maidondemand.design.resources.Res
import com.maidondemand.design.resources.hero_help
import com.maidondemand.design.resources.login_bg
import com.maidondemand.design.resources.partner_hero
import com.maidondemand.design.resources.room_tidy
import com.maidondemand.design.resources.svc_cleaning
import com.maidondemand.design.resources.svc_cooking
import com.maidondemand.design.resources.svc_dishwashing
import com.maidondemand.design.resources.task_bathroom
import com.maidondemand.design.resources.task_chopping
import com.maidondemand.design.resources.task_dusting
import com.maidondemand.design.resources.task_kitchen
import com.maidondemand.design.resources.task_laundry
import com.maidondemand.design.resources.task_meal
import com.maidondemand.design.resources.task_mopping
import com.maidondemand.design.resources.task_utensils
import com.maidondemand.design.theme.Palette
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

/**
 * The apps' pictures: real photographs (free Unsplash licence, sources in docs/IMAGE_CREDITS.md). A service,
 * a task within it, or a scene for a banner or an empty page. The one drawing is [HelperIllustration], on
 * the home page's green top.
 */
enum class ArtKind(internal val photo: DrawableResource) {
    // Services
    Cleaning(Res.drawable.svc_cleaning),
    Cooking(Res.drawable.svc_cooking),
    Dishes(Res.drawable.svc_dishwashing),

    // Tasks within a visit
    Mopping(Res.drawable.task_mopping),
    Dusting(Res.drawable.task_dusting),
    Bathroom(Res.drawable.task_bathroom),
    Kitchen(Res.drawable.task_kitchen),
    Utensils(Res.drawable.task_utensils),
    Laundry(Res.drawable.task_laundry),
    Chopping(Res.drawable.task_chopping),
    Meal(Res.drawable.task_meal),

    // Scenes
    /** A professional at work in a bright home: banners. */
    Help(Res.drawable.hero_help),
    /** A calm, tidy room: empty and finished pages. */
    Home(Res.drawable.room_tidy),
    /** A professional at work: the partner app. */
    Partner(Res.drawable.partner_hero),
    /** A roti on the tawa: a tall photo for a full-height page. */
    SignIn(Res.drawable.login_bg),
}

/**
 * A photo filling [modifier]'s box, cropped to fit. Clip the modifier for rounded corners. [description] is
 * read by screen readers; null marks it decorative.
 */
@Composable
fun Art(kind: ArtKind, modifier: Modifier = Modifier, description: String? = null) {
    Image(
        painterResource(kind.photo),
        contentDescription = description,
        modifier = modifier.background(Palette.Well),
        contentScale = ContentScale.Crop,
    )
}

/**
 * The top of a detail page: a photo from edge to edge, running up under the status bar, with a round
 * white back button on it. A soft shade at the top keeps the status bar readable over light photos.
 */
@Composable
fun PhotoHero(kind: ArtKind, onBack: () -> Unit, modifier: Modifier = Modifier, height: Dp = 260.dp) {
    LightStatusBarIcons()
    Box(modifier.fillMaxWidth().height(height)) {
        Art(kind, Modifier.matchParentSize())
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.35f), 0.35f to Color.Transparent),
            ),
        )
        Box(
            Modifier
                .statusBarsPadding()
                .padding(Spacing.screen)
                .size(40.dp)
                .clip(CircleShape)
                .background(Color.White)
                .pressable(onClick = onBack, role = Role.Button, onClickLabel = "Back"),
            contentAlignment = Alignment.Center,
        ) { Icon(AppIcons.Back, "Back", tint = Palette.Ink) }
    }
}
