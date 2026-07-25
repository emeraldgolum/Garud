package com.ottm.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.ottm.app.viewmodel.MainViewModel

@Composable
fun SetupScreen(viewModel: MainViewModel) {
    var callSign by remember { mutableStateOf(viewModel.selfCallSign) }
    var groupPassphrase by remember { mutableStateOf(viewModel.groupPassphrase) }
    var savedMessage by remember { mutableStateOf<String?>(null) }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Identity", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
            Text(
                "Your call sign is shown to teammates instead of your phone number or device name.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            OutlinedTextField(
                value = callSign,
                onValueChange = { callSign = it },
                label = { Text("Call sign") },
                singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                modifier = Modifier.fillMaxWidth(),
            )

            HorizontalDivider()

            Text("Team group", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
            Text(
                "Devices only mesh with others using the same group code — this scopes discovery so nearby non-team OTTM installs are ignored. All team members must use the same code before starting.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            OutlinedTextField(
                value = groupPassphrase,
                onValueChange = { groupPassphrase = it },
                label = { Text("Group code") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = {
                    viewModel.completeSetup(callSign, groupPassphrase)
                    viewModel.updateCallSign(callSign)
                    savedMessage = "Saved. Restart the app (or the mesh service) for the group code change to take effect."
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Save")
            }

            savedMessage?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
            }

            HorizontalDivider()

            Text("About", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
            Text(
                "OTTM — Offline Team Tracker & Messenger\n" +
                    "Prototype build. Communicates only over local Bluetooth/Wi-Fi Direct " +
                    "(Nearby Connections) — no internet permission is requested by this app.\n" +
                    "Device ID: ${viewModel.selfDeviceId}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
    }
}
