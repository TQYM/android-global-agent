package com.dsh.agentlite

import android.app.Activity
import android.content.Intent
import android.widget.Toast
import com.dsh.agentlite.coui.CouiThemeEngine
import com.dsh.agentlite.ui.AgentSettingsCallbacks
import com.dsh.agentlite.ui.AgentSettingsUiState
import java.util.Locale

/**
 * Shared controller powering both standalone [SettingsActivity] and [MainActivity] Tab 2 ("设置").
 * Lives in `package com.dsh.agentlite` so it directly delegates to all existing Java engine/account/sync
 * helpers with zero visibility changes or duplicated business logic.
 */
class AgentSettingsController(
  private val activity: Activity,
  private val prefs: Prefs,
  val state: AgentSettingsUiState,
  private val onAppearanceChanged: (() -> Unit)? = null,
  private val onAccountChanged: (() -> Unit)? = null
) : AgentSettingsCallbacks {

  private var lastCalib: String = ""
  private var quotaFetching: Boolean = false

  fun loadInitial() {
    state.themeMode = CouiThemeEngine.themeMode(activity)
    state.paletteId = prefs.couiPaletteId()
    state.baseUrl = prefs.baseUrl()
    state.apiKey = prefs.apiKey()
    state.model = prefs.model()
    state.asrModel = prefs.asrModelRaw()
    state.asrBaseUrl = prefs.asrBaseUrl()
    state.asrApiKey = prefs.asrApiKey()
    state.plannerModel = prefs.plannerModelRaw()
    state.maxSteps = prefs.maxSteps().toString()
    state.vision = prefs.vision()
    state.singleModel = prefs.singleModelMode()
    state.syncEnabled = prefs.syncEnabled()
    state.syncServer = prefs.syncServer()
    // 高级设置默认收起，避免普通用户和长辈打开设置页就看到一长串英文接口参数
    state.advancedExpanded = false
    refreshDynamic()
  }

  fun refreshDynamic(fetchQuota: Boolean = false) {
    state.themeMode = CouiThemeEngine.themeMode(activity)
    state.paletteId = prefs.couiPaletteId()
    refreshTokens()
    refreshDisplay()
    refreshKeepAlive()
    refreshAccount()
    refreshSyncStatus()
    if (fetchQuota) refreshQuotaFromServer(byUser = false)
  }

  private fun refreshTokens() {
    val tot = prefs.totalTokens()
    state.tokensText = "总计: $tot (${formatK(tot)}) | 输入: ${prefs.promptTokens()} | 输出: ${prefs.completionTokens()}"
  }

  private fun formatK(n: Long): String = when {
    n >= 1_000_000L -> String.format(Locale.US, "%.2fM", n / 1_000_000.0)
    n >= 1_000L -> String.format(Locale.US, "%.1fk", n / 1000.0)
    else -> n.toString()
  }

  private fun refreshAccount() {
    state.loggedIn = prefs.loggedIn()
    val q = maxOf(0L, prefs.accountQuota())
    val used = maxOf(0L, prefs.accountQuotaUsed())
    if (prefs.loggedIn()) {
      state.accountText = if (prefs.accountInvalid()) {
        "账号：${prefs.accountName()}（登录已过期）"
      } else {
        "账号：${prefs.accountName()}"
      }
      val bindNote = if (prefs.syncDeviceId().isEmpty()) "本机未绑定" else "本机已绑定"
      state.quotaText = "剩余额度 $q（已用 $used）· $bindNote"
    } else {
      state.accountText = "未登录账号（点此登录）"
      state.quotaText = "不登录也能用，记录只存在本机"
    }
    onAccountChanged?.invoke()
  }

  private fun refreshSyncStatus() {
    val on = prefs.syncEnabled()
    state.syncEnabled = on
    state.syncHint = if (on) {
      "开启中：任务历史与显式记忆会上传到账号（同账号设备可共享）"
    } else {
      "关闭后只存本机，不上传服务器"
    }
    state.syncStatus = (if (on) "同步已开启" else "同步已关闭（只存本机）") +
      "\n${prefs.syncStatus()}\n服务器：${SyncClient.serverBase(activity)}"
  }

  private fun refreshKeepAlive() {
    state.keepAliveText = KeepAliveGuide.summary(activity) + "\n" + KeepAliveGuide.advice(activity)
    state.a11yOk = KeepAliveGuide.a11yBound()
    state.batteryOk = KeepAliveGuide.ignoringBattery(activity)
  }

  private fun refreshDisplay() {
    AgentA11yService.refreshSpec()
    val s = AgentA11yService.spec()
    if (s == null) {
      state.displayText = "无障碍服务未连接，无法采集"
      return
    }
    var txt = s.toString()
    if (lastCalib.isNotEmpty()) txt += "\n\n校准结果：\n$lastCalib"
    state.displayText = txt
  }

  private fun refreshQuotaFromServer(byUser: Boolean) {
    if (!prefs.loggedIn()) {
      if (byUser) toast("尚未登录，请先登录账号")
      state.devicesText = "登录后点「刷新额度」查看"
      return
    }
    if (quotaFetching) return
    quotaFetching = true
    state.devicesText = "正在刷新…"
    AccountClient.me(activity, object : AccountClient.ApiCallback<AccountClient.Me> {
      override fun onOk(m: AccountClient.Me) {
        quotaFetching = false
        val q = maxOf(0L, m.quota)
        val u = maxOf(0L, m.quotaUsed)
        state.quotaText = "剩余额度：$q（已用 $u；1 额度约等于 1000 字用量）"
        state.accountText = "${m.name}（${m.accountId}）"
        state.devicesText = if (m.devices.isEmpty()) {
          "账号下暂无已绑定设备"
        } else {
          buildString {
            append("共 ").append(m.devices.size).append(" 台：")
            for (d in m.devices) {
              append("\n· ").append(d.brand).append(' ').append(d.model)
                .append("  最后活跃 ").append(d.lastSeenAt)
              if (d.deviceId == prefs.syncDeviceId()) append("  [本机]")
            }
          }
        }
        refreshAccount()
      }

      override fun onErr(message: String) {
        quotaFetching = false
        state.devicesText = "刷新失败：$message"
        refreshAccount()
        if (prefs.accountInvalid()) state.reloginPrompt = true
      }
    })
  }

  private fun toast(s: String) {
    Toast.makeText(activity, s, Toast.LENGTH_SHORT).show()
  }

  // ---- AgentSettingsCallbacks ----

  override fun onThemeModeChanged(mode: String) {
    prefs.setCouiThemeMode(mode)
    state.themeMode = mode
    onAppearanceChanged?.invoke()
  }

  override fun onPaletteChanged(paletteId: String) {
    prefs.setCouiPaletteId(paletteId)
    state.paletteId = paletteId
    onAppearanceChanged?.invoke()
  }

  override fun onOpenLogin() {
    activity.startActivity(Intent(activity, LoginActivity::class.java))
  }

  override fun onOpenPurchase() {
    activity.startActivity(Intent(activity, PurchaseActivity::class.java))
  }

  override fun onRefreshQuota() {
    refreshQuotaFromServer(byUser = true)
  }

  override fun onRedeem(code: String) {
    if (!prefs.loggedIn()) {
      toast("尚未登录，请先登录账号")
      return
    }
    val trimmed = code.trim()
    if (trimmed.isEmpty()) {
      toast("请输入兑换码")
      return
    }
    state.redeeming = true
    state.devicesText = "兑换中…"
    AccountClient.redeem(activity, trimmed, object : AccountClient.ApiCallback<AccountClient.Redeem> {
      override fun onOk(r: AccountClient.Redeem) {
        state.redeeming = false
        state.redeemCode = ""
        toast("兑换成功 +${r.unitsAdded} units")
        state.devicesText = "兑换成功：+${r.unitsAdded} units，当前额度 ${r.quota} units"
        refreshQuotaFromServer(byUser = false)
      }

      override fun onErr(message: String) {
        state.redeeming = false
        state.devicesText = "兑换失败：$message"
        toast("兑换失败：$message")
      }
    })
  }

  override fun onLogoutConfirmed() {
    if (!prefs.loggedIn()) {
      toast("当前未登录")
      return
    }
    LanSync.stop()
    prefs.clearAccount()
    refreshAccount()
    refreshSyncStatus()
    state.devicesText = "登录后点「刷新额度」查看"
    toast("已退出登录")
  }

  override fun onOpenA11y() {
    A11yLauncher.open(activity)
  }

  override fun onOpenAutoStart() {
    KeepAliveGuide.openAutoStartSettings(activity)
    toast(KeepAliveGuide.manualSteps(activity))
  }

  override fun onOpenBatteryIgnore() {
    KeepAliveGuide.openBatterySettings(activity)
  }

  override fun onSingleModelChanged(enabled: Boolean) {
    prefs.setSingleModelMode(enabled)
    toast(if (enabled) "已开启单模型模式" else "已关闭单模型模式")
  }

  override fun onTestAsr() {
    val base = state.asrBaseUrl.trim()
    val model = state.asrModel.trim()
    val libOk = WhisperAsr.available()
    val modelOk = WhisperAsr.modelReady(activity)
    val msg = buildString {
      append("当前优先级：云端 → 本地离线 → 主模型音频\n\n")
      if (base.isEmpty()) {
        append("· 云端：未配置（不启用）\n")
      } else {
        append("· 云端：").append(base).append('\n')
        append("  模型：").append(if (model.isEmpty()) "（留空，需填 glm-asr-2512 之类）" else model).append('\n')
        append("  密钥：").append(if (state.asrApiKey.trim().isEmpty()) "用主密钥" else "已单独填写").append('\n')
      }
      append("· 本地离线：").append(
        when {
          !libOk -> "库不可用"
          modelOk -> "就绪（whisper.cpp，完全离线）"
          else -> "已装库，模型未下载"
        }
      ).append('\n')
      if (libOk && modelOk) {
        append("  模型文件：").append(WhisperAsr.modelFile(activity).length() / 1048576).append("MB\n")
      }
      append("\n提示：填了云端端点就用云端；留空则用本地离线，飞行模式下也能识别。")
    }
    state.infoDialogTitle = "语音转写链路"
    state.infoDialogMessage = msg
  }

  override fun onSaveModelConfig() {
    val steps = state.maxSteps.trim().toIntOrNull() ?: 50
    prefs.setAsrCloud(state.asrBaseUrl, state.asrApiKey)
    prefs.save(
      state.baseUrl.trim(),
      state.apiKey.trim(),
      state.model.trim(),
      state.asrModel.trim(),
      state.vision,
      steps,
      prefs.systemPrompt()
    )
    prefs.setPlannerModel(state.plannerModel.trim())
    toast("配置已保存")
    val current = prefs.credentialRoute(prefs.model())
    state.credentialChooserMessage = "当前：${current.payerLabel()}\n${current.userMessage()}\n\n" +
      "账号额度由应用账号扣减；自己的配置由对应服务账号计费。\n" +
      "选择对新任务生效；失败时不会自动换来源。"
  }

  override fun onSelectCredentialChannel(useOwnKey: Boolean) {
    prefs.selectCredentialChannel(useOwnKey)
    refreshAccount()
    if (!useOwnKey && !prefs.loggedIn()) {
      activity.startActivity(Intent(activity, LoginActivity::class.java))
    } else {
      toast(prefs.credentialRoute(prefs.model()).userMessage())
    }
  }

  override fun onResetTokensConfirmed() {
    prefs.resetTokens()
    refreshTokens()
    toast("Token 消耗计数已归零")
  }

  override fun onRefreshDisplay() {
    refreshDisplay()
  }

  override fun onCalibrateDisplay() {
    val svc = AgentA11yService.get()
    if (svc == null) {
      toast("无障碍服务未连接，无法校准")
      return
    }
    lastCalib = svc.calibrate()
    refreshDisplay()
    toast(
      if (lastCalib.startsWith("校准失败") || lastCalib.startsWith("校准异常")) {
        "校准发现问题，详见设备形态"
      } else {
        "校准完成：坐标系统一致"
      }
    )
  }

  override fun onSyncEnabledChanged(enabled: Boolean) {
    prefs.setSyncEnabled(enabled)
    refreshSyncStatus()
    toast(if (enabled) "已允许上传本机历史与记忆" else "已关闭上传，历史与记忆只存本机")
  }

  override fun onSaveSyncServer() {
    val u = state.syncServer.trim().ifEmpty { DevConfig.SYNC_URL }
    state.syncServer = u
    prefs.setSyncServer(u)
    refreshSyncStatus()
    toast("同步地址已保存")
  }

  override fun onSyncNow() {
    SyncClient.syncNow(activity)
    toast("已触发同步（后台执行）")
  }

  override fun onLanRendezvous() {
    toast("正在会合…")
    SyncClient.rendezvousNow(activity) { text ->
      state.infoDialogTitle = "局域网会合"
      state.infoDialogMessage = text
    }
  }
}
