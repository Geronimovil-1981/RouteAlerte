package com.routealerte.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.routealerte.app.data.Report
import com.routealerte.app.data.ReportType
import com.routealerte.app.nav.Format

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF1A73E8))) {
                AppScreen(vm)
            }
        }
    }
}

@Composable
private fun AppScreen(vm: MainViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var showReportPicker by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.any { it }) vm.startLocation()
    }
    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) vm.startLocation()
        else permissionLauncher.launch(
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        )
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            vm.messageShown()
        }
    }

    // Écran toujours allumé pendant la navigation
    LocalView.current.keepScreenOn = state.navigating

    Box(Modifier.fillMaxSize()) {
        MapLibreView(
            myPos = state.myPos,
            bearing = state.bearing,
            navigating = state.navigating,
            route = state.route,
            reports = state.reports,
            onReportClick = vm::selectReport,
            onLongPress = vm::setDestinationOnMap,
            modifier = Modifier.fillMaxSize(),
        )

        Column(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(12.dp)
        ) {
            if (state.navigating) {
                InstructionBanner(state.nextInstruction, state.distanceToNextM)
            } else {
                SearchBar(state, vm)
            }
            state.alert?.let {
                Spacer(Modifier.height(8.dp))
                AlertBanner(it, onVote = { still -> vm.vote(it.report, still) })
            }
        }

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(12.dp),
            horizontalAlignment = Alignment.End,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SpeedBadge(state.speedKmh, state.speedLimit)
                Spacer(Modifier.weight(1f))
                ExtendedFloatingActionButton(
                    onClick = { showReportPicker = true },
                    containerColor = Color(0xFFFFC107),
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("Signaler") },
                )
            }
            Spacer(Modifier.height(10.dp))
            when {
                state.navigating -> NavigationBar(state, onStop = vm::stopNavigation, onToggleVoice = vm::toggleVoice)
                state.route != null -> RouteSummary(state, onStart = vm::startNavigation, onCancel = vm::stopNavigation)
                !state.sharedMode -> DemoModeHint()
            }
        }

        SnackbarHost(
            snackbar,
            Modifier
                .align(Alignment.Center)
                .padding(24.dp)
        )
    }

    if (showReportPicker) {
        ReportPicker(
            onPick = { vm.report(it); showReportPicker = false },
            onDismiss = { showReportPicker = false },
        )
    }

    state.selectedReport?.let { r ->
        ReportDetails(r, onVote = { still -> vm.vote(r, still) }, onDismiss = vm::clearSelectedReport)
    }
}

@Composable
private fun SearchBar(state: UiState, vm: MainViewModel) {
    val focus = LocalFocusManager.current
    Card(shape = RoundedCornerShape(16.dp), elevation = CardDefaults.cardElevation(6.dp)) {
        TextField(
            value = state.searchQuery,
            onValueChange = vm::onQueryChange,
            placeholder = { Text("Où allez-vous ?") },
            singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                when {
                    state.loading -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    state.searchQuery.isNotEmpty() -> IconButton(onClick = { vm.onQueryChange("") }) {
                        Icon(Icons.Filled.Close, contentDescription = "Effacer")
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); vm.search() }),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.White,
                unfocusedContainerColor = Color.White,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        if (state.searchResults.isNotEmpty()) {
            LazyColumn(Modifier.heightIn(max = 300.dp)) {
                items(state.searchResults) { place ->
                    HorizontalDivider()
                    Text(
                        place.name,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { vm.selectPlace(place) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun InstructionBanner(instruction: String?, distance: Double?) {
    Surface(
        color = Color(0xFF0B4FA8),
        shape = RoundedCornerShape(16.dp),
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            if (distance != null) {
                Text(Format.distance(distance), color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            }
            Text(instruction ?: "Suivez l'itinéraire", color = Color.White, fontSize = 18.sp)
        }
    }
}

@Composable
private fun AlertBanner(alert: ReportAlert, onVote: (Boolean) -> Unit) {
    val type = alert.report.type
    Surface(
        color = Color(type.color),
        shape = RoundedCornerShape(16.dp),
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(type.emoji, fontSize = 30.sp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(type.label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(
                    "à ${Format.distance(alert.distanceM.toDouble())} · confirmé ${alert.report.confirmations}×",
                    color = Color.White,
                )
            }
            if (alert.distanceM < 300) {
                Column {
                    SmallVoteButton("Toujours là") { onVote(true) }
                    Spacer(Modifier.height(4.dp))
                    SmallVoteButton("Parti") { onVote(false) }
                }
            }
        }
    }
}

@Composable
private fun SmallVoteButton(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp),
        modifier = Modifier.height(32.dp),
    ) { Text(label, fontSize = 13.sp) }
}

@Composable
private fun SpeedBadge(speed: Int, limit: Int?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = CircleShape, color = Color.White, shadowElevation = 4.dp) {
            Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "$speed",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (limit != null && speed > limit + 5) Color.Red else Color.Black,
                    )
                    Text("km/h", fontSize = 10.sp)
                }
            }
        }
        if (limit != null) {
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .size(52.dp)
                    .background(Color(0xFFD32F2F), CircleShape)
                    .padding(5.dp)
                    .background(Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text("$limit", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
        }
    }
}

@Composable
private fun RouteSummary(state: UiState, onStart: () -> Unit, onCancel: () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(6.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                state.destination?.name ?: "Destination",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "${Format.duration(state.remainingS)} · ${Format.distance(state.remainingM)}",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF0B4FA8),
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text("Annuler") }
                Button(onClick = onStart, modifier = Modifier.weight(2f)) { Text("Démarrer") }
            }
        }
    }
}

@Composable
private fun NavigationBar(state: UiState, onStop: () -> Unit, onToggleVoice: () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(6.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(Format.duration(state.remainingS), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(Format.distance(state.remainingM))
            }
            TextButton(onClick = onToggleVoice) { Text(if (state.voiceOn) "🔊" else "🔇", fontSize = 22.sp) }
            Button(
                onClick = onStop,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F)),
            ) { Text("Arrêter") }
        }
    }
}

@Composable
private fun DemoModeHint() {
    Surface(color = Color(0xCC000000), shape = RoundedCornerShape(12.dp)) {
        Text(
            "Mode démo : signalements visibles uniquement sur ce téléphone (Supabase non configuré)",
            color = Color.White,
            fontSize = 12.sp,
            modifier = Modifier.padding(10.dp),
        )
    }
}

@Composable
private fun ReportPicker(onPick: (ReportType) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Que voyez-vous ?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ReportType.entries.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { type ->
                            Surface(
                                color = Color(type.color),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(84.dp)
                                    .clickable { onPick(type) },
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Text(type.emoji, fontSize = 28.sp)
                                    Text(type.label, color = Color.White, fontSize = 13.sp, maxLines = 2)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
private fun ReportDetails(report: Report, onVote: (Boolean) -> Unit, onDismiss: () -> Unit) {
    val minutes = ((System.currentTimeMillis() - report.createdAtMs) / 60_000).coerceAtLeast(0)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${report.type.emoji}  ${report.type.label}") },
        text = { Text("Signalé il y a $minutes min · confirmé ${report.confirmations} fois.\nEst-ce toujours là ?") },
        confirmButton = { Button(onClick = { onVote(true) }) { Text("Toujours là") } },
        dismissButton = { OutlinedButton(onClick = { onVote(false) }) { Text("Parti") } },
    )
}
