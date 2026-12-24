package com.parcel.redesign.ui

import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moriafly.salt.ui.*
import com.moriafly.salt.ui.icons.SaltIcons
import androidx.compose.ui.res.painterResource
import com.moriafly.salt.ui.icons.Back
import com.moriafly.salt.ui.dialog.BasicDialog
import com.moriafly.salt.ui.dialog.DialogTitle
import com.moriafly.salt.ui.dialog.YesNoDialog
import com.moriafly.salt.ui.screen.ScreenCard
import com.parcel.redesign.NavController
import com.parcel.redesign.Screen
import com.parcel.redesign.SingleLineItemEdit
import com.parcel.redesign.SubPage
import com.parcel.redesign.TypeScale
import com.parcel.redesign.data.ProcessResult
import com.parcel.redesign.data.Store
import com.parcel.redesign.util.BackupManager
import com.parcel.redesign.util.dateToString
import com.parcel.redesign.util.formatCode
import kotlinx.coroutines.launch
import java.util.Calendar

/* ============================================================================
 * 数据与统计（设置页一级目录直接并列两个入口）
 *   - 数据备份与恢复：本地数据备份 + WebDAV 云端备份
 *   - 历史统计（二级）：年份切换 + 本月/本年统计 + 热力图 + 取件历史入口
 *   - 取件历史（三级）：按时间倒序，LazyColumn 懒加载
 * 备份与恢复对象：自定义地址、自己设定的规则。UI 全部按 SaltUI 组件。
 * ============================================================================ */

/** 二级页：数据备份与恢复 —— 本地 + 云端两侧，弹窗/输入框/按钮/圆角全部对齐 SaltUI 官方 */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun BackupScreen(nav: NavController, context: Context, onDataChanged: () -> Unit) {
    val scope = rememberCoroutineScope()
    var webdavUrl by remember { mutableStateOf(Store.getWebdavUrl(context)) }
    var webdavUser by remember { mutableStateOf(Store.getWebdavUser(context)) }
    var webdavPass by remember { mutableStateOf(Store.getWebdavPass(context)) }
    var showWebdavConfig by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var confirmCloudRestore by remember { mutableStateOf(false) }
    var pendingLocalJson by remember { mutableStateOf<String?>(null) }

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

    // 本地导出：SAF 创建文档写入 JSON
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(BackupManager.exportJson(context).toByteArray(Charsets.UTF_8))
                } ?: throw Exception("无法写入文件")
            }.isSuccess
            toast(if (ok) "本地备份已导出" else "导出失败，请重试")
        }
    }
    // 本地恢复：SAF 打开 JSON，读取文本后二次确认
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            }.getOrNull()
            if (text.isNullOrBlank()) toast("读取文件失败或文件为空") else pendingLocalJson = text
        }
    }

    SubPage("数据备份与恢复", nav) {
        ItemOuterTitle(text = "本地数据备份")
        ScreenCard {
            Item(
                onClick = { exportLauncher.launch(BackupManager.defaultFileName()) },
                text = "导出到本机文件",
                sub = "将自定义地址与规则保存为 JSON 文件"
            )
            Item(
                onClick = { importLauncher.launch(arrayOf("application/json", "text/*", "*/*")) },
                text = "从本机文件恢复",
                sub = "选择此前导出的 JSON 备份文件"
            )
        }

        ItemOuterTitle(text = "WebDAV 云端备份")
        ScreenCard {
            Item(
                onClick = { showWebdavConfig = true },
                text = "服务器配置",
                sub = if (webdavUrl.isBlank()) "未配置，支持坚果云 / Nextcloud / NAS 等" else webdavUrl
            )
            Item(
                onClick = {
                    if (webdavUrl.isBlank()) { toast("请先配置 WebDAV 服务器"); return@Item }
                    busy = true
                    scope.launch {
                        val r = BackupManager.backup(context, webdavUrl, webdavUser, webdavPass)
                        busy = false
                        toast(r.getOrElse { it.message ?: "备份失败" })
                    }
                },
                text = "立即备份",
                sub = if (Store.getLastBackupTime(context) > 0)
                    "上次：${dateToString(Store.getLastBackupTime(context))} · 上传自定义地址与规则"
                else "上传自定义地址与规则到云端",
                enabled = !busy
            )
            Item(
                onClick = { if (webdavUrl.isBlank()) toast("请先配置 WebDAV 服务器") else confirmCloudRestore = true },
                text = "从云端恢复",
                sub = "合并云端备份的地址与规则，覆盖前会二次确认",
                enabled = !busy
            )
        }

        ItemOuterTitle(text = "说明")
        ScreenCard {
            Item(
                onClick = {},
                text = "备份范围",
                sub = "仅包含自定义地址与自定义规则，不含系统短信记录",
                arrowType = ItemArrowType.None
            )
        }
    }

    if (showWebdavConfig) {
        WebDavConfigDialog(
            initialUrl = webdavUrl,
            initialUser = webdavUser,
            initialPass = webdavPass,
            busy = busy,
            onDismiss = { showWebdavConfig = false },
            onTest = { u, usr, p ->
                busy = true
                scope.launch {
                    val r = BackupManager.testConnection(context, u, usr, p)
                    busy = false
                    toast(r.getOrElse { it.message ?: "连接失败" })
                    if (r.isSuccess) {
                        webdavUrl = u.trim(); webdavUser = usr.trim(); webdavPass = p
                    }
                }
            },
            onSave = { u, usr, p ->
                Store.saveWebdavConfig(context, u.trim(), usr.trim(), p)
                webdavUrl = u.trim(); webdavUser = usr.trim(); webdavPass = p
                showWebdavConfig = false
                toast("WebDAV 配置已保存")
            }
        )
    }

    if (confirmCloudRestore) {
        YesNoDialog(
            onDismissRequest = { confirmCloudRestore = false },
            onConfirm = {
                confirmCloudRestore = false
                busy = true
                scope.launch {
                    val r = BackupManager.restore(context, webdavUrl, webdavUser, webdavPass)
                    busy = false
                    toast(r.getOrElse { it.message ?: "恢复失败" })
                    if (r.isSuccess) onDataChanged()
                }
            },
            title = "确认恢复数据",
            content = "将从备份中合并自定义地址与规则到本地（保留现有数据，同名覆盖）。继续吗？",
            cancelText = "取消",
            confirmText = "恢复"
        )
    }

    if (pendingLocalJson != null) {
        val json = pendingLocalJson!!
        YesNoDialog(
            onDismissRequest = { pendingLocalJson = null },
            onConfirm = {
                pendingLocalJson = null
                scope.launch {
                    val r = BackupManager.importJson(context, json)
                    toast(r.getOrElse { it.message ?: "恢复失败" })
                    if (r.isSuccess) onDataChanged()
                }
            },
            title = "确认恢复数据",
            content = "将从本地备份文件合并自定义地址与规则到本地（保留现有数据，同名覆盖）。继续吗？",
            cancelText = "取消",
            confirmText = "恢复"
        )
    }
}

/** WebDAV 服务器配置弹窗（SaltUI BasicDialog + DialogTitle + 官方 RoundedColumn 输入框容器 + 官方 Button） */
@OptIn(UnstableSaltUiApi::class)
@Composable
private fun WebDavConfigDialog(
    initialUrl: String,
    initialUser: String,
    initialPass: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onTest: (String, String, String) -> Unit,
    onSave: (String, String, String) -> Unit
) {
    var url by remember { mutableStateOf(initialUrl) }
    var user by remember { mutableStateOf(initialUser) }
    var pass by remember { mutableStateOf(initialPass) }
    val colors = SaltTheme.colors
    BasicDialog(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            DialogTitle("配置 WebDAV 云同步")
            Text(
                "支持坚果云、Nextcloud、OwnCloud、NAS 等标准 WebDAV 服务。",
                fontSize = 12.sp, color = colors.subText, modifier = Modifier.padding(top = 6.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            WebDavField("服务器 URL", url, { url = it }, "https://dav.jianguoyun.com/dav/")
            Spacer(modifier = Modifier.height(10.dp))
            WebDavField("账号 / 用户名", user, { user = it }, "")
            Spacer(modifier = Modifier.height(10.dp))
            WebDavField("密码 / 应用授权码", pass, { pass = it }, "", password = true)
            Spacer(modifier = Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { onTest(url, user, pass) },
                    appearance = ButtonAppearance.Subtle,
                    text = if (busy) "处理中…" else "测试连接",
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = { onSave(url, user, pass) },
                    appearance = ButtonAppearance.Filled,
                    text = "保存",
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Button(onClick = onDismiss, appearance = ButtonAppearance.Subtle, text = "取消", modifier = Modifier.fillMaxWidth())
        }
    }
}

/** 官方输入框容器：先 clip 再 background，保证 subBackground 严格按 medium 圆角裁剪，杜绝直角阴影 */
@OptIn(UnstableSaltUiApi::class)
@Composable
private fun WebDavField(
    label: String, value: String, onChange: (String) -> Unit, hint: String, password: Boolean = false
) {
    val colors = SaltTheme.colors
    Column {
        Text(label, fontSize = 12.sp, color = colors.subText, modifier = Modifier.padding(bottom = 4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(SaltTheme.shapes.medium)
                .background(colors.subBackground)
                .border(Dp.Hairline, colors.stroke, SaltTheme.shapes.medium)
        ) {
            SingleLineItemEdit(
                text = value,
                onChange = onChange,
                hint = hint.ifBlank { null },
                visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                logTag = "WebDAV:$label"
            )
        }
    }
}

/* ============================================================================
 * 历史统计（二级页面：年份切换 + 本月/本年统计 + 热力图 + 取件历史入口）
 * 左右边距全部由 ScreenCard / ItemOuterTitle 统一控制，与设置页一致，不额外叠加 padding。
 * ============================================================================ */

/** 历史统计 / 取件历史的一次性预计算条目：复用 Activity 已加载的 result，
 *  单个 Calendar 遍历一次，避免每条重复建 Calendar、重复读地址映射 SP。 */
data class HistoryEntry(
    val timestamp: Long, val year: Int, val month: Int, val dayOfYear: Int,
    val dayText: String, val time: String,
    val code: String, val address: String, val smsId: String
)

@Composable
internal fun rememberHistoryEntries(context: Context, result: ProcessResult): List<HistoryEntry> =
    remember(result) {
        val mappings = Store.getAddressMappings(context)
        val cal = Calendar.getInstance()
        result.successful.map { d ->
            cal.timeInMillis = d.sms.timestamp
            val y = cal.get(Calendar.YEAR)
            val m = cal.get(Calendar.MONTH) + 1
            val dom = cal.get(Calendar.DAY_OF_MONTH)
            HistoryEntry(
                timestamp = d.sms.timestamp,
                year = y,
                month = m,
                dayOfYear = cal.get(Calendar.DAY_OF_YEAR),
                dayText = "%04d-%02d-%02d".format(y, m, dom),
                time = "%02d:%02d".format(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE)),
                code = formatCode(d.code),
                address = mappings[d.address]?.takeIf { it.isNotBlank() } ?: d.address,
                smsId = d.sms.id
            )
        }
    }

@OptIn(UnstableSaltUiApi::class)
@Composable
fun HistoryStatsScreen(
    nav: NavController, entries: List<HistoryEntry>, year: Int, onYearChange: (Int) -> Unit
) {
    val colors = SaltTheme.colors
    val yearItems = remember(entries, year) { entries.filter { it.year == year } }
    // 按 dayOfYear 分组，供热力图点某天查看当天取件明细
    val dayBuckets = remember(yearItems) { yearItems.groupBy { it.dayOfYear } }
    var selectedDay by remember { mutableStateOf<Int?>(null) }
    val nowCal = Calendar.getInstance()
    val curYear = nowCal.get(Calendar.YEAR)
    val curMonth = nowCal.get(Calendar.MONTH) + 1
    val isCurrentYear = year == curYear
    val monthCount = if (isCurrentYear) yearItems.count { it.month == curMonth } else 0
    val yearCount = yearItems.size
    // 非当年「本月」无意义，改为该年月均，避免出现「本月 0」的误导
    val monthlyAvg = if (yearCount == 0) "0" else "%.1f".format(yearCount / 12f)
    // 按「一年中的第几天」统计当天取件码数量，供热力图 O(1) 查表着色
    val dayCounts = remember(yearItems) {
        IntArray(366).also { arr -> yearItems.forEach { arr[it.dayOfYear - 1]++ } }
    }

    SubPage("历史统计", nav) {
        // 年份切换条：◀ 2026年 ▶（边距与 ScreenCard 一致）
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            YearArrow(forward = false, enabled = year > 2000) { onYearChange(year - 1) }
            Text("$year 年", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
            YearArrow(forward = true, enabled = year < curYear) { onYearChange(year + 1) }
        }

        // 本月 / 本年 统计卡片（先 clip 再 background，裁干净直角）
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            StatCard(
                if (isCurrentYear) "本月" else "月均",
                if (isCurrentYear) monthCount.toString() else monthlyAvg,
                Modifier.weight(1f)
            )
            StatCard("本年", yearCount.toString(), Modifier.weight(1f))
        }

        Spacer(modifier = Modifier.height(16.dp))

        // 全年热力图
        ItemOuterTitle(text = "取件热力图")
        ScreenCard {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp)) {
                Heatmap(year = year, dayCounts = dayCounts, onDayClick = { selectedDay = it })
                Spacer(modifier = Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("少", fontSize = 11.sp, color = colors.subText)
                    Spacer(modifier = Modifier.width(6.dp))
                    for (level in 0..4) {
                        Box(
                            modifier = Modifier.size(11.dp).clip(RoundedCornerShape(2.dp))
                                .background(heatColor(level, colors.highlight, colors.subBackground))
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    Text("多", fontSize = 11.sp, color = colors.subText)
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // 取件历史入口：进入独立的懒加载列表页
        ItemOuterTitle(text = "取件记录")
        ScreenCard {
            Item(
                onClick = { nav.go(Screen.PickHistory) },
                text = "取件历史",
                sub = "$year 年共 $yearCount 件 · 按时间倒序查看"
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        // 年度报告入口：位于取件记录下方，复用同一年份
        ItemOuterTitle(text = "年度总结")
        ScreenCard {
            Item(
                onClick = { nav.go(Screen.AnnualReport) },
                text = "$year 年度总结",
                sub = "回顾这一年的取件数据，可一键分享"
            )
        }
    }

    // 点击热力图某天：查看当天取件明细
    DayDetailDialog(
        year = year, dayOfYear = selectedDay,
        items = selectedDay?.let { dayBuckets[it] }.orEmpty(),
        onDismiss = { selectedDay = null }
    )
}

/** 热力图某天明细弹窗：日期 + 当天取件码/地址/时间列表，SaltUI 风格 */
@OptIn(UnstableSaltUiApi::class)
@Composable
internal fun DayDetailDialog(
    year: Int, dayOfYear: Int?, items: List<HistoryEntry>, onDismiss: () -> Unit
) {
    if (dayOfYear == null) return
    val colors = SaltTheme.colors
    val dateCal = Calendar.getInstance().apply {
        clear()
        set(Calendar.YEAR, year)
        set(Calendar.DAY_OF_YEAR, dayOfYear)
    }
    val dateText = "${dateCal.get(Calendar.MONTH) + 1}月${dateCal.get(Calendar.DAY_OF_MONTH)}日"
    BasicDialog(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            DialogTitle("$dateText · ${items.size} 件")
            Spacer(modifier = Modifier.height(12.dp))
            Column(
                modifier = Modifier.fillMaxWidth().clip(SaltTheme.shapes.medium)
                    .background(colors.subBackground)
                    .border(Dp.Hairline, colors.stroke, SaltTheme.shapes.medium)
            ) {
                items.forEachIndexed { idx, e ->
                    if (idx > 0) Box(
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = SaltTheme.dimens.padding)
                            .height(Dp.Hairline).background(colors.stroke)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = SaltTheme.dimens.padding, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(e.code, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                            Text(e.address, fontSize = 12.sp, color = colors.subText, modifier = Modifier.padding(top = 2.dp))
                        }
                        Text(e.time, fontSize = 12.sp, color = colors.subText)
                    }
                }
            }
            Spacer(modifier = Modifier.height(18.dp))
            Button(
                onClick = onDismiss, appearance = ButtonAppearance.Filled,
                text = "关闭", modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

/* ============================================================================
 * 取件历史（三级页面：年份切换 + 按日期分组 LazyColumn 懒加载，日期与取件码对齐）
 * 沿用识别记录页的独立布局：标题栏与年份条固定，列表区 LazyColumn 按需组合，1000+ 条不卡。
 * ============================================================================ */

private sealed class PickHistoryRow {
    data class DateHeader(val key: String, val text: String) : PickHistoryRow()
    data class CodeItem(val key: String, val code: String, val address: String, val time: String) : PickHistoryRow()
}

@OptIn(UnstableSaltUiApi::class)
@Composable
fun PickHistoryScreen(
    nav: NavController, entries: List<HistoryEntry>, year: Int, onYearChange: (Int) -> Unit
) {
    val colors = SaltTheme.colors
    val listState = rememberLazyListState()
    // 切换年份后自动回到列表顶部，避免停在上一年的滚动位置
    LaunchedEffect(year) { listState.scrollToItem(0) }
    // 预先展平成「日期头 + 取件码行」，LazyColumn 只组合可视项（entries 已按时间倒序）
    val rows = remember(entries, year) {
        val out = mutableListOf<PickHistoryRow>()
        var lastDay = ""
        entries.forEach { item ->
            if (item.year != year) return@forEach
            if (item.dayText != lastDay) {
                lastDay = item.dayText
                out.add(PickHistoryRow.DateHeader("h_${item.dayText}", item.dayText))
            }
            out.add(
                PickHistoryRow.CodeItem(
                    key = "c_${item.smsId}_${item.timestamp}",
                    code = item.code,
                    address = item.address,
                    time = item.time
                )
            )
        }
        out
    }
    val curYear = Calendar.getInstance().get(Calendar.YEAR)

    Box(modifier = Modifier.fillMaxSize().background(colors.background)) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
            // 标题栏 56dp：返回按钮与 SubPage 完全一致
            Box(modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Box(
                    modifier = Modifier.padding(start = 8.dp).size(40.dp).clip(RoundedCornerShape(50))
                        .clickable { nav.back() }.align(Alignment.CenterStart),
                    contentAlignment = Alignment.Center
                ) {
                    androidx.compose.material3.Icon(SaltIcons.Back, "返回", modifier = Modifier.size(25.dp), tint = colors.text)
                }
                Text(
                    "取件历史",
                    modifier = Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 56.dp),
                    fontSize = TypeScale.titleBar, fontWeight = FontWeight.SemiBold, color = colors.text,
                    textAlign = TextAlign.Center, maxLines = 1
                )
            }
            // 年份切换条：固定顶部，与历史统计页同步
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = SaltTheme.dimens.padding, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                YearArrow(forward = false, enabled = year > 2000) { onYearChange(year - 1) }
                Text("$year 年", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                YearArrow(forward = true, enabled = year < curYear) { onYearChange(year + 1) }
            }
            // 列表区：与识别记录页同构的 LazyColumn（subBackground + medium 圆角 + Hairline）
            Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (rows.isEmpty()) {
                    ScreenCard {
                        Item(onClick = {}, text = "$year 年暂无取件记录", sub = null)
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth()
                            .padding(horizontal = SaltTheme.dimens.padding)
                            .clip(SaltTheme.shapes.medium)
                            .background(colors.subBackground)
                            .border(Dp.Hairline, colors.stroke, SaltTheme.shapes.medium),
                        state = listState
                    ) {
                        itemsIndexed(rows, key = { _, row ->
                            when (row) {
                                is PickHistoryRow.DateHeader -> row.key
                                is PickHistoryRow.CodeItem -> row.key
                            }
                        }) { idx, row ->
                            if (idx > 0) Box(
                                modifier = Modifier.fillMaxWidth()
                                    .padding(horizontal = SaltTheme.dimens.padding)
                                    .height((1f / LocalDensity.current.density).dp)
                                    .background(colors.stroke)
                            )
                            when (row) {
                                is PickHistoryRow.DateHeader -> Text(
                                    row.text, fontSize = 12.sp, color = colors.subText,
                                    modifier = Modifier.fillMaxWidth()
                                        .padding(horizontal = SaltTheme.dimens.padding, vertical = 8.dp)
                                )
                                is PickHistoryRow.CodeItem -> Row(
                                    modifier = Modifier.fillMaxWidth()
                                        .padding(horizontal = SaltTheme.dimens.padding, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(row.code, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
                                        Text(row.address, fontSize = 12.sp, color = colors.subText,
                                            modifier = Modifier.padding(top = 3.dp))
                                    }
                                    Text(row.time, fontSize = 12.sp, color = colors.subText)
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }
}

/** 年份切换箭头：复用 SaltUI 多选一的下拉箭头旋转 90°/270°，无任何常显圆圈底色，
 *  仅 40dp 圆形点击区 + 按压 ripple，与主页图标按压反馈方式一致。 */
@Composable
private fun YearArrow(forward: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = SaltTheme.colors
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(50))
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        androidx.compose.material3.Icon(
            painter = painterResource(com.parcel.redesign.R.drawable.ic_arrow_drop_down),
            contentDescription = if (forward) "下一年" else "上一年",
            tint = if (enabled) colors.subText else colors.subText.copy(alpha = 0.4f),
            modifier = Modifier.size(28.dp).rotate(if (forward) -90f else 90f)
        )
    }
}

@Composable
private fun StatCard(label: String, value: String, modifier: Modifier = Modifier) {
    val colors = SaltTheme.colors
    Row(
        modifier = modifier
            .clip(SaltTheme.shapes.medium)
            .background(colors.subBackground)
            .border(Dp.Hairline, colors.stroke, SaltTheme.shapes.medium)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, fontSize = 13.sp, color = colors.subText)
        Text(value, fontSize = 32.sp, fontWeight = FontWeight.Bold, color = colors.text)
    }
}

/** 全年热力图：7 行（周一~周日）× 约 53 列（周），每格一天，按当天取件码数量着色。可横向滚动。 */
@Composable
private fun Heatmap(year: Int, dayCounts: IntArray, onDayClick: (Int) -> Unit) {
    val colors = SaltTheme.colors
    val cal = Calendar.getInstance().apply {
        clear()
        set(Calendar.YEAR, year)
        set(Calendar.MONTH, Calendar.JANUARY)
        set(Calendar.DAY_OF_MONTH, 1)
        firstDayOfWeek = Calendar.MONDAY
    }
    val startOffset = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 // 周一=0
    val daysInYear = if (java.util.GregorianCalendar().isLeapYear(year)) 366 else 365
    val totalCells = startOffset + daysInYear
    val weeks = (totalCells + 6) / 7
    val cell = 10.dp
    val gap = 3.dp
    val step = cell + gap

    Row(verticalAlignment = Alignment.Top) {
        // 左侧星期标签：一 二 三 四 五 六 日（隔行显示）
        Column(modifier = Modifier.padding(end = 6.dp)) {
            for (r in 0..6) {
                Box(modifier = Modifier.height(step), contentAlignment = Alignment.Center) {
                    if (r % 2 == 0) {
                        Text("一二三四五六日"[r].toString(), fontSize = 9.sp, color = colors.subText)
                    }
                }
            }
        }
        // 网格 + 月份标签共用同一横向滚动，保证月份与周对齐
        Column(modifier = Modifier.horizontalScroll(rememberScrollState())) {
            Row {
                for (w in 0 until weeks) {
                    Column {
                        for (r in 0..6) {
                            val idx = w * 7 + r
                            val dayOfYear = idx - startOffset
                            val inYear = dayOfYear in 0 until daysInYear
                            val count = if (inYear) dayCounts.getOrElse(dayOfYear) { 0 } else 0
                            val level = when {
                                !inYear -> -1
                                count == 0 -> 0
                                count == 1 -> 1
                                count <= 3 -> 2
                                count <= 5 -> 3
                                else -> 4
                            }
                            Box(
                                modifier = Modifier
                                    .size(cell)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(if (level < 0) Color.Transparent else heatColor(level, colors.highlight, colors.subBackground))
                                    .then(if (inYear && count > 0) Modifier.clickable { onDayClick(dayOfYear + 1) } else Modifier)
                            )
                            if (r < 6) Spacer(modifier = Modifier.height(gap))
                        }
                    }
                    if (w < weeks - 1) Spacer(modifier = Modifier.width(gap))
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            // 月份标签行：按每月 1 号所在周列绝对定位到 x = week * step，
            // 与上方网格列起始处严格对齐（旧写法累加 Spacer 未扣文字宽度，导致逐月右偏）
            Box(modifier = Modifier.width(step * weeks - gap).height(14.dp)) {
                val monthCalendar = Calendar.getInstance()
                for (m in 1..12) {
                    monthCalendar.clear()
                    monthCalendar.set(Calendar.YEAR, year)
                    monthCalendar.set(Calendar.MONTH, m - 1)
                    monthCalendar.set(Calendar.DAY_OF_MONTH, 1)
                    val dayOfYear = monthCalendar.get(Calendar.DAY_OF_YEAR) - 1
                    val week = (startOffset + dayOfYear) / 7
                    Text(
                        "${m}月", fontSize = 9.sp, color = colors.subText,
                        modifier = Modifier.offset(x = step * week)
                    )
                }
            }
        }
    }
}

/** 热力图颜色：0=主题底色（subBackground），1~4=由浅到深的强调蓝 */
internal fun heatColor(level: Int, highlight: Color, empty: Color): Color = when (level) {
    0 -> empty
    1 -> highlight.copy(alpha = 0.22f)
    2 -> highlight.copy(alpha = 0.45f)
    3 -> highlight.copy(alpha = 0.72f)
    else -> highlight.copy(alpha = 1f)
}

