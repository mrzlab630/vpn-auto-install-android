package com.vpnautoinstall.app.ui.diagnostics

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.vpnautoinstall.app.config.AppConfig.Ui
import com.vpnautoinstall.app.ui.theme.Aurora
import com.vpnautoinstall.app.ui.util.SensitiveClipboard
import com.vpnautoinstall.app.ui.vultr.Detail
import com.vpnautoinstall.app.ui.vultr.Panel
import com.vpnautoinstall.app.ui.vultr.Pill
import com.vpnautoinstall.app.ui.vultr.VultrSheet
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
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.widthIn(max = Ui.CONTENT_MAX_WIDTH_DP.dp).fillMaxSize()
            .verticalScroll(rememberScrollState()).padding(Ui.SCREEN_PADDING_DP.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Назад") }
            Column(Modifier.weight(1f)) {
                Text(server?.name ?: "Сервер", style = MaterialTheme.typography.headlineSmall)
                if (server != null) Detail("${server.host} · ${server.label}")
            }
            IconButton(onClick = onLock) { Icon(Icons.Outlined.Lock, "Заблокировать") }
        }
        when {
            vm.failed -> {
                Text("Не удалось открыть хранилище.", color = colors.error)
                TextButton(onClick = { attempt++ }) { Text("Повторить") }
            }
            vm.servers == null -> CircularProgressIndicator()
            server == null -> Text("Сервер не найден.")
            else -> {
                val report = vm.results[serverId]
                val busy = serverId in vm.checking && report == null
                DiagnosticsPanel(report, busy, vm.checking.isEmpty(), "Проверить") { vm.check(setOf(serverId)) }
                vm.error?.let { Text(it, color = colors.error) }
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
    val colors = MaterialTheme.colorScheme
    val accent = report?.let { verdictColor(it) } ?: colors.primary
    Column(
        Modifier.fillMaxWidth().background(
            Brush.linearGradient(listOf(accent.copy(alpha = 0.18f), colors.surfaceContainerHigh)),
            MaterialTheme.shapes.large,
        ).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (report != null) {
            VerdictPill(report)
            Text(report.verdict, style = MaterialTheme.typography.headlineSmall)
            if (report.headline == Headline.OK && report.params.any { it.state != ProbeState.OK }) {
                Detail("Не все проверки пройдены. В подробностях указано, что не удалось подтвердить.")
            }
        } else {
            Text(if (checking) "Проверяем соединение…" else "Доступность VPN",
                style = MaterialTheme.typography.headlineSmall)
            Detail("Проверим порты с устройства и, если есть доступ по SSH, состояние на VPS.")
        }
        if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())
        Button(onClick = onCheck, enabled = enabled && !checking, modifier = Modifier.fillMaxWidth()) {
            Text(action)
        }
    }
    if (report != null) Breakdown(report)
}

@Composable
private fun verdictColor(report: Diagnostics) = when (report.headline) {
    Headline.DOWN, Headline.ERROR -> MaterialTheme.colorScheme.error
    Headline.OK -> if (report.params.any { it.state == ProbeState.BAD || it.state == ProbeState.WARN })
        Aurora.Warning else Aurora.Success
    Headline.EXTERNAL -> MaterialTheme.colorScheme.secondary
    else -> Aurora.Warning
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
    Pill(label, verdictColor(report))
}

@Composable
private fun Breakdown(report: Diagnostics) {
    var expanded by remember { mutableStateOf(true) }
    var selected by remember(report) { mutableStateOf<ProbeParam?>(null) }
    val (ssh, device) = report.params.partition { it.key in setOf("ssh", "service", "socket", "hopping") }
    Panel {
        Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("Диагностика состояния", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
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
        VultrSheet(param.title, { selected = null }) {
            Text(param.detail)
            Text(param.explanation)
            param.latencyMs?.let { Detail("Время проверки: $it мс") }
            TextButton(onClick = { selected = null }) { Text("Понятно") }
        }
    }
}

@Composable
private fun ProbeGroup(title: String, params: List<ProbeParam>, onSelect: (ProbeParam) -> Unit) {
    if (params.isNotEmpty()) Text(title, color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.labelLarge)
    for (param in params) {
        val (label, icon, tint) = when (param.state) {
            ProbeState.OK -> Triple("В норме", Icons.Outlined.CheckCircle, Aurora.Success)
            ProbeState.WARN -> Triple("Внимание", Icons.Outlined.WarningAmber, Aurora.Warning)
            ProbeState.BAD -> Triple("Ошибка", Icons.Outlined.ErrorOutline, MaterialTheme.colorScheme.error)
            ProbeState.SKIP -> Triple("Пропуск", Icons.Outlined.Info, MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth().clickable { onSelect(param) }.heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f)) {
                Text(param.title, style = MaterialTheme.typography.titleSmall)
                Detail(param.detail)
            }
            Column(horizontalAlignment = Alignment.End) {
                Pill(label, tint)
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
    var notice by remember(server.id) { mutableStateOf<String?>(null) }
    fun export(index: Int, share: Boolean) {
        scope.launch {
            notice = try {
                val uri = vm.profileUri(server.id, index)
                if (share) {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, uri)
                    context.startActivity(Intent.createChooser(send, "Поделиться профилем"))
                    null
                } else {
                    SensitiveClipboard.copy(context, uri)
                    "Ссылка скопирована."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                "Не удалось передать профиль."
            }
        }
    }
    Panel {
        Text("Профили (${server.profiles.size})", style = MaterialTheme.typography.titleLarge)
        if (server.profiles.isEmpty()) Detail("Нет сохранённых профилей.")
        else Detail("Ссылки и QR-коды дают доступ к VPN. Передавайте их только доверенным людям.")
        notice?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        server.profiles.forEachIndexed { index, name ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f))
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
    error?.let { Text(it, color = colors.error) }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Удалить ${server.name}?") },
        text = { Text("Данные доступа и профили будут удалены с устройства. VPS и служба VPN останутся без изменений.") },
        confirmButton = {
            TextButton(onClick = {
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
            }) { Text("Удалить", color = colors.error) }
        },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Отмена") } },
    )
}
