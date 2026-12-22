package io.github.l0gic0l.filefold.ui.browser

import android.content.ClipData
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.l0gic0l.filefold.remote.Protocol
import io.github.l0gic0l.filefold.remote.RemoteServer
import io.github.l0gic0l.filefold.remote.SshKeyInfo
import io.github.l0gic0l.filefold.remote.SshKeys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** Adds a network drive ([original] null), or changes or removes a saved one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditServerDialog(vm: BrowserViewModel, original: RemoteServer?, close: () -> Unit) {
    var protocol by rememberSaveable { mutableStateOf(original?.protocol ?: Protocol.SMB) }
    var name by rememberSaveable { mutableStateOf(original?.name.orEmpty()) }
    var host by rememberSaveable { mutableStateOf(original?.host.orEmpty()) }
    var port by rememberSaveable { mutableStateOf((original?.port ?: Protocol.SMB.defaultPort).toString()) }
    var share by rememberSaveable { mutableStateOf(original?.share.orEmpty()) }
    var user by rememberSaveable { mutableStateOf(original?.user.orEmpty()) }
    var password by rememberSaveable { mutableStateOf(original?.password.orEmpty()) }
    var domain by rememberSaveable { mutableStateOf(original?.domain.orEmpty()) }
    var startPath by rememberSaveable { mutableStateOf(original?.startPath.orEmpty()) }
    // The key is left out of Android's saved state, which is written to disk unencrypted.
    var useKey by rememberSaveable { mutableStateOf(original?.privateKey?.isNotEmpty() == true) }
    var privateKey by remember { mutableStateOf(original?.privateKey.orEmpty()) }
    var passphrase by remember { mutableStateOf(original?.passphrase.orEmpty()) }
    var showPassword by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    // True with "Connected", or false with what went wrong.
    var testResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val scope = rememberCoroutineScope()

    val smb = protocol == Protocol.SMB
    val withKey = protocol == Protocol.SFTP && useKey
    // Opening a key that has a passphrase is slow on purpose, so not on every keystroke here on the
    // main thread; only whether the text is a key, and whether it needs a passphrase, matter so far.
    val keyInfo = remember(privateKey) { if (privateKey.isEmpty()) null else SshKeys.inspect(privateKey, "") }
    val cleanHost = host.trim()
    val portNumber = port.trim().toIntOrNull()?.takeIf { it in 1..65535 }
    val problem = when {
        cleanHost.isEmpty() -> "Enter the server's address"
        cleanHost.any { it.isWhitespace() || it == '/' || it == '\\' } -> "Enter just the address, such as 192.168.1.20 or nas.local"
        portNumber == null -> "The port is a number from 1 to 65535"
        smb && share.isBlank() -> "Enter the name of the shared folder"
        protocol == Protocol.SFTP && user.isBlank() -> "Enter your user name"
        withKey && keyInfo == null -> "Choose, paste or create an SSH key"
        withKey && keyInfo?.locked == true && passphrase.isEmpty() -> "Enter the passphrase of the SSH key"
        else -> null
    }

    fun current(): RemoteServer {
        val samePlace = original != null && original.protocol == protocol && original.host == cleanHost && original.port == portNumber
        return RemoteServer(
            id = original?.id ?: UUID.randomUUID().toString(),
            name = name.trim(),
            protocol = protocol,
            host = cleanHost,
            port = portNumber ?: protocol.defaultPort,
            share = if (smb) share.trim().trim('/', '\\') else "",
            user = user.trim(),
            password = if (withKey) "" else password,
            domain = if (smb) domain.trim() else "",
            startPath = startPath.trim(),
            // The identity accepted earlier belongs to that address; a new address starts afresh.
            fingerprint = if (samePlace) original.fingerprint else "",
            privateKey = if (withKey) privateKey else "",
            passphrase = if (withKey && keyInfo?.locked == true) passphrase else "",
        )
    }

    if (confirmRemove && original != null) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove ${original.title}?") },
            text = { Text("Its saved password or SSH key is deleted too. Nothing on the drive itself is touched.") },
            confirmButton = {
                TextButton(onClick = { vm.removeServer(original); close() }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
        return
    }

    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (original == null) "Add network drive" else "Edit network drive") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Protocol.entries.forEach { option ->
                        FilterChip(
                            selected = protocol == option,
                            onClick = {
                                // A port left at the old default follows the new protocol's default.
                                if (port.trim() == protocol.defaultPort.toString()) port = option.defaultPort.toString()
                                protocol = option
                                testResult = null
                            },
                            label = { Text(option.name) },
                        )
                    }
                }
                Text(
                    when (protocol) {
                        Protocol.SMB -> "Windows file sharing. Most NAS boxes and PCs offer it."
                        Protocol.SFTP -> "File transfer over SSH. Linux servers and many NAS boxes offer it."
                        Protocol.FTP -> "Plain FTP. The password and files travel unencrypted."
                        Protocol.FTPS -> "FTP with TLS encryption."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (protocol == Protocol.FTP) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DriveField("Address", host, { host = it; testResult = null }, Modifier.weight(1f), placeholder = "192.168.1.20", type = KeyboardType.Uri)
                    DriveField("Port", port, { port = it; testResult = null }, Modifier.width(88.dp), type = KeyboardType.Number)
                }
                if (smb) DriveField("Shared folder", share, { share = it; testResult = null }, placeholder = "Public")
                DriveField(
                    "User name", user, { user = it; testResult = null },
                    supporting = when (protocol) {
                        Protocol.SMB -> "Leave empty to sign in as a guest"
                        Protocol.FTP, Protocol.FTPS -> "Leave empty to sign in anonymously"
                        Protocol.SFTP -> null
                    },
                )
                if (protocol == Protocol.SFTP) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !useKey, onClick = { useKey = false; testResult = null }, label = { Text("Password") })
                        FilterChip(selected = useKey, onClick = { useKey = true; testResult = null }, label = { Text("SSH key") })
                    }
                }
                if (withKey) {
                    SshKeyField(keyInfo) { privateKey = it; passphrase = ""; testResult = null }
                    if (keyInfo?.locked == true) {
                        SecretField("Key passphrase", passphrase, { passphrase = it; testResult = null }, showPassword, { showPassword = !showPassword })
                    }
                } else {
                    SecretField("Password", password, { password = it; testResult = null }, showPassword, { showPassword = !showPassword })
                }
                if (smb) DriveField("Domain (optional)", domain, { domain = it; testResult = null }, placeholder = "WORKGROUP")
                DriveField(
                    "Start folder (optional)", startPath, { startPath = it },
                    supporting = if (smb) "Opened first. Empty for the top of the share" else "Opened first. Empty for your home folder",
                )
                DriveField("Name (optional)", name, { name = it }, placeholder = current().title)

                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        enabled = problem == null && !testing,
                        onClick = {
                            testing = true
                            testResult = null
                            val server = current()
                            scope.launch {
                                val error = vm.testServer(server)
                                testResult = if (error == null) true to "Connected" else false to error
                                testing = false
                            }
                        },
                    ) { Text("Test connection") }
                    if (testing) {
                        Spacer(Modifier.width(8.dp))
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                }
                val status = testResult ?: problem?.takeIf { cleanHost.isNotEmpty() }?.let { false to it }
                status?.let { (ok, text) ->
                    Text(
                        text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = problem == null, onClick = { vm.saveServer(current()); close() }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (original != null) {
                    TextButton(onClick = { confirmRemove = true }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
                }
                TextButton(onClick = close) { Text("Cancel") }
            }
        },
    )
}

/** Shows the SSH key in use, and ways to bring one in: a file, the clipboard, or a new one made here. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SshKeyField(info: SshKeyInfo?, onKey: (String) -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var problem by remember { mutableStateOf<String?>(null) }
    var pasting by remember { mutableStateOf(false) }

    fun take(text: String?) {
        val key = text?.takeIf { SshKeys.inspect(it, "") != null }
        problem = when {
            key != null -> null
            text == null -> "That file could not be read."
            text.trimStart().startsWith("ssh-") || text.trimStart().startsWith("ecdsa-") ->
                "That is the public half of a key. FileFold needs the private one, usually the file without \".pub\"."
            else -> "That is not a private SSH key."
        }
        key?.let { onKey(SshKeys.normalize(it)) }
    }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { take(withContext(Dispatchers.IO) { readKeyFile(context, uri) }) }
    }

    fun copyPublicKey(line: String) {
        scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("SSH public key", line))) }
    }

    if (info != null) {
        Column {
            Text(info.type, style = MaterialTheme.typography.titleSmall)
            if (info.fingerprint.isNotEmpty()) {
                Text(info.fingerprint, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                if (info.publicKey.isNotEmpty()) "The server must have its public key in ~/.ssh/authorized_keys. Kept encrypted on this phone."
                else "Kept encrypted on this phone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (info != null && info.publicKey.isNotEmpty()) {
            AssistChip(onClick = { copyPublicKey(info.publicKey) }, label = { Text("Copy public key") })
        }
        // Key files have no type of their own, so any file can be picked and is checked afterwards.
        AssistChip(onClick = { pickFile.launch(arrayOf("*/*")) }, label = { Text("Choose file") })
        AssistChip(onClick = { pasting = !pasting; problem = null }, label = { Text("Paste") })
        AssistChip(
            onClick = { scope.launch { take(withContext(Dispatchers.Default) { SshKeys.generate() }) } },
            label = { Text(if (info == null) "Create new" else "Replace with new") },
        )
    }
    if (pasting) {
        // Never shown in full or saved: it goes as soon as it is recognised as a key.
        OutlinedTextField(
            value = "",
            onValueChange = { text ->
                take(text)
                if (problem == null) pasting = false
            },
            label = { Text("Paste the private key here") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
    }
    problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
}

/** The text of a key file, or null when it cannot be read or is too big to be one. */
private fun readKeyFile(context: Context, uri: Uri): String? = try {
    context.contentResolver.openInputStream(uri)?.use { input ->
        val buffer = ByteArray(SshKeys.MAX_LENGTH + 1)
        var length = 0
        while (length < buffer.size) {
            val read = input.read(buffer, length, buffer.size - length)
            if (read < 0) break
            length += read
        }
        if (length > SshKeys.MAX_LENGTH) "" else String(buffer, 0, length)
    }
} catch (_: Exception) {
    null
}

/** A password or passphrase, hidden unless the eye is tapped. */
@Composable
internal fun SecretField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    show: Boolean,
    onToggleShow: () -> Unit,
    supporting: String = "Kept encrypted on this phone",
) = OutlinedTextField(
    value = value,
    onValueChange = onChange,
    label = { Text(label) },
    singleLine = true,
    visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
    trailingIcon = {
        IconButton(onClick = onToggleShow) {
            Icon(if (show) Icons.Default.VisibilityOff else Icons.Default.Visibility, if (show) "Hide" else "Show")
        }
    },
    supportingText = { Text(supporting) },
    modifier = Modifier.fillMaxWidth(),
)

@Composable
private fun DriveField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier.fillMaxWidth(),
    placeholder: String? = null,
    supporting: String? = null,
    type: KeyboardType = KeyboardType.Text,
) = OutlinedTextField(
    value = value,
    onValueChange = onChange,
    label = { Text(label) },
    placeholder = placeholder?.let { { Text(it) } },
    supportingText = supporting?.let { { Text(it) } },
    singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = ImeAction.Next, autoCorrectEnabled = false),
    modifier = modifier,
)

/**
 * A drive's server showed a different SSH host key or TLS certificate from the one accepted the
 * first time. Nothing is sent to it until the user decides.
 */
@Composable
internal fun IdentityChangedDialog(vm: BrowserViewModel, dialog: BrowserDialog.IdentityChanged, close: () -> Unit) {
    val server = dialog.server
    val what = if (server.protocol == Protocol.SFTP) "host key" else "certificate"
    AlertDialog(
        onDismissRequest = close,
        icon = { Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.error) },
        title = { Text("${server.title} has a new identity") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("The server at ${server.host} showed a different $what from the one FileFold accepted the first time it connected.")
                Text(
                    "That is expected after the server is reinstalled or its $what is renewed. It can also mean someone is " +
                        "intercepting the connection to read your password. Only continue if you know why it changed.",
                )
                Text("New fingerprint", style = MaterialTheme.typography.labelLarge)
                SelectionContainer {
                    Text(dialog.newFingerprint, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.trustIdentity(server, dialog.newFingerprint); close() }) {
                Text("Trust the new $what", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
    )
}
