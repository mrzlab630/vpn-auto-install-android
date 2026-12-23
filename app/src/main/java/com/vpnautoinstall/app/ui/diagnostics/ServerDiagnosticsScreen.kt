package com.vpnautoinstall.app.ui.diagnostics

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vpnautoinstall.app.R
import com.vpnautoinstall.app.ui.components.*
import com.vpnautoinstall.app.ui.util.SensitiveClipboard
import com.vpnautoinstall.core.model.Diagnostics
import com.vpnautoinstall.core.model.Headline
import com.vpnautoinstall.core.model.ProbeParam
import com.vpnautoinstall.core.model.ProbeState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ServerDiagnosticsScreen(
    serverId: String,
    onBack: () -> Unit,
    onLock: () -> Unit,
    onQr: (Int) -> Unit,
    vm: DiagnosticsViewModel = viewModel(),
) {
    BackHandler(onBack = onBack)
    val active by vm.active.collectAsStateWithLifecycle()
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(serverId, active, attempt) { vm.reload() }
    val server = vm.servers?.firstOrNull { it.id == serverId }
    Column(
        Modifier.screenWidth().fillMaxHeight().verticalScroll(rememberScrollState()).padding(KitTokens.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(KitTokens.SectionGap),
    ) {
        ScreenHeader(server?.name ?: "Сервер", onLock, onBack)
        when {
            vm.failed -> ErrorBanner(stringResource(R.string.vault_error)) { attempt++ }
            vm.servers == null -> CircularProgressIndicator()
            server == null -> ErrorBanner("Сервер не найден.")
            else -> {
                Detail("${server.host} · ${server.label}")
                val report = vm.results[serverId]
                val busy = serverId in vm.checking && report == null
                DiagnosticsPanel(report, busy, vm.checking.isEmpty(), "Проверить") { vm.check(setOf(serverId)) }
                vm.error?.let { ErrorBanner(it) }
                Profiles(server, vm, onQr)
                RemoveServer(server, vm, onBack)
            }
        }
    }
}

@Composable
internal fun DiagnosticsPanel(
    report: Diagnostics?,
    checking: Boolean,
    enabled: Boolean,
    action: String,
    onCheck: () -> Unit,
) {
    ObsidianCard(high = true) {
        if (report != null) {
            VerdictPill(report)
            SectionHeader(report.verdict)
            if (report.headline == Headline.OK && report.params.any { it.state != ProbeState.OK }) {
                Detail("Не все проверки пройдены. В подробностях указано, что не удалось подтвердить.")
            }
        } else {
            SectionHeader(if (checking) "Проверяем соединение…" else "Доступность VPN")
            Detail("Проверим порты с устройства и, если есть доступ по SSH, состояние на VPS.")
        }
        if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())
        Button(onClick = onCheck, enabled = enabled && !checking, modifier = Modifier.fillMaxWidth()) {
            Text(action)
        }
    }
    if (report != null) Breakdown(report)
}

private fun verdictTone(report: Diagnostics) = when (report.headline) {
    Headline.DOWN, Headline.ERROR -> Tone.BAD
    Headline.OK -> if (report.params.any { it.state == ProbeState.BAD || it.state == ProbeState.WARN })
        Tone.WARN else Tone.OK
    Headline.EXTERNAL -> Tone.CLOUD
    else -> Tone.WARN
}

@Composable
internal fun VerdictPill(report: Diagnostics) {
    val label = when (report.headline) {
        Headline.OK -> if (report.params.all { it.state == ProbeState.OK }) "В норме" else "Частичная проверка"
        Headline.DOWN -> "Проблема на VPS"
        Headline.DPI -> "DPI / ТСПУ"
        Headline.BLOCKED -> "Возможна блокировка"
        Headline.CERT -> "Проверить TLS"
        Headline.ERROR -> "Ошибка SSH"
        Headline.EXTERNAL -> "Без SSH"
    }
    StatusPill(label, verdictTone(report))
}

@Composable
private fun Breakdown(report: Diagnostics) {
    var expanded by remember { mutableStateOf(true) }
    var selected by remember(report) { mutableStateOf<ProbeParam?>(null) }
    val (ssh, device) = report.params.partition { it.key in setOf("ssh", "service", "socket", "hopping") }
    ObsidianCard {
        SectionHeader("Диагностика состояния",
            Modifier.clickable { expanded = !expanded }.heightIn(min = KitTokens.TouchTarget)) {
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                if (expanded) "Свернуть" else "Развернуть")
        }
        if (expanded) {
            ProbeGroup("Через SSH", ssh) { selected = it }
            if (ssh.isNotEmpty() && device.isNotEmpty()) HorizontalDivider()
            ProbeGroup("С устройства · без SSH-прокси", device) { selected = it }
        }
    }
    selected?.let { param ->
        FormSheet(param.title, { selected = null }) {
            Text(param.detail)
            Text(param.explanation)
            param.latencyMs?.let { Detail("Время проверки: $it мс") }
            TextButton(onClick = { selected = null }) { Text("Понятно") }
        }
    }
}

@Composable
private fun ProbeGroup(title: String, params: List<ProbeParam>, onSelect: (ProbeParam) -> Unit) {
    if (params.isNotEmpty()) SectionHeader(title)
    for (param in params) {
        val (label, tone) = when (param.state) {
            ProbeState.OK -> "В норме" to Tone.OK
            ProbeState.WARN -> "Внимание" to Tone.WARN
            ProbeState.BAD -> "Ошибка" to Tone.BAD
            ProbeState.SKIP -> "Пропуск" to Tone.NEUTRAL
        }
        Row(Modifier.fillMaxWidth().clickable { onSelect(param) }.heightIn(min = KitTokens.TouchTarget),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(KitTokens.RowGap)) {
            Column(Modifier.weight(1f)) {
                Text(param.title, style = MaterialTheme.typography.titleSmall)
                Detail(param.detail)
            }
            Column(horizontalAlignment = Alignment.End) {
                StatusPill(label, tone)
                param.latencyMs?.let { Text("$it мс", style = MaterialTheme.typography.labelMedium) }
            }
        }
    }
}

private val ProbeParam.title get() = when (key) {
    "ssh" -> "Соединение SSH"
    "service" -> "Служба VPN"
    "socket" -> "Сокет на VPS"
    "hopping" -> "Смена портов"
    "direct_ip" -> "IP и порт SSH"
    "vpn_tcp" -> "TCP · порт VPN"
    "tls_sni" -> "TLS / SNI"
    "vpn_udp" -> "UDP / QUIC"
    else -> key
}

private val ProbeParam.explanation get() = when (reason) {
    "no_ssh" -> "Нет сохранённых данных для входа. Без состояния службы на VPS нельзя установить причину недоступности."
    "ssh_error" -> "Проверьте доступ, ключ сервера, настройки SSH и прокси. Ошибка SSH сама по себе не доказывает блокировку."
    "inactive" -> "Служба VPN остановлена. Проверьте конфигурацию и журнал службы на сервере."
    "no_socket" -> "На VPS нет открытого сокета службы. Сверьте порт и транспорт с настройками VPN."
    "not_detected" -> "Проверка по SSH не нашла установленную службу. Проверена только доступность SSH."
    "no_hopping" -> "На VPS не найдены ожидаемые правила перенаправления диапазона портов."
    "timeout", "reset", "refused" -> "Не удалось открыть TCP-соединение. Проверьте порт, правила файрвола и доступ из другой сети."
    "dns" -> "Системный DNS не смог определить адрес сервера в текущей сети."
    "dpi_eof", "dpi_timeout" -> "TCP доступен, но согласование TLS с именем сервера прервалось. Сравните результат в другой сети."
    "cert", "tls_proto" -> "Проверьте имя SNI, цепочку сертификата, дату устройства, поддержку TLS 1.3 и HTTP/2."
    "no_tcp" -> "Для согласования TLS сначала нужно установить TCP-соединение."
    "no_sni" -> "В настройках нет имени сервера для проверки сертификата."
    "unsupported" -> "Системный TLS не поддерживает полную проверку. Пропуск не означает блокировку."
    "salamander" -> "Salamander маскирует Hysteria 2. Сервер не обязан отвечать на обычный пакет QUIC, поэтому проверка пропущена."
    "no_reply", "icmp" -> "Ответ QUIC не получен. Причиной может быть фильтрация UDP, облачный файрвол или поведение сервера."
    "not_quic" -> "Получен UDP-пакет без длинного заголовка QUIC. Доступность QUIC не подтверждена."
    "oserror" -> "Системная ошибка сети. Проверьте подключение устройства и повторите проверку."
    else -> when (key) {
        "ssh" -> "Состояние получено по SSH с проверкой ключа сервера. Для этого соединения может использоваться прокси."
        "service" -> "Система управления службами на VPS сообщает, что служба запущена."
        "socket" -> "Служба слушает порт на самом VPS. Это не гарантирует доступ извне."
        "hopping" -> "Обнаружены правила смены портов на VPS."
        "direct_ip" -> "Устройство открыло TCP-соединение с портом SSH напрямую, без входа и без SSH-прокси."
        "vpn_tcp" -> "Устройство смогло подключиться к TCP-порту VPN через текущую сеть."
        "tls_sni" -> "Согласованы TLS 1.3 и HTTP/2 с проверкой сертификата для имени SNI."
        else -> "Получен ответ с длинным заголовком QUIC. Это не проверка авторизации VPN."
    }
}

@Composable
private fun Profiles(server: ServerRow, vm: DiagnosticsViewModel, onQr: (Int) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var copied by remember(server.id) { mutableStateOf<Boolean?>(null) }
    fun export(index: Int, share: Boolean) {
        scope.launch {
            copied = try {
                val uri = vm.profileUri(server.id, index)
                if (share) {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, uri)
                    context.startActivity(Intent.createChooser(send, "Поделиться профилем"))
                    null
                } else {
                    SensitiveClipboard.copy(context, uri)
                    true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
        }
    }
    ObsidianCard {
        SectionHeader("Профили (${server.profiles.size})")
        if (server.profiles.isEmpty()) Detail("Нет сохранённых профилей.")
        else Detail("Ссылки и QR-коды дают доступ к VPN. Передавайте их только доверенным людям.")
        if (copied == true) StatusPill("Ссылка скопирована.", Tone.OK)
        if (copied == false) ErrorBanner("Не удалось передать профиль.")
        server.profiles.forEachIndexed { index, name ->
            Text(name)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { export(index, false) }) { Text("Коп.") }
                TextButton(onClick = { onQr(index) }) { Text("QR") }
                TextButton(onClick = { export(index, true) }) { Text("Подел.") }
            }
        }
    }
}

@Composable
private fun RemoveServer(server: ServerRow, vm: DiagnosticsViewModel, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val colors = MaterialTheme.colorScheme
    TextButton(onClick = { confirm = true }, enabled = !removing && server.id !in vm.checking,
        modifier = Modifier.fillMaxWidth()) {
        Text("Удалить из библиотеки", color = colors.error)
    }
    error?.let { ErrorBanner(it) }
    if (confirm) ConfirmActionDialog(
        title = "Удалить ${server.name}?",
        confirmLabel = "Удалить",
        destructive = true,
        onDismiss = { confirm = false },
        onConfirm = {
            confirm = false
            removing = true
            scope.launch {
                try {
                    if (vm.remove(server.id)) onBack()
                    else error = "Сначала завершите или отмените установку в Vultr."
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    error = "Не удалось удалить запись из хранилища."
                } finally {
                    removing = false
                }
            }
        },
    ) {
        Text("Данные доступа и профили будут удалены с устройства. VPS и служба VPN останутся без изменений.")
    }
}
