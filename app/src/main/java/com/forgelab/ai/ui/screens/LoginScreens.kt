package com.forgelab.ai.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.forgelab.ai.ui.components.ErrorBanner
import com.forgelab.ai.ui.components.GlassCard
import com.forgelab.ai.ui.components.NeonButton
import com.forgelab.ai.ui.theme.BorderSoft
import com.forgelab.ai.ui.theme.Midnight
import com.forgelab.ai.ui.theme.NeonCyan
import com.forgelab.ai.ui.theme.TextMuted
import com.forgelab.ai.ui.theme.TextPrimary
import com.forgelab.ai.ui.theme.TextSecondary

@Composable
private fun BrandMark() {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF0C1B3A), Color(0xFF0A2A38))))
                .padding(1.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("F", color = NeonCyan, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(16.dp))
        Text("ForgeLab AI", style = MaterialTheme.typography.displaySmall, color = TextPrimary)
        Spacer(Modifier.height(4.dp))
        Text(
            "VPS control plane · SSH · AI operations",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun SecretField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    keyboardType: KeyboardType = KeyboardType.Password,
    imeAction: ImeAction = ImeAction.Next
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        trailingIcon = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    contentDescription = if (visible) "Hide" else "Show",
                    tint = TextMuted
                )
            }
        },
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = NeonCyan,
            unfocusedBorderColor = BorderSoft,
            focusedLabelColor = NeonCyan,
            unfocusedLabelColor = TextMuted,
            cursorColor = NeonCyan,
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary
        )
    )
}

@Composable
private fun PlainField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = NeonCyan,
            unfocusedBorderColor = BorderSoft,
            focusedLabelColor = NeonCyan,
            unfocusedLabelColor = TextMuted,
            cursorColor = NeonCyan,
            focusedTextColor = TextPrimary,
            unfocusedTextColor = TextPrimary
        )
    )
}

@Composable
private fun AuthScaffold(content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF071026), Midnight, Color(0xFF04070F))))
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) { content() }
    }
}

@Composable
fun LoginScreen(
    busy: Boolean,
    error: String?,
    onLogin: (String, String) -> Unit,
    onClearError: () -> Unit
) {
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    AuthScaffold {
        BrandMark()
        Spacer(Modifier.height(32.dp))
        GlassCard(Modifier.fillMaxWidth()) {
            Column {
                Text("Sign in", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                Spacer(Modifier.height(4.dp))
                Text("Credentials are verified locally with Argon2id.", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                Spacer(Modifier.height(18.dp))
                if (error != null) {
                    ErrorBanner(error, onDismiss = onClearError)
                    Spacer(Modifier.height(12.dp))
                }
                PlainField(username, { username = it }, "Username", imeAction = ImeAction.Next)
                Spacer(Modifier.height(12.dp))
                SecretField(password, { password = it }, "Password", imeAction = ImeAction.Done)
                Spacer(Modifier.height(20.dp))
                NeonButton("Sign in", { onLogin(username, password) }, Modifier.fillMaxWidth(), loading = busy)
            }
        }
        Spacer(Modifier.height(24.dp))
        Text(
            "Power By ForgeLab Team",
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted
        )
    }
}

@Composable
fun SetupScreen(busy: Boolean, error: String?, onCreate: (String, String, String, String) -> Unit, onClearError: () -> Unit) {
    var username by remember { mutableStateOf("owner") }
    var displayName by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }

    AuthScaffold {
        BrandMark()
        Spacer(Modifier.height(28.dp))
        GlassCard(Modifier.fillMaxWidth(), accent = NeonCyan) {
            Column {
                Text("First-run setup", style = MaterialTheme.typography.titleLarge, color = NeonCyan)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Create the Owner account. There is no default password in this build.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
                Spacer(Modifier.height(18.dp))
                if (error != null) {
                    ErrorBanner(error, onDismiss = onClearError)
                    Spacer(Modifier.height(12.dp))
                }
                PlainField(username, { username = it }, "Username")
                Spacer(Modifier.height(10.dp))
                PlainField(displayName, { displayName = it }, "Display name (optional)")
                Spacer(Modifier.height(10.dp))
                SecretField(password, { password = it }, "Password (min 10 chars, letter + digit)")
                Spacer(Modifier.height(10.dp))
                SecretField(confirm, { confirm = it }, "Confirm password", imeAction = ImeAction.Done)
                Spacer(Modifier.height(20.dp))
                NeonButton("Create Owner account", { onCreate(username, displayName, password, confirm) }, Modifier.fillMaxWidth(), loading = busy)
            }
        }
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (busy) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), color = NeonCyan, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text("Password hashing uses Argon2id (32 MiB, t=3).", style = MaterialTheme.typography.labelSmall, color = TextMuted)
        }
    }
}
