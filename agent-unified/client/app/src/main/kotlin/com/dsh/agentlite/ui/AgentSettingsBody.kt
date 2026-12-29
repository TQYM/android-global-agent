package com.dsh.agentlite.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.dsh.agentlite.coui.CouiSpecs
import com.itos.coui.button.Button as CouiButton
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.layout.Divider as CouiDivider
import com.itos.coui.layout.Group as CouiGroup
import com.itos.coui.layout.Item as CouiItem
import com.itos.coui.segmentbutton.SegmentedControl as CouiSegmentedControl
import com.itos.coui.switch.Switch as CouiSwitch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.itos.coui.textfield.TextField as CouiTextField
import com.itos.coui.theme.CouiTheme

/** Shared reactive UI state for both standalone SettingsActivity and Home Tab 2. */
@Stable
class AgentSettingsUiState {
  var themeMode by mutableStateOf(CouiSpecs.MODE_SYSTEM)
  var paletteId by mutableStateOf(CouiSpecs.CURATED_PALETTES[0].id)

  // Account & Quota
  var loggedIn by mutableStateOf(false)
  var accountText by mutableStateOf("还没登录：做过的事和记住的事只存在这台手机上。")
  var quotaText by mutableStateOf("剩余额度：0")
  var devicesText by mutableStateOf("登录后点「刷新额度」查看")
  var redeemCode by mutableStateOf("")
  var redeeming by mutableStateOf(false)

  // KeepAlive
  var keepAliveText by mutableStateOf("")
  var a11yOk by mutableStateOf(false)
  var batteryOk by mutableStateOf(false)

  // Advanced config
  var advancedExpanded by mutableStateOf(false)
  var baseUrl by mutableStateOf("")
  var apiKey by mutableStateOf("")
  var model by mutableStateOf("")
  var singleModel by mutableStateOf(false)
  var asrModel by mutableStateOf("")
  var asrBaseUrl by mutableStateOf("")
  var asrApiKey by mutableStateOf("")
  var plannerModel by mutableStateOf("")
  var maxSteps by mutableStateOf("50")
  var vision by mutableStateOf(true)

  // Tokens / Display / Sync
  var tokensText by mutableStateOf("总计: 0")
  var displayText by mutableStateOf("设备形态：等待采集")
  var syncEnabled by mutableStateOf(false)
  var syncHint by mutableStateOf("关闭后只存本机，不上传服务器")
  var syncStatus by mutableStateOf("")
  var syncServer by mutableStateOf("")

  // Feedback / Dialogs
  var infoDialogTitle by mutableStateOf<String?>(null)
  var infoDialogMessage by mutableStateOf<String?>(null)
  var credentialChooserMessage by mutableStateOf<String?>(null)
  var confirmResetTokens by mutableStateOf(false)
  var confirmLogout by mutableStateOf(false)
  var reloginPrompt by mutableStateOf(false)
}

interface AgentSettingsCallbacks {
  fun onThemeModeChanged(mode: String)
  fun onPaletteChanged(paletteId: String)
  fun onOpenLogin()
  fun onOpenPurchase()
  fun onRefreshQuota()
  fun onRedeem(code: String)
  fun onLogoutConfirmed()
  fun onOpenA11y()
  fun onOpenAutoStart()
  fun onOpenBatteryIgnore()
  fun onSingleModelChanged(enabled: Boolean)
  fun onTestAsr()
  fun onSaveModelConfig()
  fun onSelectCredentialChannel(useOwnKey: Boolean)
  fun onResetTokensConfirmed()
  fun onRefreshDisplay()
  fun onCalibrateDisplay()
  fun onSyncEnabledChanged(enabled: Boolean)
  fun onSaveSyncServer()
  fun onSyncNow()
  fun onLanRendezvous()
}

/**
 * Reusable ColorOS 17 Settings content composed 100% from real `com.itos.coui` primitives:
 * `Group`, `Item`, `Divider`, `SegmentedControl`, `TextField`, `Switch`, `Button`.
 */
@Composable
internal fun AgentSettingsBody(
  state: AgentSettingsUiState,
  cb: AgentSettingsCallbacks,
  dark: Boolean
) {
  val scheme = CouiTheme.colorScheme
  val modeIndex = when (CouiSpecs.normalizeThemeMode(state.themeMode)) {
    CouiSpecs.MODE_LIGHT -> 0
    CouiSpecs.MODE_DARK -> 1
    else -> 2
  }

  // 1. 外观与主题（ColorOS 17 分段器 + 4×2 四色叠点主题网格）
  CouiGroup(title = "外观与主题") {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
      CouiSegmentedControl(
        modifier = Modifier.fillMaxWidth(),
        labels = listOf("浅色", "深色", "跟随系统"),
        selectedIndex = modeIndex,
        onSelected = { idx ->
          val next = when (idx) {
            0 -> CouiSpecs.MODE_LIGHT
            1 -> CouiSpecs.MODE_DARK
            else -> CouiSpecs.MODE_SYSTEM
          }
          state.themeMode = next
          cb.onThemeModeChanged(next)
        },
        dark = dark
      )
      Spacer(Modifier.height(14.dp))
      AgentPaletteGrid(
        selectedId = state.paletteId,
        dark = dark,
        onSelect = { spec ->
          state.paletteId = spec.id
          cb.onPaletteChanged(spec.id)
        }
      )
    }
  }

  // 2. 我的账号与额度（COUI 列表行风格，告别堆砌大按钮）
  CouiGroup(title = "我的账号") {
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.AccountWallet, dark) },
      title = { CouiText(text = state.accountText, kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = state.quotaText, kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = { CouiChevron() },
      onClick = cb::onOpenLogin
    )
    CouiDivider(startIndent = 56.dp)
    CouiItem(
      title = { CouiText(text = "额度充值", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = "DeepSeek 官方充值或配置自有 API Key", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = { CouiChevron() },
      onClick = cb::onOpenPurchase
    )
    CouiDivider()
    CouiItem(
      title = { CouiText(text = "刷新额度与设备", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = state.devicesText, kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = { CouiChevron() },
      onClick = cb::onRefreshQuota
    )
    if (state.loggedIn) {
      CouiDivider()
      CouiTextField(
        value = state.redeemCode,
        onValueChange = { state.redeemCode = it },
        title = "兑换码",
        placeholder = "输入额度兑换码",
        dark = dark
      )
      Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        CouiButton(
          modifier = Modifier.weight(1f),
          style = CouiButtonStyle.Secondary,
          enabled = !state.redeeming,
          dark = dark,
          onClick = { cb.onRedeem(state.redeemCode) }
        ) {
          CouiText(text = if (state.redeeming) "兑换中…" else "兑换额度", kind = CouiTextKind.Button)
        }
        CouiButton(
          modifier = Modifier.weight(1f),
          style = CouiButtonStyle.Primary,
          colors = agentDangerButtonColors(dark),
          dark = dark,
          onClick = { state.confirmLogout = true }
        ) {
          CouiText(text = "退出登录", kind = CouiTextKind.Button)
        }
      }
    }
  }

  // 3. 让助手稳定工作（一眼看出哪些开关已开启）
  CouiGroup(title = "让助手稳定工作") {
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.KeepAliveShield, dark) },
      title = { CouiText(text = "无障碍服务", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = "允许助手查看屏幕并替您点击操作", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
          CouiText(
            text = if (state.a11yOk) "已开启" else "去开启",
            kind = CouiTextKind.ItemValue,
            color = if (state.a11yOk) agentOkText(dark) else agentErrText(dark)
          )
          Spacer(Modifier.height(0.dp).padding(start = 4.dp))
          CouiChevron()
        }
      },
      onClick = cb::onOpenA11y
    )
    CouiDivider(startIndent = 56.dp)
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.AuthLock, dark) },
      title = { CouiText(text = "允许后台自启动", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = "防止锁屏或清理后台后助手自动断开", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
          CouiText(text = "去设置", kind = CouiTextKind.ItemValue, color = scheme.onSurfaceVariant)
          Spacer(Modifier.height(0.dp).padding(start = 4.dp))
          CouiChevron()
        }
      },
      onClick = cb::onOpenAutoStart
    )
    CouiDivider(startIndent = 56.dp)
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.DisplaySun, dark) },
      title = { CouiText(text = "电池不限制后台", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = "保持长任务与语音响应不断线", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
          CouiText(
            text = if (state.batteryOk) "已开启" else "建议开启",
            kind = CouiTextKind.ItemValue,
            color = if (state.batteryOk) agentOkText(dark) else agentWarnText(dark)
          )
          Spacer(Modifier.height(0.dp).padding(start = 4.dp))
          CouiChevron()
        }
      },
      onClick = cb::onOpenBatteryIgnore
    )
  }

  // 4. 高级设置（默认折叠，不给长辈增加干扰）
  CouiGroup(title = "更多设置") {
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.AdvancedCards, dark) },
      title = {
        CouiText(
          text = if (state.advancedExpanded) "高级设置（点击收起）" else "高级设置",
          kind = CouiTextKind.ItemTitle,
          color = scheme.onSurface
        )
      },
      summary = {
        CouiText(
          text = "自备模型接口、语音引擎、屏幕校准与云端同步",
          kind = CouiTextKind.ItemSummary,
          color = scheme.onSurfaceVariant
        )
      },
      trailing = { CouiChevron() },
      onClick = { state.advancedExpanded = !state.advancedExpanded }
    )
  }

  if (state.advancedExpanded) {
    // 4a. 模型与接口
    CouiGroup(title = "模型与语音配置") {
      CouiTextField(
        value = state.baseUrl,
        onValueChange = { state.baseUrl = it },
        title = "API 地址",
        placeholder = "https://api.deepseek.com/v1",
        dark = dark
      )
      CouiDivider()
      CouiTextField(
        value = state.apiKey,
        onValueChange = { state.apiKey = it },
        title = "API Key",
        placeholder = "sk-...",
        visualTransformation = PasswordVisualTransformation(),
        dark = dark
      )
      CouiDivider()
      CouiTextField(
        value = state.model,
        onValueChange = { state.model = it },
        title = "主模型名称",
        placeholder = "例如 deepseek-flash / qwen3-vl-plus",
        dark = dark
      )
      CouiDivider()
      CouiItem(
        title = { CouiText(text = "单模型模式", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
        summary = {
          CouiText(
            text = if (state.singleModel) "已开启：语音与规划均走主模型「${state.model.trim()}」"
            else "已关闭：允许语音/规划分别指定模型",
            kind = CouiTextKind.ItemSummary,
            color = scheme.onSurfaceVariant
          )
        },
        trailing = {
          CouiSwitch(
            checked = state.singleModel,
            onCheckedChange = { checked ->
              state.singleModel = checked
              cb.onSingleModelChanged(checked)
            },
            dark = dark
          )
        }
      )
      CouiDivider()
      CouiTextField(
        value = state.asrModel,
        onValueChange = { state.asrModel = it },
        enabled = !state.singleModel,
        title = "语音模型",
        placeholder = "留空则走离线 / 主模型",
        dark = dark
      )
      CouiDivider()
      CouiTextField(
        value = state.asrBaseUrl,
        onValueChange = { state.asrBaseUrl = it },
        title = "云端语音地址（可选）",
        placeholder = "留空优先本地离线 whisper",
        dark = dark
      )
      CouiDivider()
      CouiTextField(
        value = state.asrApiKey,
        onValueChange = { state.asrApiKey = it },
        title = "云端语音 Key（可选）",
        placeholder = "留空复用主 API Key",
        visualTransformation = PasswordVisualTransformation(),
        dark = dark
      )
      CouiDivider()
      CouiTextField(
        value = state.plannerModel,
        onValueChange = { state.plannerModel = it },
        enabled = !state.singleModel,
        title = "规划模型（可选）",
        placeholder = "留空复用主模型",
        dark = dark
      )
      CouiDivider()
      CouiTextField(
        value = state.maxSteps,
        onValueChange = { state.maxSteps = it },
        title = "最大步数",
        placeholder = "50",
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        dark = dark
      )
      CouiDivider()
      CouiItem(
        title = { CouiText(text = "附带屏幕截图（视觉模式）", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
        summary = {
          CouiText(
            text = "关闭后仅发控件树文本，更省流量与额度",
            kind = CouiTextKind.ItemSummary,
            color = scheme.onSurfaceVariant
          )
        },
        trailing = {
          CouiSwitch(
            checked = state.vision,
            onCheckedChange = { state.vision = it },
            dark = dark
          )
        }
      )
      CouiDivider()
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        CouiButton(
          modifier = Modifier.weight(1f),
          style = CouiButtonStyle.Secondary,
          dark = dark,
          onClick = cb::onTestAsr
        ) {
          CouiText(text = "语音链路状态", kind = CouiTextKind.Button)
        }
        CouiButton(
          modifier = Modifier.weight(1f),
          style = CouiButtonStyle.Primary,
          dark = dark,
          onClick = cb::onSaveModelConfig
        ) {
          CouiText(text = "保存配置", kind = CouiTextKind.Button)
        }
      }
    }

    // 4b. Token 用量
    CouiGroup(title = "用量统计") {
      CouiItem(
        icon = { AgentGlyphIcon(AgentGlyph.TokenBars, dark) },
        title = { CouiText(text = "本机 Token 统计", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
        summary = { CouiText(text = state.tokensText, kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) }
      )
      CouiDivider()
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.End
      ) {
        CouiButton(
          style = CouiButtonStyle.Secondary,
          dark = dark,
          onClick = { state.confirmResetTokens = true }
        ) {
          CouiText(text = "清零计数", kind = CouiTextKind.Button)
        }
      }
    }

    // 4c. 异形屏与坐标校准
    CouiGroup(title = "屏幕与坐标校准") {
      CouiItem(
        icon = { AgentGlyphIcon(AgentGlyph.DisplaySun, dark) },
        title = { CouiText(text = "设备形态", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
        summary = { CouiText(text = state.displayText, kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) }
      )
      CouiDivider()
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
      ) {
        CouiButton(
          modifier = Modifier.weight(1f),
          style = CouiButtonStyle.Secondary,
          dark = dark,
          onClick = cb::onRefreshDisplay
        ) {
          CouiText(text = "刷新参数", kind = CouiTextKind.Button)
        }
        CouiButton(
          modifier = Modifier.weight(1f),
          style = CouiButtonStyle.Secondary,
          dark = dark,
          onClick = cb::onCalibrateDisplay
        ) {
          CouiText(text = "坐标校准", kind = CouiTextKind.Button)
        }
      }
    }

    // 4d. 同步与局域网直连
    CouiGroup(title = "云端同步与局域网") {
      CouiItem(
        icon = { AgentGlyphIcon(AgentGlyph.SyncOrbit, dark) },
        title = { CouiText(text = "同步历史与记忆", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
        summary = { CouiText(text = state.syncHint, kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
        trailing = {
          CouiSwitch(
            checked = state.syncEnabled,
            onCheckedChange = { on ->
              state.syncEnabled = on
              cb.onSyncEnabledChanged(on)
            },
            dark = dark
          )
        }
      )
      CouiDivider()
      CouiItem(
        title = { CouiText(text = "同步状态", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
        summary = { CouiText(text = state.syncStatus, kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) }
      )
      CouiDivider()
      CouiTextField(
        value = state.syncServer,
        onValueChange = { state.syncServer = it },
        title = "同步服务器地址",
        placeholder = "留空恢复内置默认地址",
        dark = dark
      )
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        CouiButton(
          modifier = Modifier.weight(1f),
          style = CouiButtonStyle.Secondary,
          dark = dark,
          onClick = cb::onSaveSyncServer
        ) {
          CouiText(text = "保存地址", kind = CouiTextKind.Button)
        }
        CouiButton(
          modifier = Modifier.weight(1f),
          style = CouiButtonStyle.Secondary,
          dark = dark,
          onClick = cb::onSyncNow
        ) {
          CouiText(text = "立即同步", kind = CouiTextKind.Button)
        }
        CouiButton(
          modifier = Modifier.weight(1f),
          style = CouiButtonStyle.Secondary,
          dark = dark,
          onClick = cb::onLanRendezvous
        ) {
          CouiText(text = "局域网", kind = CouiTextKind.Button)
        }
      }
    }
  }
}

/** Dialogs owned by AgentSettingsUiState (rendered outside backdrop capture). */
@Composable
internal fun AgentSettingsDialogs(
  state: AgentSettingsUiState,
  cb: AgentSettingsCallbacks,
  dark: Boolean
) {
  val title = state.infoDialogTitle
  val msg = state.infoDialogMessage
  if (title != null && msg != null) {
    AgentCouiDialog(
      onDismissRequest = {
        state.infoDialogTitle = null
        state.infoDialogMessage = null
      },
      title = title,
      message = msg,
      dark = dark,
      confirmAction = CouiDialogAction(
        text = "知道了",
        style = CouiButtonStyle.Primary,
        onClick = {
          state.infoDialogTitle = null
          state.infoDialogMessage = null
        }
      )
    )
  }

  if (state.confirmResetTokens) {
    AgentCouiDialog(
      onDismissRequest = { state.confirmResetTokens = false },
      title = "把用量统计归零？",
      message = "只清零本机的计数，不影响账号额度。",
      dark = dark,
      dismissAction = CouiDialogAction("不了", onClick = { state.confirmResetTokens = false }),
      confirmAction = CouiDialogAction(
        text = "重置",
        style = CouiButtonStyle.Primary,
        colors = agentDangerButtonColors(dark),
        onClick = {
          state.confirmResetTokens = false
          cb.onResetTokensConfirmed()
        }
      )
    )
  }

  if (state.confirmLogout) {
    AgentCouiDialog(
      onDismissRequest = { state.confirmLogout = false },
      title = "退出登录",
      message = "将清除本机保存的账号令牌与设备绑定，任务历史与记忆仍保留在本机。",
      dark = dark,
      dismissAction = CouiDialogAction("取消", onClick = { state.confirmLogout = false }),
      confirmAction = CouiDialogAction(
        text = "退出",
        style = CouiButtonStyle.Primary,
        colors = agentDangerButtonColors(dark),
        onClick = {
          state.confirmLogout = false
          cb.onLogoutConfirmed()
        }
      )
    )
  }

  val chooserMsg = state.credentialChooserMessage
  if (chooserMsg != null) {
    AgentCouiDialog(
      onDismissRequest = { state.credentialChooserMessage = null },
      title = "选择使用方式",
      message = chooserMsg,
      dark = dark,
      confirmAction = CouiDialogAction(
        text = "使用账号额度",
        style = CouiButtonStyle.Primary,
        onClick = {
          state.credentialChooserMessage = null
          cb.onSelectCredentialChannel(false)
        }
      ),
      neutralAction = CouiDialogAction(
        text = "使用自己的配置",
        style = CouiButtonStyle.Secondary,
        onClick = {
          state.credentialChooserMessage = null
          cb.onSelectCredentialChannel(true)
        }
      ),
      dismissAction = CouiDialogAction(
        text = "暂不切换",
        onClick = { state.credentialChooserMessage = null }
      )
    )
  }

  if (state.reloginPrompt) {
    AgentCouiDialog(
      onDismissRequest = { state.reloginPrompt = false },
      title = "登录已失效",
      message = "账号令牌已失效（可能在其他设备重新登录过）。请重新登录以继续同步。",
      dark = dark,
      dismissAction = CouiDialogAction("稍后", onClick = { state.reloginPrompt = false }),
      confirmAction = CouiDialogAction(
        text = "重新登录",
        style = CouiButtonStyle.Primary,
        onClick = {
          state.reloginPrompt = false
          cb.onOpenLogin()
        }
      )
    )
  }
}
