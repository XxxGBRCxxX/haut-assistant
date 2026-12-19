package com.haut.assistant.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.haut.assistant.campus.CampusApi
import com.haut.assistant.campus.CampusNewsText
import com.haut.assistant.ui.common.GdBackPage
import com.haut.assistant.ui.common.GdSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 独立的工大天气页：只看莲花街与嵩山路两个校区，新闻已经移到信息中心。 */
@Composable
fun WeatherScreen(vm: RootViewModel) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var lianhua by remember { mutableStateOf<CampusApi.Weather?>(null) }
    var songshan by remember { mutableStateOf<CampusApi.Weather?>(null) }

    fun load() {
        if (busy) return
        busy = true
        scope.launch {
            lianhua = withContext(Dispatchers.IO) { CampusApi.weather(CampusNewsText.LAT_LIANHUA, CampusNewsText.LON_LIANHUA) }
            songshan = withContext(Dispatchers.IO) { CampusApi.weather(CampusNewsText.LAT_SONGSHAN, CampusNewsText.LON_SONGSHAN) }
            busy = false
        }
    }
    LaunchedEffect(Unit) { load() }

    GdBackPage(nav = vm.nav, title = "工大天气") { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { load() }, enabled = !busy) { Text(if (busy) "正在取…" else "刷新天气") }
                if (busy) CircularProgressIndicator(Modifier.height(18.dp), strokeWidth = 2.dp)
            }
            Spacer(Modifier.height(12.dp))
            GdSection("今天校园天气")
            for ((campus, w) in listOf(CampusNewsText.CAMPUS_LIANHUA to lianhua, CampusNewsText.CAMPUS_SONGSHAN to songshan)) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Column(Modifier.padding(14.dp)) {
                        if (w == null) Text("$campus：还没取到")
                        else if (!w.ok) Text("$campus：${w.why}", color = MaterialTheme.colorScheme.error)
                        else {
                            Text(CampusNewsText.weatherLine(campus, w.code, w.temp, w.tMin, w.tMax, w.humidity, w.wind, w.rainProb), style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(4.dp))
                            Text(CampusNewsText.adviceText(w.tMin ?: w.temp ?: 0.0, w.tMax ?: w.temp ?: 0.0, w.code), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("天气来自 open-meteo 公开接口。两个校区各报一份，同城但降水局地，不合并成一句。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(24.dp))
        }
    }
}
