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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Verified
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cz.fotometr.app.BuildConfig
import cz.fotometr.app.data.billing.BillingUiState
import cz.fotometr.app.domain.billing.FreeTierPolicy

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaywallBottomSheet(
    trigger: FreeTierPolicy.PaywallTrigger,
    billingState: BillingUiState,
    onPurchaseClick: () -> Unit,
    onRestoreClick: () -> Unit,
    onDismiss: () -> Unit
) {
    val headline = when (trigger) {
        FreeTierPolicy.PaywallTrigger.APARTMENT_LIMIT ->
            "Odemkni neomezeně bytů"
        FreeTierPolicy.PaywallTrigger.ROOM_LIMIT ->
            "Odemkni neomezeně místností"
        FreeTierPolicy.PaywallTrigger.EXPORT_LIMIT ->
            "Odemkni neomezený export"
        FreeTierPolicy.PaywallTrigger.MANUAL_UPGRADE ->
            "Fotometr – Plná verze natrvalo"
    }

    val subtitle = when (trigger) {
        FreeTierPolicy.PaywallTrigger.APARTMENT_LIMIT ->
            "V bezplatné verzi můžeš mít 1 byt (až 3 místnosti) a 1 export. Pro další byty a projekty si aplikaci odemkni jednou provždy."
        FreeTierPolicy.PaywallTrigger.ROOM_LIMIT ->
            "Bezplatná verze zahrnuje až 3 místnosti. Pro změření celého bytu si odemkni plnou verzi jednorázovou platbou."
        FreeTierPolicy.PaywallTrigger.EXPORT_LIMIT ->
            "Svůj 1 bezplatný export už máš za sebou. Odemkni si neomezený export do PDF i DXF natrvalo."
        FreeTierPolicy.PaywallTrigger.MANUAL_UPGRADE ->
            "Jedna malá jednorázová platba – žádné měsíční předplatné, žádná registrace ani reklamy."
    }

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
                    imageVector = Icons.Default.LockOpen,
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
                    BenefitRow("Neomezený počet bytů a místností")
                    BenefitRow("Neomezený export výkresů do PDF a DXF")
                    BenefitRow("Jednorázová platba natrvalo – žádné předplatné")
                    BenefitRow("100% offline, bez účtu a bez reklam")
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
                "Odemknout natrvalo • ${billingState.formattedPrice}"
            } else {
                "Odemknout natrvalo"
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
                    Text("Otevírám Google Play…")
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
                Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Obnovit dřívější nákup")
            }

            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("Zatím zůstat u bezplatné verze")
            }
        }
    }
}

@Composable
private fun BenefitRow(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = Icons.Default.CheckCircle,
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
                        imageVector = if (billingState.isPro) Icons.Default.Verified else Icons.Default.LockOpen,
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
                            text = if (billingState.isPro) "Plná verze aktivní" else "Bezplatná verze",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (billingState.isPro) {
                                "Neomezený počet bytů, místností i exportů."
                            } else {
                                "1 byt (až 3 místnosti) a 1 export zdarma."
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
                    val label = billingState.formattedPrice?.let { "Odemknout natrvalo • $it" }
                        ?: "Odemknout natrvalo"
                    Text(label)
                }
            }

            OutlinedButton(
                onClick = onRestoreClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Obnovit nákup z Google Play")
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
                    imageVector = Icons.Default.PrivacyTip,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Soukromí a data",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Text(
                text = "Fotometr funguje 100% offline. Kamera slouží výhradně k lokálnímu měření přes ARCore a žádné snímky ani půdorysy se nikam neodesílají. Jednorázový nákup zpracovává přímo Google Play.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            TextButton(
                onClick = { onOpenPrivacyPolicyUrl(BuildConfig.PRIVACY_POLICY_URL) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("Otevřít Zásady ochrany soukromí")
            }
        }
    }
}
