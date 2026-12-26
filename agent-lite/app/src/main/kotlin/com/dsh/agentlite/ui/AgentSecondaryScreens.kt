package com.dsh.agentlite.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.dsh.agentlite.coui.CouiSpecs
import com.itos.coui.button.Button as CouiButton
import com.itos.coui.button.CouiButtonDefaults
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.checkbox.Checkbox as CouiCheckbox
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.layout.Divider as CouiDivider
import com.itos.coui.layout.Group as CouiGroup
import com.itos.coui.layout.Item as CouiItem
import com.itos.coui.scroll.couiVerticalScroll
import com.itos.coui.shape.CouiShape
import com.itos.coui.sheet.BottomSheet as CouiBottomSheet
import com.itos.coui.sheet.CouiSheetButton
import com.itos.coui.switch.Switch as CouiSwitch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.itos.coui.textfield.TextField as CouiTextField
import com.itos.coui.theme.CouiTheme

// ═══════════════════════════════════════════════════════════════════════
// 1. Standalone SettingsActivity (with curved-arc collapsing LargeTopAppBar + back orb)
// ═══════════════════════════════════════════════════════════════════════

@Composable
internal fun AgentSettingsScreen(
  state: AgentSettingsUiState,
  cb: AgentSettingsCallbacks,
  onBack: () -> Unit
) {
  val scrollState = rememberScrollState()
  AgentCouiTheme(themeMode = state.themeMode, paletteId = state.paletteId) { dark, _, _ ->
    AgentCouiPage(
      title = "设置",
      scrollState = scrollState,
      dark = dark,
      onBack = onBack,
      overlayDialogs = { AgentSettingsDialogs(state = state, cb = cb, dark = dark) }
    ) { innerPadding ->
      Column(
        modifier = Modifier
          .fillMaxSize()
          .couiVerticalScroll(scrollState)
          .padding(innerPadding)
          .padding(bottom = 28.dp)
      ) {
        AgentSettingsBody(state = state, cb = cb, dark = dark)
      }
    }
  }
}

// ═══════════════════════════════════════════════════════════════════════
// 2. LoginActivity
// ═══════════════════════════════════════════════════════════════════════

@Stable
class AgentLoginUiState {
  var themeMode by mutableStateOf(CouiSpecs.MODE_SYSTEM)
  var paletteId by mutableStateOf(CouiSpecs.CURATED_PALETTES[0].id)
  var loggedIn by mutableStateOf(false)
  var currentText by mutableStateOf("当前未登录")
  var name by mutableStateOf("")
  var key by mutableStateOf("")
  var showKey by mutableStateOf(false)
  var busy by mutableStateOf(false)
  var message by mutableStateOf("")
  var messageError by mutableStateOf(false)
  var syncTarget by mutableStateOf("")
  var nameRule by mutableStateOf("")
  var keyRule by mutableStateOf("")
  var confirmRegister by mutableStateOf(false)
  var confirmLogout by mutableStateOf(false)
}

interface AgentLoginCallbacks {
  fun onBack()
  fun onLogin()
  fun onRegisterConfirmed()
  fun onSkipOrLogout()
  fun onLogoutConfirmed()
}

@Composable
internal fun AgentLoginScreen(
  state: AgentLoginUiState,
  cb: AgentLoginCallbacks
) {
  val scrollState = rememberScrollState()
  AgentCouiTheme(themeMode = state.themeMode, paletteId = state.paletteId) { dark, _, scheme ->
    AgentCouiPage(
      title = "登录账号",
      scrollState = scrollState,
      dark = dark,
      onBack = cb::onBack,
      overlayDialogs = {
        if (state.confirmRegister) {
          AgentCouiDialog(
            onDismissRequest = { state.confirmRegister = false },
            title = "注册新账号",
            message = "将创建新账号并获得 500 units 试用额度。\n\n· ${state.nameRule}\n· ${state.keyRule}\n\n账号密钥无法找回，请自行妥善保存。",
            dark = dark,
            dismissAction = CouiDialogAction("取消", onClick = { state.confirmRegister = false }),
            confirmAction = CouiDialogAction(
              text = "确认注册",
              style = CouiButtonStyle.Primary,
              onClick = {
                state.confirmRegister = false
                cb.onRegisterConfirmed()
              }
            )
          )
        }
        if (state.confirmLogout) {
          AgentCouiDialog(
            onDismissRequest = { state.confirmLogout = false },
            title = "退出登录",
            message = "将清除本机保存的账号令牌与设备绑定。\n任务历史与记忆仍保留在本机；下次登录会重新绑定本机设备。",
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
      }
    ) { innerPadding ->
      Column(
        modifier = Modifier
          .fillMaxSize()
          .couiVerticalScroll(scrollState)
          .padding(innerPadding)
          .padding(bottom = 28.dp)
      ) {
        CouiGroup(title = "账号状态") {
          CouiItem(
            icon = { AgentGlyphIcon(AgentGlyph.AccountWallet, dark) },
            title = { CouiText(text = if (state.loggedIn) "已登录" else "未登录", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
            summary = { CouiText(text = state.currentText, kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) }
          )
          if (state.message.isNotEmpty()) {
            Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
              AgentStatusPill(
                text = state.message,
                bg = if (state.messageError) agentErrBg(dark) else agentOkBg(dark),
                fg = if (state.messageError) agentErrText(dark) else agentOkText(dark)
              )
            }
          }
        }

        CouiGroup(title = "账号凭据") {
          CouiTextField(
            value = state.name,
            onValueChange = { state.name = it },
            enabled = !state.busy,
            title = "账号名",
            placeholder = "输入字母或数字账号名",
            dark = dark
          )
          CouiDivider()
          CouiTextField(
            value = state.key,
            onValueChange = { state.key = it },
            enabled = !state.busy,
            title = "账号密钥",
            placeholder = "输入账号密钥",
            visualTransformation = if (state.showKey) VisualTransformation.None else PasswordVisualTransformation(),
            dark = dark
          )
          CouiDivider()
          CouiItem(
            title = { CouiText(text = "显示密钥", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
            trailing = { CouiCheckbox(checked = state.showKey) },
            onClick = { state.showKey = !state.showKey }
          )
          CouiDivider()
          Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            CouiButton(
              modifier = Modifier.fillMaxWidth(),
              style = CouiButtonStyle.Primary,
              enabled = !state.busy,
              dark = dark,
              onClick = cb::onLogin
            ) {
              CouiText(text = if (state.busy) "处理中…" else "登录", kind = CouiTextKind.Button)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
              CouiButton(
                modifier = Modifier.weight(1f),
                style = CouiButtonStyle.Secondary,
                enabled = !state.busy,
                dark = dark,
                onClick = { state.confirmRegister = true }
              ) {
                CouiText(text = "注册新账号", kind = CouiTextKind.Button)
              }
              CouiButton(
                modifier = Modifier.weight(1f),
                style = if (state.loggedIn) CouiButtonStyle.Primary else CouiButtonStyle.Secondary,
                colors = if (state.loggedIn) agentDangerButtonColors(dark) else CouiButtonDefaults.secondaryColors(dark),
                enabled = !state.busy,
                dark = dark,
                onClick = {
                  if (state.loggedIn) state.confirmLogout = true else cb.onSkipOrLogout()
                }
              ) {
                CouiText(text = if (state.loggedIn) "退出登录" else "稍后再说", kind = CouiTextKind.Button)
              }
            }
          }
        }

        CouiGroup(title = "说明与同步目标") {
          CouiItem(
            title = { CouiText(text = "账号规则", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
            summary = {
              CouiText(
                text = "· ${state.nameRule}\n· ${state.keyRule}\n· ${state.syncTarget}",
                kind = CouiTextKind.ItemSummary,
                color = scheme.onSurfaceVariant
              )
            }
          )
        }
      }
    }
  }
}

// ═══════════════════════════════════════════════════════════════════════
// 3. PurchaseActivity
// ═══════════════════════════════════════════════════════════════════════

@Stable
class AgentPurchaseUiState {
  var themeMode by mutableStateOf(CouiSpecs.MODE_SYSTEM)
  var paletteId by mutableStateOf(CouiSpecs.CURATED_PALETTES[0].id)
  var quotaText by mutableStateOf("")
  var hasKey by mutableStateOf(false)
  var keyLabel by mutableStateOf("")
  var keyInput by mutableStateOf("")
  var singleModel by mutableStateOf(false)
  var currentKeyDesc by mutableStateOf("")
  var message by mutableStateOf("")
  var messageError by mutableStateOf(false)
  var busy by mutableStateOf(false)
}

interface AgentPurchaseCallbacks {
  fun onBack()
  fun onSaveOrClearKey()
  fun onSingleModelChanged(enabled: Boolean)
  fun onOpenBuyPage()
  fun onOpenKeysPage()
}

@Composable
internal fun AgentPurchaseScreen(
  state: AgentPurchaseUiState,
  cb: AgentPurchaseCallbacks
) {
  val scrollState = rememberScrollState()
  val tileShape = remember { CouiShape(16.dp, 3f) }
  AgentCouiTheme(themeMode = state.themeMode, paletteId = state.paletteId) { dark, _, scheme ->
    AgentCouiPage(
      title = "额度充值",
      scrollState = scrollState,
      dark = dark,
      onBack = cb::onBack
    ) { innerPadding ->
      Column(
        modifier = Modifier
          .fillMaxSize()
          .couiVerticalScroll(scrollState)
          .padding(innerPadding)
          .padding(bottom = 28.dp)
      ) {
        CouiGroup(title = "DeepSeek API Key") {
          CouiItem(
            icon = { AgentGlyphIcon(AgentGlyph.AuthLock, dark) },
            title = { CouiText(text = "当前凭据", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
            summary = { CouiText(text = state.keyLabel, kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) }
          )
          CouiDivider()
          CouiTextField(
            value = state.keyInput,
            onValueChange = { state.keyInput = it },
            enabled = !state.hasKey && !state.busy,
            title = "API Key",
            placeholder = "粘贴 DeepSeek sk-… 密钥",
            dark = dark
          )
          CouiDivider()
          CouiItem(
            title = { CouiText(text = "单模型模式", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
            summary = { CouiText(text = "所有语音与规划统一使用主模型，避免额外按量计费", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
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
          Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            CouiButton(
              modifier = Modifier.weight(1f),
              style = CouiButtonStyle.Secondary,
              enabled = !state.busy,
              dark = dark,
              onClick = cb::onOpenKeysPage
            ) {
              CouiText(text = "去创建 API Key", kind = CouiTextKind.Button)
            }
            CouiButton(
              modifier = Modifier.weight(1f),
              style = CouiButtonStyle.Primary,
              enabled = !state.busy,
              dark = dark,
              onClick = cb::onSaveOrClearKey
            ) {
              CouiText(
                text = if (state.busy) "校验中…" else if (state.hasKey) "更换 API Key" else "保存 API Key",
                kind = CouiTextKind.Button
              )
            }
          }
          if (state.message.isNotEmpty()) {
            Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
              AgentStatusPill(
                text = state.message,
                bg = if (state.messageError) agentErrBg(dark) else agentOkBg(dark),
                fg = if (state.messageError) agentErrText(dark) else agentOkText(dark)
              )
            }
          }
        }

        CouiGroup(
          title = "在 DeepSeek 官方页面充值",
          footer = "支付由您本人在 DeepSeek 官方页面完成，App 内不代收任何费用。"
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
          ) {
            val tileBg = if (dark) Color(0xFF262628) else Color(0xFFF5F6F7)
            val packs = listOf(
              "体验包 · 约 ￥5" to "适合先试一小段 · 默认 deepseek-flash",
              "标准包 · 约 ￥18" to "日常使用 · 按实际用量扣减",
              "专业包 · 约 ￥48" to "重度使用 · 随时在官方控制台查看余额"
            )
            packs.forEach { (title, note) ->
              val src = remember(title) { MutableInteractionSource() }
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .clip(tileShape)
                  .background(tileBg)
                  .couiButtonFeedback(dark, src, enabled = true)
                  .clickable(src, null, role = Role.Button, onClick = cb::onOpenBuyPage)
                  .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  CouiText(text = title, kind = CouiTextKind.ItemTitle, color = scheme.onSurface)
                  CouiText(text = note, kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant)
                }
                CouiChevron()
              }
            }
            CouiButton(
              modifier = Modifier.fillMaxWidth(),
              style = CouiButtonStyle.Primary,
              dark = dark,
              onClick = cb::onOpenBuyPage
            ) {
              CouiText(text = "去 DeepSeek 官方充值页", kind = CouiTextKind.Button)
            }
          }
        }

        CouiGroup(title = "当前状态") {
          CouiItem(
            title = { CouiText(text = state.currentKeyDesc, kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
            summary = { CouiText(text = state.quotaText, kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) }
          )
        }
      }
    }
  }
}

// ═══════════════════════════════════════════════════════════════════════
// 4. AssistActivity (real COUI 45dp BottomSheet)
// ═══════════════════════════════════════════════════════════════════════

@Stable
class AgentAssistUiState {
  var themeMode by mutableStateOf(CouiSpecs.MODE_SYSTEM)
  var paletteId by mutableStateOf(CouiSpecs.CURATED_PALETTES[0].id)
  var hint by mutableStateOf("说出想让我帮你做的事，或直接打字输入")
  var input by mutableStateOf("")
  var micState by mutableIntStateOf(AGENT_MIC_IDLE)
}

interface AgentAssistCallbacks {
  fun onDismiss()
  fun onToggleMic()
  fun onRun()
}

@Composable
internal fun AgentAssistScreen(
  state: AgentAssistUiState,
  cb: AgentAssistCallbacks
) {
  val sheetVisible = remember { mutableStateOf(true) }
  AgentCouiTheme(themeMode = state.themeMode, paletteId = state.paletteId) { dark, _, scheme ->
    Box(Modifier.fillMaxSize()) {
      CouiBottomSheet(
        visible = sheetVisible,
        onDismissRequest = {
          sheetVisible.value = false
          cb.onDismiss()
        },
        dark = dark,
        showDragHandle = true,
        titleContent = {
          CouiText(text = "Agent Lite 助手", kind = CouiTextKind.SheetTitle, color = scheme.onSurface)
        },
        trailingButton = CouiSheetButton(
          label = "关闭",
          onClick = {
            sheetVisible.value = false
            cb.onDismiss()
          }
        )
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
          CouiText(text = state.hint, kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant)
          CouiGroup {
            CouiTextField(
              value = state.input,
              onValueChange = { state.input = it },
              placeholder = "例如：打开微信、调大音量…",
              minLines = 2,
              maxLines = 4,
              dark = dark
            )
          }
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val isRec = state.micState == AGENT_MIC_REC
            val micText = when (state.micState) {
              AGENT_MIC_REC -> "停止录音"
              AGENT_MIC_BUSY -> "识别中…"
              else -> "语音输入"
            }
            CouiButton(
              modifier = Modifier.weight(1f),
              style = if (isRec) CouiButtonStyle.Primary else CouiButtonStyle.Secondary,
              colors = if (isRec) agentDangerButtonColors(dark) else CouiButtonDefaults.secondaryColors(dark),
              enabled = state.micState != AGENT_MIC_BUSY,
              dark = dark,
              onClick = cb::onToggleMic
            ) {
              CouiText(text = micText, kind = CouiTextKind.Button)
            }
            CouiButton(
              modifier = Modifier.weight(1f),
              style = CouiButtonStyle.Primary,
              dark = dark,
              onClick = cb::onRun
            ) {
              CouiText(text = "开始执行", kind = CouiTextKind.Button)
            }
          }
          Spacer(Modifier.height(12.dp))
        }
      }
    }
  }
}
