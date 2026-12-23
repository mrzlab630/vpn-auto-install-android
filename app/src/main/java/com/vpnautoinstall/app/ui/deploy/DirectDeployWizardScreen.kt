package com.vpnautoinstall.app.ui.deploy

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vpnautoinstall.app.ui.components.*
import com.vpnautoinstall.core.model.*
import com.vpnautoinstall.core.util.HostPort

@Composable
internal fun DirectDeployWizardScreen(
    onExit: () -> Unit,
    onLock: () -> Unit,
    onQr: (String) -> Unit,
    vm: DirectDeployViewModel = viewModel(),
) {
    val step = vm.step
    BackHandler { vm.back(onExit) }
    Column(
        Modifier.screenWidth().fillMaxHeight().imePadding()
            .padding(horizontal = KitTokens.ScreenPadding).padding(top = KitTokens.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(KitTokens.SectionGap),
    ) {
        ScreenHeader(step.title, onLock, onBack = { vm.back(onExit) })
        if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        key(step) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(bottom = KitTokens.SectionGap),
                verticalArrangement = Arrangement.spacedBy(KitTokens.SectionGap),
            ) {
                StepProgressCard(
                    DirectStep.entries.map { it.title }, step.ordinal + 1, title = "Свой сервер",
                    done = vm.savedId != null, failed = vm.error != null,
                )
                when (step) {
                    DirectStep.SSH -> EndpointForm(vm)
                    DirectStep.SETTINGS -> ProtocolForm(vm.vpn) { vm.vpn = it }
                    DirectStep.PROGRESS -> InstallProgress(vm, onQr)
                }
                vm.error?.let { ErrorBanner(it) }
                when (step) {
                    DirectStep.SSH -> Button(
                        onClick = { vm.checkSsh() }, enabled = !vm.busy, modifier = Modifier.fillMaxWidth(),
                    ) { Text("Проверить SSH") }
                    DirectStep.SETTINGS -> Button(onClick = vm::install, modifier = Modifier.fillMaxWidth()) {
                        Text("Установить VPN")
                    }
                    DirectStep.PROGRESS -> if (!vm.busy) {
                        OutlinedButton(onClick = { vm.back(onExit) }, modifier = Modifier.fillMaxWidth()) {
                            Text("К серверам")
                        }
                    }
                }
            }
        }
    }
    vm.challenge?.let { challenge ->
        ConfirmActionDialog(
            title = "Подтверждение SSH",
            confirmLabel = "Доверять ключу",
            onDismiss = { vm.edit(vm.ssh) },
            onConfirm = { vm.checkSsh(approve = true) },
            enabled = !vm.busy,
        ) {
            Text("Сверьте отпечаток ключа ${HostPort.format(challenge.host, challenge.port)} с консолью провайдера.")
            Detail(challenge.algorithm)
            Text(challenge.actualFingerprint, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun EndpointForm(vm: DirectDeployViewModel) {
    val ssh = vm.ssh
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt) { vm.loadKeys() }
    ObsidianCard {
        SectionHeader("Доступ к VPS")
        Field("IP-адрес или домен", ssh.host) { vm.edit(ssh.copy(host = it)) }
        NumberField("Порт SSH", ssh.port) { vm.edit(ssh.copy(port = it)) }
        Field("Пользователь", ssh.user) { vm.edit(ssh.copy(user = it)) }
        Choices(listOf(false, true), ssh.keyId != null, { if (it) "Ключ из хранилища" else "Пароль" }) {
            vm.edit(ssh.copy(keyId = if (it) vm.keys.keys.firstOrNull().orEmpty() else null, password = SecretString("")))
        }
        if (vm.keysFailed) {
            ErrorBanner("Не удалось открыть ключи SSH.") { attempt++ }
        } else if (ssh.keyId != null) {
            if (vm.keys.isEmpty()) Detail("Создайте ключ в разделе «Настройки → SSH-ключи».")
            else Choices(vm.keys.keys.toList(), ssh.keyId, { vm.keys[it].orEmpty() }) { vm.edit(ssh.copy(keyId = it)) }
        }
        if (ssh.keyId == null || ssh.user != "root") {
            Field(if (ssh.keyId == null) "Пароль SSH" else "Пароль sudo (если нужен)",
                ssh.password.reveal(), KeyboardType.Password) { vm.edit(ssh.copy(password = SecretString(it))) }
        }
    }
    ObsidianCard {
        InlineToggleRow("Через прокси", ssh.proxy != null) {
            vm.edit(ssh.copy(proxy = if (it) ProxyConfig(ProxyType.SOCKS5H, "", 1080) else null))
        }
        ssh.proxy?.let { proxy ->
            fun change(value: ProxyConfig) = vm.edit(ssh.copy(proxy = value))
            Choices(ProxyType.entries, proxy.type, { it.name }) { change(proxy.copy(type = it)) }
            Field("Адрес прокси", proxy.host) { change(proxy.copy(host = it.trim())) }
            NumberField("Порт прокси", proxy.port) { change(proxy.copy(port = it)) }
            Field("Логин (необязательно)", proxy.username.orEmpty()) { change(proxy.copy(username = it.ifBlank { null })) }
            Field("Пароль прокси", proxy.password?.reveal().orEmpty(), KeyboardType.Password) {
                change(proxy.copy(password = it.takeIf(String::isNotEmpty)?.let(::SecretString)))
            }
        }
    }
}

@Composable
private fun ProtocolForm(settings: VpnSettings, change: (VpnSettings) -> Unit) {
    val kind = VpnProtocol.fromId(settings.protocol)
    ObsidianCard {
        StatusPill("SSH проверен", Tone.OK)
        ProtocolSelector(kind) { protocol ->
            change(VpnSettings(
                protocol = protocol.id, port = settings.port, prefix = settings.prefix,
                profileCount = settings.profileCount,
                tlsMode = if (protocol == VpnProtocol.NAIVEPROXY) TlsMode.ACME else TlsMode.SELF_SIGNED,
            ))
        }
        NumberField("Порт VPN", settings.listenPort) { change(settings.copy(port = it)) }
        when (kind) {
            VpnProtocol.HYSTERIA2 -> {
                Choices(TlsMode.entries, settings.tlsMode, { if (it == TlsMode.ACME) "ACME" else "Самоподписанный" }) {
                    change(settings.copy(tlsMode = it))
                }
                Field("Домен · SNI", settings.domain) { change(settings.copy(domain = it.trim())) }
                Field("URL маскировки", settings.masqueradeUrl) { change(settings.copy(masqueradeUrl = it.trim())) }
                InlineToggleRow("Salamander · обфускация", settings.obfuscate) { change(settings.copy(obfuscate = it)) }
                InlineToggleRow("Смена портов", settings.portHopping) { change(settings.copy(portHopping = it)) }
                if (settings.portHopping) {
                    NumberField("Первый порт", settings.hopStart) { change(settings.copy(hopStart = it)) }
                    NumberField("Последний порт", settings.hopEnd) { change(settings.copy(hopEnd = it)) }
                }
            }
            VpnProtocol.VLESS_REALITY -> RealityFields(settings, change)
            VpnProtocol.NAIVEPROXY -> {
                Choices(NaiveTransport.entries, settings.naiveTransport, { it.name }) {
                    change(settings.copy(naiveTransport = it))
                }
                Field("Домен", settings.domain) { change(settings.copy(domain = it.trim())) }
                Field("Reverse proxy · URL (необязательно)", settings.reverseProxy) { change(settings.copy(reverseProxy = it.trim())) }
                if (settings.reverseProxy.isEmpty()) {
                    Detail("Статическая страница маскировки")
                    Choices(StaticPage.entries, settings.staticPage, { it.name.lowercase() }) {
                        change(settings.copy(staticPage = it))
                    }
                }
            }
        }
        if (kind == VpnProtocol.NAIVEPROXY || kind == VpnProtocol.HYSTERIA2 && settings.tlsMode == TlsMode.ACME) {
            Detail("Для ACME укажите домен, который уже направлен на этот сервер.")
            Field("Электронная почта ACME", settings.acmeEmail, KeyboardType.Email) {
                change(settings.copy(acmeEmail = it.trim()))
            }
        }
    }
    ObsidianCard {
        SectionHeader("Профили клиентов")
        Field("Префикс имени", settings.prefix) { change(settings.copy(prefix = it.trim())) }
        NumberField("Количество · от 1 до 100", settings.profileCount) { change(settings.copy(profileCount = it)) }
        InlineToggleRow("Переустановить", settings.reinstall) { change(settings.copy(reinstall = it)) }
        if (settings.reinstall) StatusPill("Существующая конфигурация будет заменена.", Tone.WARN)
    }
}

@Composable
private fun RealityFields(settings: VpnSettings, change: (VpnSettings) -> Unit) {
    Choices(RealityTransport.entries, settings.realityTransport, { if (it == RealityTransport.TCP) "TCP Vision" else "XHTTP" }) {
        change(settings.copy(realityTransport = it))
    }
    Field("Домен донора", settings.realityDest) { change(settings.copy(realityDest = it.trim())) }
    NumberField("Порт донора", settings.realityDestPort) { change(settings.copy(realityDestPort = it)) }
    Field("SNI (по умолчанию домен донора)", settings.sni) { change(settings.copy(sni = it.trim())) }
    Field("Отпечаток клиента", settings.realityFingerprint) { change(settings.copy(realityFingerprint = it.trim())) }
    if (settings.realityTransport == RealityTransport.XHTTP) {
        Field("Путь XHTTP", settings.xhttpPath) { change(settings.copy(xhttpPath = it)) }
        Detail("Режим XHTTP")
        Choices(listOf("auto", "packet-up", "stream-up", "stream-one"), settings.xhttpMode, { it }) {
            change(settings.copy(xhttpMode = it))
        }
        InlineToggleRow("Мультиплексирование xmux", settings.xhttpXmux) { change(settings.copy(xhttpXmux = it)) }
    }
}

@Composable
private fun InstallProgress(vm: DirectDeployViewModel, onQr: (String) -> Unit) {
    val logs by vm.logs.collectAsStateWithLifecycle()
    val id = vm.savedId
    ObsidianCard {
        when {
            id != null -> {
                StatusPill("Готово", Tone.OK)
                SectionHeader("Профили сохранены: ${vm.vpn.profileCount}")
                Button(onClick = { onQr(id) }, modifier = Modifier.fillMaxWidth()) { Text("Показать QR") }
            }
            vm.busy -> StatusPill("Настраиваем сервер…", Tone.INFO)
            else -> StatusPill("Установку не удалось завершить", Tone.BAD)
        }
        Detail("Журнал установки")
        Text(logs.takeLast(12).joinToString("\n"), fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Field(label: String, value: String, keyboard: KeyboardType = KeyboardType.Text, change: (String) -> Unit) {
    OutlinedTextField(
        value, change, Modifier.fillMaxWidth(), singleLine = true, label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        visualTransformation = if (keyboard == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None,
    )
}

@Composable
private fun NumberField(label: String, value: Int, change: (Int) -> Unit) {
    Field(label, if (value == 0) "" else value.toString(), KeyboardType.Number) {
        if (it.length <= 5 && it.all(Char::isDigit)) change(it.toIntOrNull() ?: 0)
    }
}

@Composable
private fun <T> Choices(options: List<T>, value: T, label: (T) -> String, change: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(KitTokens.CompactGap)) {
        options.forEach { item ->
            FilterChip(selected = item == value, onClick = { change(item) }, label = { Text(label(item)) })
        }
    }
}
