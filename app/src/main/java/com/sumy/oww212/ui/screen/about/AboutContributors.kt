package com.sumy.oww212.ui.screen.about

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sumy.oww212.R
import com.sumy.oww212.ui.UiMode
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Immutable
private data class AboutContributor(
    val name: String,
    @param:DrawableRes val avatar: Int,
    @param:StringRes val role: Int,
)

private val contributors = listOf(
    AboutContributor(
        name = "Furruka Frostbite",
        avatar = R.drawable.avatar_next_maintainer,
        role = R.string.about_contributor_role_next_maintainer,
    ),
    AboutContributor(
        name = "MuRasameOvO",
        avatar = R.drawable.avatar_original_maintainer,
        role = R.string.about_contributor_role_original_maintainer,
    ),
    AboutContributor(
        name = "LOkkl",
        avatar = R.drawable.avatar_solution_provider,
        role = R.string.about_contributor_role_solution_provider,
    ),
)

@Composable
internal fun AboutContributors(uiMode: UiMode, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        contributors.forEach { contributor ->
            if (uiMode == UiMode.Miuix) {
                MiuixCard(modifier = Modifier.fillMaxWidth()) {
                    ContributorContent(contributor = contributor, uiMode = uiMode)
                }
            } else {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceBright,
                    ),
                ) {
                    ContributorContent(contributor = contributor, uiMode = uiMode)
                }
            }
        }
    }
}

@Composable
private fun ContributorContent(contributor: AboutContributor, uiMode: UiMode) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) { },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Image(
            painter = painterResource(contributor.avatar),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(44.dp).clip(CircleShape),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (uiMode == UiMode.Miuix) {
                MiuixText(
                    text = contributor.name,
                    fontSize = MiuixTheme.textStyles.title4.fontSize,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                    softWrap = true,
                )
                MiuixText(
                    text = stringResource(contributor.role),
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    softWrap = true,
                )
            } else {
                Text(
                    text = contributor.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    softWrap = true,
                )
                Text(
                    text = stringResource(contributor.role),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    softWrap = true,
                )
            }
        }
    }
}
