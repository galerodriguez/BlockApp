@file:OptIn(ExperimentalMaterial3Api::class)

package com.blockapp.tools

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.blockapp.ui.BrandHeader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Pantalla «Estados de WhatsApp»: ver y guardar en la galería los estados ya vistos. */
@Composable
fun StatusScreen(onBack: () -> Unit, onExternal: () -> Unit) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var source by remember { mutableStateOf(StatusSaver.Source.WHATSAPP) }
    var reload by remember { mutableIntStateOf(0) }
    var items by remember { mutableStateOf<List<StatusSaver.Item>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var noAccess by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<StatusSaver.Item?>(null) }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            StatusSaver.saveTree(context, source, uri)
            reload++
        }
    }
    val writePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    LaunchedEffect(source, reload) {
        val tree = StatusSaver.tree(source)
        if (tree == null) {
            noAccess = true
            items = null
            return@LaunchedEffect
        }
        loading = true
        val result = withContext(Dispatchers.IO) { StatusSaver.list(context, tree) }
        loading = false
        noAccess = result == null
        items = result
    }

    fun save(item: StatusSaver.Item) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            onExternal()
            writePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        scope.launch {
            val ok = withContext(Dispatchers.IO) { StatusSaver.save(context, item) }
            Toast.makeText(
                context,
                if (ok) "Guardado en la galería (${if (item.isVideo) "Películas" else "Imágenes"}/BlockApp)"
                else "No se pudo guardar",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("‹ Volver") }
            }
            BrandHeader("Estados de WhatsApp", "Guarda en la galería los estados que ya viste")
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusSaver.Source.values().forEach { s ->
                    FilterChip(selected = source == s, onClick = { source = s }, label = { Text(s.label) })
                }
            }

            val list = items
            when {
                noAccess -> {
                    Text(
                        "BlockApp necesita permiso para leer la carpeta de estados de ${source.label}.\n\n" +
                            "1. Pulsa el botón de abajo.\n" +
                            "2. Se abre la carpeta «.Statuses»: pulsa «Usar esta carpeta» y luego «Permitir».\n\n" +
                            "Si no aparece la carpeta, abre antes ${source.label} y mira algún estado.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Button(onClick = {
                        onExternal()
                        pickFolder.launch(StatusSaver.initialUri(source))
                    }, modifier = Modifier.fillMaxWidth()) { Text("Permitir acceso a la carpeta") }
                    if (StatusSaver.tree(source) != null) {
                        Text(
                            "La carpeta elegida no se puede leer. Vuelve a elegirla.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                loading && list == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                list != null && list.isEmpty() -> {
                    Text(
                        "No hay estados. Abre ${source.label}, mira los estados que quieras guardar y vuelve aquí.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row {
                        TextButton(onClick = { reload++ }) { Text("Actualizar") }
                        TextButton(onClick = {
                            StatusSaver.forget(source)
                            reload++
                        }) { Text("Elegir otra carpeta") }
                    }
                }
                list != null -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${list.size} estados · toca uno para guardarlo",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { reload++ }) { Text("Actualizar") }
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(bottom = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(list, key = { it.uri.toString() }) { item ->
                            StatusThumb(item, Modifier.aspectRatio(0.75f).clickable { preview = item })
                        }
                    }
                }
            }
        }
    }

    preview?.let { item ->
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text(if (item.isVideo) "Vídeo" else "Foto") },
            text = { StatusThumb(item, Modifier.fillMaxWidth().heightIn(max = 420.dp).aspectRatio(0.75f), big = true) },
            confirmButton = {
                Button(onClick = {
                    save(item)
                    preview = null
                }) { Text("Guardar en galería") }
            },
            dismissButton = { TextButton(onClick = { preview = null }) { Text("Cerrar") } }
        )
    }
}

@Composable
private fun StatusThumb(item: StatusSaver.Item, modifier: Modifier, big: Boolean = false) {
    val context = LocalContext.current
    val bmp by produceState<Bitmap?>(null, item.uri, big) {
        value = withContext(Dispatchers.IO) { StatusSaver.thumbnail(context, item, if (big) 720 else 240) }
    }
    Box(
        modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        val b = bmp
        if (b != null) {
            Image(b.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        if (item.isVideo) {
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(Color(0x99000000)).padding(horizontal = 10.dp, vertical = 4.dp)
            ) { Text("▶", color = Color.White, fontSize = 18.sp) }
        }
    }
}
