package com.parcel.redesign

import android.Manifest
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.lifecycle.lifecycleScope
import com.moriafly.salt.ui.*
import com.parcel.redesign.data.*
import com.parcel.redesign.service.ParcelNotificationListenerService
import com.parcel.redesign.util.*
import com.parcel.redesign.util.checkSmsPermission
import com.parcel.redesign.widget.WidgetRefresher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext





class MainActivity : ComponentActivity() {
    // 用可变状态承载跳转意图，onNewIntent（singleTop 复用实例）时也能响应
    private val goAddState = mutableStateOf(false)

    // 权限申请器提升到 Activity：在 setContent 之前 launch，权限框直接盖在启动遮罩上，
    // 用户不会先看到一帧空首页（对齐原版 init() 的时序，解决"先看到申请权限界面"的卡顿体感）。
    // 授权/拒绝后都重载一次数据（拒绝时仍显示手动添加项）。
    private val smsPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        Toast.makeText(
            this,
            if (granted) "已获得短信读取权限" else "未授权，将只显示手动添加的取件信息",
            Toast.LENGTH_SHORT
        ).show()
        loadData()
    }

    /** 供 Compose 页面（设置页入口等）主动触发权限请求 */
    fun requestSmsPermission() { smsPermissionLauncher.launch(Manifest.permission.READ_SMS) }

    // —— 数据加载状态提升到 Activity ——
    // 冷启动：IO 读取在 onCreate 即发起，与首帧 Compose 组合并行，不再等组合到 produceState 才起步；
    // 热启动：结果常驻内存，回前台只在数据确实可能变化时重载，避免每次点开都全量读短信。
    private val _result = MutableStateFlow(ProcessResult(emptyList(), emptyList(), emptyList()))
    val resultFlow: StateFlow<ProcessResult> = _result.asStateFlow()
    private var completedIdsSnapshot: Set<String> = emptySet()
    private var hasSmsPermSnapshot = false
    private var loadJob: kotlinx.coroutines.Job? = null
    /** 已写入 _result 的全量结果版本号，用于判断后台缓存是否更新 */
    var appliedResultVersion: Long = 0L
        private set
    /** 进程启动后首次回前台：按当前外观设置强制重绘一次小组件（开机后桌面恢复完可能被默认样式覆盖） */
    private var firstResumeRedrawn = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        goAddState.value = intent.getBooleanExtra("go_add", false)
        intent.removeExtra("go_add")
        // 冷启动关键：先发起 IO，再 setContent，让读短信+解析与首帧组合并行。
        hasSmsPermSnapshot = checkSmsPermission(this)
        completedIdsSnapshot = Store.getSet(this, "completedIds").toSet()
        loadData()
        // 关键：在 setContent 之前请求权限，权限对话框盖在启动遮罩上，
        // 对齐原版 init() 的时序，避免先渲染一帧空首页（"初始化申请权限界面"体感）。
        if (!hasSmsPermSnapshot) requestSmsPermission()
        setContent { ParcelApp(context = this, goAddState = goAddState) }
    }

    /** 后台加载一次全量数据；重复调用会取消上一次，避免并发竞态。结果写回 StateFlow，compose 层订阅。 */
    fun loadData() {
        loadJob?.cancel()
        loadJob = lifecycleScope.launch(Dispatchers.IO) {
            val loaded = Repository.loadProcessResultWithVersion(applicationContext)
            withContext(Dispatchers.Main) {
                _result.value = loaded.result
                appliedResultVersion = loaded.version
                completedIdsSnapshot = Store.getSet(applicationContext, "completedIds").toSet()
                hasSmsPermSnapshot = checkSmsPermission(applicationContext)
            }
        }
    }

    /** 直接复用后台已加载的同源结果，避免前台再全量读一遍短信 */
    fun applyCachedResult(cached: com.parcel.redesign.data.Repository.CachedResult) {
        loadJob?.cancel()
        _result.value = cached.result
        appliedResultVersion = cached.version
        completedIdsSnapshot = Store.getSet(applicationContext, "completedIds").toSet()
        hasSmsPermSnapshot = checkSmsPermission(applicationContext)
    }

    override fun onResume() {
        super.onResume()
        // 兜底：后台 ContentObserver / 短信广播 / 通知监听可能已把最新结果写入进程内缓存，
        // 若前台广播因故漏收，点进应用时直接复用该版本（秒开且立即可见），无需再全量读短信。
        val cached = Repository.lastCached()
        if (cached != null && cached.version > appliedResultVersion) {
            applyCachedResult(cached)
        }
        // 条件触发：仅当「短信权限」或「已取件 id（小部件勾选）」变化时才重载，
        // 对齐原版策略——平时点开直接用内存里的数据，秒开。
        val permNow = checkSmsPermission(this)
        val idsNow = Store.getSet(this, "completedIds").toSet()
        if (permNow != hasSmsPermSnapshot || idsNow != completedIdsSnapshot) {
            hasSmsPermSnapshot = permNow
            completedIdsSnapshot = idsNow
            loadData()
        }
        // 关键兜底：ColorOS 等 ROM 可能既不发 SMS_RECEIVED、也不通知 ContentObserver，
        // 且进程长期后台可能被冻结。回前台时轻量比对短信箱指纹，发现变化立即在 IO 线程
        // 走统一同步（首页 + 小组件 + 岛一起刷新）；指纹无变化则零开销，不影响秒开。
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                if (!firstResumeRedrawn) {
                    firstResumeRedrawn = true
                    // 复用内存缓存、不读短信；强制按当前圆角/边距重绘所有组件，
                    // 修复重启开机后桌面恢复小组件时把外观重置为默认样式的问题
                    WidgetRefresher.redrawCached(applicationContext)
                }
                // 回前台补扫通知栏：进程被冻结时绑定还在、但通知回调可能没送达，补扫可覆盖这类空窗
                ParcelNotificationListenerService.rescanNotifications()
                if (SmsFingerprint.consumeChange(applicationContext)) {
                    DataSyncManager.syncNow(applicationContext, "前台检测")
                }
            } catch (e: Exception) {
                LegacyData.addLog(applicationContext, "前台检测失败: ${e.message}")
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra("go_add", false)) {
            goAddState.value = true
            intent.removeExtra("go_add")
        }
    }

    // 声明 configChanges="uiMode" 后切深浅色不重建 Activity（导航栈不丢），
    // 但需手动重新同步边到边与状态栏图标配色；ParcelApplication 的广播会并行刷新小组件配色。
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        enableEdgeToEdge()
    }
}
