package com.clawwatch.ui

import android.app.RemoteInput
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.material.*
import androidx.wear.input.RemoteInputIntentHelper
import com.clawwatch.R
import com.clawwatch.viewmodel.MainViewModel

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    viewModel: MainViewModel,
) {
    val gatewayUrl by viewModel.gatewayUrl.collectAsState()
    val authToken by viewModel.authToken.collectAsState()

    val gatewayUrlLabel = stringResource(R.string.gateway_url_label)
    val authTokenLabel = stringResource(R.string.auth_token_label)

    val urlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val bundle = RemoteInput.getResultsFromIntent(result.data ?: return@rememberLauncherForActivityResult)
        val value = bundle.getCharSequence("gateway_url")?.toString() ?: return@rememberLauncherForActivityResult
        viewModel.setGatewayUrl(value)
    }

    val tokenLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val bundle = RemoteInput.getResultsFromIntent(result.data ?: return@rememberLauncherForActivityResult)
        val value = bundle.getCharSequence("auth_token")?.toString() ?: return@rememberLauncherForActivityResult
        viewModel.setAuthToken(value)
    }

    ScalingLazyColumn(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 32.dp),
    ) {
        item {
            Text(
                text = stringResource(R.string.settings_label),
                style = MaterialTheme.typography.title3,
                color = MaterialTheme.colors.primary,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        item {
            Chip(
                onClick = {
                    val remoteInput = RemoteInput.Builder("gateway_url")
                        .setLabel(gatewayUrlLabel)
                        .build()
                    val intent = RemoteInputIntentHelper.createActionRemoteInputIntent()
                    RemoteInputIntentHelper.putRemoteInputsExtra(intent, listOf(remoteInput))
                    urlLauncher.launch(intent)
                },
                label = {
                    Text(gatewayUrlLabel, maxLines = 1)
                },
                secondaryLabel = {
                    Text(
                        text = gatewayUrl.ifBlank { "Not set" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ChipDefaults.secondaryChipColors(),
            )
        }

        item { Spacer(modifier = Modifier.height(4.dp)) }

        item {
            Chip(
                onClick = {
                    val remoteInput = RemoteInput.Builder("auth_token")
                        .setLabel(authTokenLabel)
                        .build()
                    val intent = RemoteInputIntentHelper.createActionRemoteInputIntent()
                    RemoteInputIntentHelper.putRemoteInputsExtra(intent, listOf(remoteInput))
                    tokenLauncher.launch(intent)
                },
                label = {
                    Text(authTokenLabel, maxLines = 1)
                },
                secondaryLabel = {
                    Text(
                        text = if (authToken.isBlank()) "Not set" else "****",
                        maxLines = 1,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                colors = ChipDefaults.secondaryChipColors(),
            )
        }
    }
}
