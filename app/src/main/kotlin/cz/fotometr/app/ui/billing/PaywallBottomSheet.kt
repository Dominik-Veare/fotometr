package cz.fotometr.app.ui.billing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.fotometr.app.BuildConfig
import cz.fotometr.app.R
import cz.fotometr.app.data.billing.BillingUiState
import cz.fotometr.app.domain.billing.FreeTierPolicy
import cz.fotometr.app.ui.icons.FotometrIcons

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaywallBottomSheet(
    trigger: FreeTierPolicy.PaywallTrigger,
    billingState: BillingUiState,
    onPurchaseClick: () -> Unit,
    onRestoreClick: () -> Unit,
    onDismiss: () -> Unit
) {
    val headline = stringResource(when (trigger) {
        FreeTierPolicy.PaywallTrigger.APARTMENT_LIMIT ->
            R.string.paywall_headline_apartments
        FreeTierPolicy.PaywallTrigger.ROOM_LIMIT ->
            R.string.paywall_headline_rooms
        FreeTierPolicy.PaywallTrigger.EXPORT_LIMIT ->
            R.string.paywall_headline_export
        FreeTierPolicy.PaywallTrigger.MANUAL_UPGRADE ->
            R.string.paywall_headline_manual
    })

    val subtitle = stringResource(when (trigger) {
        FreeTierPolicy.PaywallTrigger.APARTMENT_LIMIT ->
            R.string.paywall_subtitle_apartments
        FreeTierPolicy.PaywallTrigger.ROOM_LIMIT ->
            R.string.paywall_subtitle_rooms
        FreeTierPolicy.PaywallTrigger.EXPORT_LIMIT ->
            R.string.paywall_subtitle_export
        FreeTierPolicy.PaywallTrigger.MANUAL_UPGRADE ->
            R.string.paywall_subtitle_manual
    })

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = FotometrIcons.LockOpen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = headline,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }

            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BenefitRow(stringResource(R.string.paywall_benefit_unlimited_rooms))
                    BenefitRow(stringResource(R.string.paywall_benefit_unlimited_export))
                    BenefitRow(stringResource(R.string.paywall_benefit_one_time))
                    BenefitRow(stringResource(R.string.paywall_benefit_offline))
                }
            }

            billingState.statusMessage?.let { msg ->
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            val ctaText = if (billingState.formattedPrice != null) {
                stringResource(R.string.paywall_unlock_forever_price, billingState.formattedPrice)
            } else {
                stringResource(R.string.paywall_unlock_forever)
            }

            Button(
                onClick = onPurchaseClick,
                enabled = !billingState.isPurchaseInProgress,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                if (billingState.isPurchaseInProgress) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.paywall_opening_play))
                } else {
                    Text(
                        text = ctaText,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            OutlinedButton(
                onClick = onRestoreClick,
                enabled = !billingState.isPurchaseInProgress,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Icon(FotometrIcons.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.paywall_restore_purchase))
            }

            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(stringResource(R.string.paywall_stay_free))
            }
        }
    }
}

@Composable
private fun BenefitRow(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = FotometrIcons.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(text = text, style = MaterialTheme.typography.bodyMedium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutAndPrivacyBottomSheet(
    billingState: BillingUiState,
    onUpgradeClick: () -> Unit,
    onRestoreClick: () -> Unit,
    onOpenPrivacyPolicyUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Fotometr v${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            Surface(
                color = if (billingState.isPro) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (billingState.isPro) FotometrIcons.Verified else FotometrIcons.LockOpen,
                        contentDescription = null,
                        tint = if (billingState.isPro) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(
                                if (billingState.isPro) {
                                    R.string.paywall_about_pro_active
                                } else {
                                    R.string.paywall_about_free_version
                                }
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (billingState.isPro) {
                                stringResource(R.string.paywall_about_pro_summary)
                            } else {
                                stringResource(R.string.paywall_about_free_summary)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (!billingState.isPro) {
                Button(
                    onClick = {
                        onDismiss()
                        onUpgradeClick()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    val price = billingState.formattedPrice
                    val label = if (price != null) {
                        stringResource(R.string.paywall_unlock_forever_price, price)
                    } else {
                        stringResource(R.string.paywall_unlock_forever)
                    }
                    Text(label)
                }
            }

            OutlinedButton(
                onClick = onRestoreClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Icon(FotometrIcons.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.paywall_about_restore_from_play))
            }

            billingState.statusMessage?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            HorizontalDivider()

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = FotometrIcons.Privacy,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.paywall_about_privacy_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Text(
                text = stringResource(R.string.paywall_about_privacy_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            TextButton(
                onClick = { onOpenPrivacyPolicyUrl(BuildConfig.PRIVACY_POLICY_URL) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(stringResource(R.string.paywall_about_open_privacy_policy))
            }
        }
    }
}
