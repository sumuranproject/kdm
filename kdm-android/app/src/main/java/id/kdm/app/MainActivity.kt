// SPDX-License-Identifier: GPL-3.0-or-later
package id.kdm.app

import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private var shared: Engine? = null
private fun engine(context: Context) = shared ?: Engine(context.applicationContext).also { shared = it }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val engine = engine(this)
        setContent {
            val context = LocalContext.current
            val dark = isSystemInDarkTheme()
            val colors = when {
                Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                dark -> darkColorScheme()
                else -> lightColorScheme()
            }
            MaterialTheme(colorScheme = colors) { Home(engine) }
        }
    }
}

@Composable
private fun Home(engine: Engine) {
    val list by engine.items.collectAsState()
    var url by rememberSaveable { mutableStateOf("") }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("XDM", style = MaterialTheme.typography.headlineLarge)
            OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("Link file") }, singleLine = true)
            Button(
                onClick = { engine.add(url.trim()); url = "" },
                enabled = url.trim().startsWith("http"), modifier = Modifier.fillMaxWidth()
            ) { Text("Unduh") }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(list, key = { it.id }) { item ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(item.name, style = MaterialTheme.typography.titleMedium)
                            LinearProgressIndicator(progress = { item.percent / 100f }, modifier = Modifier.fillMaxWidth())
                            Text("${item.status}, ${item.percent}%")
                            if (item.status != "Selesai") TextButton(onClick = { engine.toggle(item) }) {
                                Text(if (item.running) "Jeda" else "Lanjutkan")
                            }
                        }
                    }
                }
            }
        }
    }
}
