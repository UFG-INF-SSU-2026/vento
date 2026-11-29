package com.vento.despensa.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
fun VentoApp(vm: MainViewModel) {
    val state by vm.state.collectAsState()
    MaterialTheme {
        if (state.loggedIn) HomeScreen(vm, state) else LoginScreen(vm, state)
    }
}

@Composable
private fun LoginScreen(vm: MainViewModel, state: UiState) {
    var user by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Vento", style = MaterialTheme.typography.headlineLarge)
        Text("Despensa inteligente", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(user, { user = it }, label = { Text("Usuário") }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), enabled = !state.loginLoading)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(password, { password = it }, label = { Text("Senha") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(), enabled = !state.loginLoading)
        Spacer(Modifier.height(16.dp))
        state.loginError?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
            Spacer(Modifier.height(8.dp))
        }
        Button(onClick = { vm.login(user, password) }, enabled = !state.loginLoading, modifier = Modifier.fillMaxWidth()) {
            if (state.loginLoading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("Entrar")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeScreen(vm: MainViewModel, state: UiState) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            vm.clearMessage()
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Vento") }, actions = {
                TextButton(onClick = { vm.refresh() }) { Text("Atualizar") }
                TextButton(onClick = { vm.logout() }) { Text("Sair") }
            })
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Text("📦") }, label = { Text("Estoque") })
                NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Text("🛒") }, label = { Text("Compras") })
                NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, icon = { Text("⚙️") }, label = { Text("Ajustes") })
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            ConnectionBanner(state.connection) { vm.refresh() }
            when (tab) {
                0 -> CellsTab(state)
                1 -> ShoppingTab(vm, state)
                else -> SettingsTab(vm, state)
            }
        }
    }
}

@Composable
private fun ConnectionBanner(connection: Connection, onRetry: () -> Unit) {
    // no early return: with this Compose compiler version it unbalances the composer
    if (connection != Connection.CONNECTED) {
        val text = if (connection == Connection.RECONNECTING) "Reconectando ao servidor…" else "Sem conexão com o servidor"
        val color = if (connection == Connection.RECONNECTING) Color(0xFFF9A825) else MaterialTheme.colorScheme.error
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, color = color, modifier = Modifier.weight(1f))
            if (connection == Connection.OFFLINE) TextButton(onClick = onRetry) { Text("Tentar de novo") }
        }
    }
}

@Composable
private fun CellsTab(state: UiState) {
    if (state.loading && state.cells.isEmpty()) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
        }
    } else if (state.cells.isEmpty()) {
        Text("Aguardando leituras do ESP32…", Modifier.padding(16.dp))
    } else {
        LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(state.cells, key = { it.entityId }) { cell ->
                val forecast = state.forecasts.firstOrNull { it.entityId == cell.entityId }
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(cellName(cell.entityId), style = MaterialTheme.typography.titleMedium)
                        Text(cell.lastValue?.let { "$it g" } ?: "sem leitura válida", style = MaterialTheme.typography.headlineSmall)
                        Text("Estado: ${stateLabel(cell.state)}")
                        Text(forecastText(forecast), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun ShoppingTab(vm: MainViewModel, state: UiState) {
    LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Onde você está", style = MaterialTheme.typography.titleMedium)
                    Text(contextLabel(state.context), style = MaterialTheme.typography.headlineSmall)
                    if (!state.locationEnabled) {
                        Text("Permissão de localização negada: o contexto não é atualizado.", color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { vm.sendNow() }) { Text("Enviar localização agora") }
                }
            }
        }
        val items = state.shopping?.items.orEmpty()
        if (state.shopping?.atMarket != true) {
            item { Text("A lista de compras aparece quando você chega ao mercado.") }
        } else if (items.isEmpty()) {
            item { Text("Nada urgente para comprar.") }
        } else {
            item { Text("Lista de compras", style = MaterialTheme.typography.titleMedium) }
            items(items, key = { it.entityId }) { item ->
                Card(Modifier.fillMaxWidth()) { Text(shoppingItemText(item), Modifier.padding(16.dp)) }
            }
        }
    }
}

@Composable
private fun SettingsTab(vm: MainViewModel, state: UiState) {
    val config = state.config
    // the fields restart from the device's values whenever a new version arrives
    var warning by remember(config?.configVersion) { mutableStateOf((config?.thresholdWarning ?: 150).toString()) }
    var critical by remember(config?.configVersion) { mutableStateOf((config?.thresholdCritical ?: 50).toString()) }
    val problem = validateThresholds(warning.toIntOrNull(), critical.toIntOrNull())
    val pending = config?.status == "PENDENTE"

    LazyColumn(contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Dispositivo", style = MaterialTheme.typography.titleMedium)
                    Text(configStatusLabel(config))
                    if (pending) {
                        Spacer(Modifier.height(8.dp))
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Limites de estoque", style = MaterialTheme.typography.titleMedium)
                    Text("Abaixo do limite de atenção o pote fica em Atenção; abaixo do crítico, em Crítico.",
                        style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(warning, { warning = it.filter(Char::isDigit).take(4) }, label = { Text("Atenção (g)") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(), enabled = !state.configSending)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(critical, { critical = it.filter(Char::isDigit).take(4) }, label = { Text("Crítico (g)") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(), enabled = !state.configSending)
                    if (problem != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(problem, color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { vm.sendThresholds(warning.toIntOrNull(), critical.toIntOrNull()) },
                        enabled = problem == null && !state.configSending && !pending, modifier = Modifier.fillMaxWidth()) {
                        if (state.configSending) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else Text("Enviar ao dispositivo")
                    }
                }
            }
        }
    }
}
