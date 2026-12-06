package com.blockapp.tools

import android.Manifest
import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.blockapp.ui.BrandHeader
import com.blockapp.ui.SectionCard
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private fun formatWhen(ms: Long): String =
    SimpleDateFormat("EEE d MMM · HH:mm", Locale.getDefault()).format(Date(ms))

/** Pantalla «Mensajes programados». */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduledScreen(onBack: () -> Unit, onExternal: () -> Unit) {
    BackHandler { onBack() }
    val context = LocalContext.current
    var list by remember { mutableStateOf(ScheduledMessages.list()) }
    var phone by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    var business by remember { mutableStateOf(false) }
    var at by remember {
        mutableLongStateOf(
            Calendar.getInstance().apply {
                add(Calendar.HOUR_OF_DAY, 1)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        )
    }

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    // Elegir contacto sin pedir permiso de contactos (Android da acceso solo a ese contacto)
    val pickContact = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val uri = res.data?.data
        if (res.resultCode == Activity.RESULT_OK && uri != null) {
            try {
                context.contentResolver.query(
                    uri,
                    arrayOf(
                        ContactsContract.CommonDataKinds.Phone.NUMBER,
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
                    ),
                    null, null, null
                )?.use { c ->
                    if (c.moveToFirst()) {
                        phone = c.getString(0) ?: ""
                        name = c.getString(1) ?: ""
                    }
                }
            } catch (_: Exception) {
                Toast.makeText(context, "No se pudo leer el contacto", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun pickDateTime() {
        val cal = Calendar.getInstance().apply { timeInMillis = at }
        DatePickerDialog(context, { _, y, m, d ->
            TimePickerDialog(context, { _, h, min ->
                at = Calendar.getInstance().apply {
                    set(y, m, d, h, min, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
            }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true).show()
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
    }

    fun schedule() {
        val digits = ScheduledMessages.normalizePhone(phone)
        when {
            text.isBlank() -> {
                Toast.makeText(context, "Escribe el mensaje", Toast.LENGTH_SHORT).show(); return
            }
            at <= System.currentTimeMillis() -> {
                Toast.makeText(context, "Elige una hora futura", Toast.LENGTH_SHORT).show(); return
            }
            digits.isNotEmpty() && digits.length < 10 -> {
                Toast.makeText(context, "Pon el número con código de país (ej. 54 9 11…)", Toast.LENGTH_LONG).show(); return
            }
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            onExternal()
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        ScheduledMessages.add(
            context,
            ScheduledMsg(System.currentTimeMillis(), at, digits, name, text.trim(), business)
        )
        list = ScheduledMessages.list()
        text = ""
        Toast.makeText(context, "Programado para ${formatWhen(at)}", Toast.LENGTH_SHORT).show()
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(
            Modifier.fillMaxSize().systemBarsPadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { TextButton(onClick = onBack) { Text("‹ Volver") } }
            item { BrandHeader("Mensajes programados", "WhatsApp te avisa a la hora con el mensaje listo") }
            item {
                SectionCard {
                    Text("Nuevo mensaje", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !business, onClick = { business = false }, label = { Text("WhatsApp") })
                        FilterChip(selected = business, onClick = { business = true }, label = { Text("Business") })
                    }
                    OutlinedButton(onClick = {
                        onExternal()
                        pickContact.launch(
                            Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
                        )
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (name.isBlank()) "Elegir contacto" else "Contacto: $name")
                    }
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it; name = "" },
                        label = { Text("Número con código de país (opcional)") },
                        placeholder = { Text("ej. +54 9 11 1234 5678") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "Si lo dejas vacío, al enviar WhatsApp te pedirá elegir el chat o grupo.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = { Text("Mensaje") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(onClick = { pickDateTime() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Cuándo: ${formatWhen(at)}")
                    }
                    Button(onClick = { schedule() }, modifier = Modifier.fillMaxWidth()) { Text("Programar") }
                }
            }
            item {
                Text(
                    if (list.isEmpty()) "No hay mensajes programados." else "Programados (${list.size})",
                    style = MaterialTheme.typography.titleMedium
                )
            }
            items(list, key = { it.id }) { m ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            Modifier.fillMaxWidth().then(Modifier),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f).then(Modifier)) {
                                Text(
                                    "${formatWhen(m.at)} · ${if (m.business) "Business" else "WhatsApp"}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text("Para: ${m.recipient}", style = MaterialTheme.typography.bodyMedium)
                                Text(m.text, style = MaterialTheme.typography.bodySmall, maxLines = 3)
                            }
                            TextButton(onClick = {
                                ScheduledMessages.remove(context, m.id)
                                list = ScheduledMessages.list()
                            }) { Text("Borrar") }
                        }
                    }
                }
            }
            item {
                Text(
                    "A la hora elegida te llega una notificación: tócala y se abre WhatsApp con el mensaje escrito; " +
                        "solo tienes que pulsar Enviar.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
