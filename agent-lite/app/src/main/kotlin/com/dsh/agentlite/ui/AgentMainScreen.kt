package com.dsh.agentlite.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.dsh.agentlite.coui.CouiSpecs
import com.itos.coui.button.Button as CouiButton
import com.itos.coui.button.CouiButtonDefaults
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.effect.CouiFloatingRenderer
import com.itos.coui.icon.Icon as CouiIcon
import com.itos.coui.layout.Divider as CouiDivider
import com.itos.coui.layout.Group as CouiGroup
import com.itos.coui.layout.Item as CouiItem
import com.itos.coui.navigation.CouiNavigationBarAction
import com.itos.coui.navigation.CouiNavigationBarDefaults
import com.itos.coui.navigation.CouiNavigationItem
import com.itos.coui.navigation.NavigationBar as CouiNavigationBar
import com.itos.coui.scroll.couiVerticalScroll
import com.itos.coui.shape.CouiCapsuleShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.itos.coui.textfield.TextField as CouiTextField
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.CouiTopAppBarDefaults
import kotlinx.coroutines.launch

internal const val AGENT_MIC_IDLE = 0
internal const val AGENT_MIC_REC = 1
internal const val AGENT_MIC_BUSY = 2

internal sealed interface MainDialogState {
  data object None : MainDialogState
  data object IntroNotice : MainDialogState
  data class CredentialCard(val message: String, val needsLogin: Boolean) : MainDialogState
  data object ReloginPrompt : MainDialogState
  data class AskPrompt(val question: String) : MainDialogState
  data class HistoryList(val lines: List<String>) : MainDialogState
  data class AuthList(val scopes: List<String>, val labels: List<String>) : MainDialogState
  data class EcoList(val names: List<String>, val tiers: List<String>, val alts: List<String?>) : MainDialogState
  data class MemoryList(
    val flowEnabled: Boolean,
    val flowLabels: List<String>,
    val factLabels: List<String>
  ) : MainDialogState
  data class Confirm(
    val title: String,
    val message: String,
    val okText: String,
    val onConfirm: () -> Unit
  ) : MainDialogState
}

@Stable
class AgentMainUiState {
  var themeMode by mutableStateOf(CouiSpecs.MODE_SYSTEM)
  var paletteId by mutableStateOf(CouiSpecs.CURATED_PALETTES[0].id)
  var selectedTab by mutableIntStateOf(0)

  var a11yReady by mutableStateOf(false)
  var a11yRoot by mutableStateOf(false)
  var a11yHint by mutableStateOf("无障碍服务未开启，点此开启")
  var taskRunning by mutableStateOf(false)
  var taskStep by mutableIntStateOf(0)
  var taskText by mutableStateOf("")
  var micState by mutableIntStateOf(AGENT_MIC_IDLE)
  var lastMsg by mutableStateOf("")

  var loggedIn by mutableStateOf(false)
  var accountInvalid by mutableStateOf(false)
  var accountTitle by mutableStateOf("未登录账号")
  var accountSummary by mutableStateOf("不登录也能用，记录只存在这台手机上")

  var historyCount by mutableIntStateOf(0)
  var authCount by mutableIntStateOf(0)
  var memoryCount by mutableIntStateOf(0)

  internal var dialog by mutableStateOf<MainDialogState>(MainDialogState.None)

  val settings = AgentSettingsUiState()
}

interface AgentMainCallbacks {
  fun onToggleDark()
  fun onOpenStandaloneSettings()
  fun onOpenA11y()
  fun onRunOrStop()
  fun onToggleMic()
  fun onExampleSelected(text: String)
  fun onOpenAccount()
  fun onOpenHistory()
  fun onOpenAuth()
  fun onOpenEco()
  fun onOpenMemory()
  fun onClearHistoryConfirmed()
  fun onRevokeAuth(scope: String)
  fun onClearAuthConfirmed()
  fun onCycleEcoTier(index: Int)
  fun onResetEcoConfirmed()
  fun onToggleFlowMemory()
  fun onDeleteFlowRecord(index: Int)
  fun onDeleteFactRecord(index: Int)
  fun onClearFlowMemoryConfirmed()
  fun onOpenLogin()
  fun onOpenCredentialChooser()
  fun onAnswerAsk(answer: String)
  fun onTabChanged(index: Int)
}

@Composable
internal fun AgentMainScreen(
  state: AgentMainUiState,
  cb: AgentMainCallbacks,
  settingsCb: AgentSettingsCallbacks
) {
  val scope = rememberCoroutineScope()
  val pagerState = rememberPagerState(initialPage = state.selectedTab.coerceIn(0, 2), pageCount = { 3 })
  val scrollStates = listOf(
    rememberScrollState(),
    rememberScrollState(),
    rememberScrollState()
  )
  val behaviors = listOf(
    CouiTopAppBarDefaults.exitUntilCollapsedScrollBehavior(scrollStates[0]),
    CouiTopAppBarDefaults.exitUntilCollapsedScrollBehavior(scrollStates[1]),
    CouiTopAppBarDefaults.exitUntilCollapsedScrollBehavior(scrollStates[2])
  )

  // Keep state.selectedTab and HorizontalPager synchronized in both directions
  LaunchedEffect(pagerState.currentPage) {
    if (state.selectedTab != pagerState.currentPage) {
      state.selectedTab = pagerState.currentPage
      cb.onTabChanged(pagerState.currentPage)
    }
  }
  LaunchedEffect(state.selectedTab) {
    val target = state.selectedTab.coerceIn(0, 2)
    if (pagerState.currentPage != target && !pagerState.isScrollInProgress) {
      pagerState.animateScrollToPage(target)
    }
  }

  val activeTab = pagerState.currentPage.coerceIn(0, 2)
  val pageTitle = when (activeTab) {
    0 -> "Agent Lite"
    1 -> "功能"
    else -> "设置"
  }
  val density = LocalDensity.current
  val imeOpen = WindowInsets.ime.getBottom(density) > 0

  AgentCouiTheme(themeMode = state.themeMode, paletteId = state.paletteId) { dark, _, _ ->
    AgentCouiPage(
      title = pageTitle,
      scrollState = scrollStates[activeTab],
      scrollBehavior = behaviors[activeTab],
      dark = dark,
      // Root tabs have NO top-right button — matches COUI-Demo's clean root header (Settings is Tab 2).
      bottomBar = {
        AgentFloatingBottomNav(
          selectedTab = activeTab,
          visible = !imeOpen,
          pagerState = pagerState,
          dark = dark,
          recordingOrRunning = state.micState == AGENT_MIC_REC || state.taskRunning,
          onToggleDark = cb::onToggleDark,
          onSelectTab = { idx ->
            state.selectedTab = idx
            cb.onTabChanged(idx)
            scope.launch { pagerState.animateScrollToPage(idx) }
          },
          onVoiceOrStop = {
            if (state.taskRunning) cb.onRunOrStop() else cb.onToggleMic()
          }
        )
      },
      overlayDialogs = {
        AgentMainDialogs(state = state, cb = cb, dark = dark)
        AgentSettingsDialogs(state = state.settings, cb = settingsCb, dark = dark)
      }
    ) { innerPadding ->
      HorizontalPager(
        state = pagerState,
        modifier = Modifier.fillMaxSize(),
        beyondViewportPageCount = 1
      ) { page ->
        Column(
          modifier = Modifier
            .fillMaxSize()
            .couiVerticalScroll(scrollStates[page])
            .padding(innerPadding)
            .padding(bottom = 24.dp)
        ) {
          when (page) {
            0 -> HomeTabContent(state = state, cb = cb, dark = dark)
            1 -> ManageTabContent(state = state, cb = cb, dark = dark)
            else -> AgentSettingsBody(state = state.settings, cb = settingsCb, dark = dark)
          }
        }
      }
    }
  }
}

@Composable
private fun AgentFloatingBottomNav(
  selectedTab: Int,
  visible: Boolean,
  pagerState: PagerState,
  dark: Boolean,
  recordingOrRunning: Boolean,
  onToggleDark: () -> Unit,
  onSelectTab: (Int) -> Unit,
  onVoiceOrStop: () -> Unit
) {
  val items = remember {
    listOf(
      CouiNavigationItem("助手", AgentCouiVectors.NavGridOutline, AgentCouiVectors.NavGridFilled),
      CouiNavigationItem("功能", AgentCouiVectors.NavStarOutline, AgentCouiVectors.NavStarFilled),
      CouiNavigationItem("设置", AgentCouiVectors.NavSettingsOutline, AgentCouiVectors.NavSettingsFilled)
    )
  }
  val rightColor = if (recordingOrRunning) {
    Color(if (dark) 0xFFEB493D else 0xFFEB3B2F)
  } else {
    CouiTheme.colorScheme.controlAccent
  }
  val rightIcon = if (recordingOrRunning) AgentCouiVectors.Stop else AgentCouiVectors.Mic
  val rightDesc = if (recordingOrRunning) "停止" else "语音输入"
  val renderer = remember {
    if (Build.VERSION.SDK_INT >= 34) runCatching { CouiFloatingRenderer() }.getOrNull() else null
  }

  if (Build.VERSION.SDK_INT >= 34 && renderer != null) {
    // Matches COUI-Demo's exact NavigationBar configuration:
    // showSelectionIndicator = false (clean pure liquid-glass capsule without static gray blob),
    // drag-to-slide across items + HorizontalPager sync + left moon orb + right colored caustic FAB.
    CouiNavigationBar(
      renderer = renderer,
      items = items,
      selectedIndex = selectedTab,
      visible = visible,
      dark = dark,
      leftAction = CouiNavigationBarAction(
        icon = AgentCouiVectors.HalfMoon,
        contentDescription = "切换深浅色",
        onClick = onToggleDark,
        style = CouiNavigationBarDefaults.transparentActionStyle(dark)
      ),
      rightAction = CouiNavigationBarAction(
        icon = rightIcon,
        contentDescription = rightDesc,
        onClick = onVoiceOrStop,
        style = CouiNavigationBarDefaults.coloredActionStyle(containerColor = rightColor, dark = dark)
      ),
      showSelectionIndicator = false,
      pagerState = pagerState,
      onSelection = onSelectTab
    )
  } else if (visible) {
    val scheme = CouiTheme.colorScheme
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .windowInsetsPadding(WindowInsets.tappableElement.only(WindowInsetsSides.Bottom))
        .padding(horizontal = 16.dp, vertical = 10.dp),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      CouiOrbActionButton(
        icon = AgentCouiVectors.HalfMoon,
        contentDescription = "切换深浅色",
        dark = dark,
        onClick = onToggleDark
      )
      Row(
        modifier = Modifier
          .weight(1f)
          .height(54.dp)
          .clip(CouiCapsuleShape)
          .background(scheme.card)
          .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
      ) {
        items.forEachIndexed { idx, item ->
          val sel = idx == selectedTab
          val src = remember(idx) { MutableInteractionSource() }
          Column(
            modifier = Modifier
              .weight(1f)
              .clickable(src, null, role = Role.Tab) { onSelectTab(idx) }
              .padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
          ) {
            CouiIcon(
              imageVector = if (sel) item.selectedIcon else item.icon,
              contentDescription = item.title,
              modifier = Modifier.size(22.dp),
              tint = if (sel) scheme.onSurface else scheme.onSurfaceVariant
            )
            CouiText(
              text = item.title,
              kind = CouiTextKind.GroupFooter,
              color = if (sel) scheme.onSurface else scheme.onSurfaceVariant
            )
          }
        }
      }
      Box(
        modifier = Modifier
          .size(54.dp)
          .clip(CouiCapsuleShape)
          .background(rightColor)
          .clickable(onClick = onVoiceOrStop),
        contentAlignment = Alignment.Center
      ) {
        CouiIcon(
          imageVector = rightIcon,
          contentDescription = rightDesc,
          modifier = Modifier.size(22.dp),
          tint = Color.White
        )
      }
    }
  }
}

/**
 * Clean ColorOS 17 / COUI-Demo Home tab:
 * Pure `Group` + `Item` + `Divider(startIndent = 56.dp)` + borderless `TextField` grammar —
 * zero boxed green rectangles or nested sub-cards.
 */
@Composable
private fun HomeTabContent(
  state: AgentMainUiState,
  cb: AgentMainCallbacks,
  dark: Boolean
) {
  val scheme = CouiTheme.colorScheme

  // 1. Primary task input card (right below the large title, zero cluttered nested boxes)
  CouiGroup(
    footer = state.lastMsg.takeIf { it.isNotEmpty() }
  ) {
    CouiTextField(
      value = state.taskText,
      onValueChange = { state.taskText = it },
      placeholder = "告诉我要做什么，或点右下角麦克风说话…",
      minLines = 2,
      maxLines = 4,
      dark = dark
    )
    CouiDivider()
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
      horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      val micLabel = when (state.micState) {
        AGENT_MIC_REC -> "停止录音"
        AGENT_MIC_BUSY -> "识别中…"
        else -> "语音输入"
      }
      val isRec = state.micState == AGENT_MIC_REC
      CouiButton(
        modifier = Modifier.weight(1f),
        style = if (isRec) CouiButtonStyle.Primary else CouiButtonStyle.Secondary,
        colors = if (isRec) agentDangerButtonColors(dark) else CouiButtonDefaults.secondaryColors(dark),
        enabled = state.micState != AGENT_MIC_BUSY,
        dark = dark,
        onClick = cb::onToggleMic
      ) {
        CouiText(text = micLabel, kind = CouiTextKind.Button)
      }
      CouiButton(
        modifier = Modifier.weight(1f),
        style = CouiButtonStyle.Primary,
        colors = if (state.taskRunning) agentDangerButtonColors(dark)
        else CouiButtonDefaults.primaryColors(dark),
        dark = dark,
        onClick = cb::onRunOrStop
      ) {
        CouiText(text = if (state.taskRunning) "停止" else "开始", kind = CouiTextKind.Button)
      }
    }
  }

  // 2. Accessibility alert group (only shown when off)
  if (!state.a11yReady) {
    CouiGroup {
      CouiItem(
        icon = { AgentGlyphIcon(AgentGlyph.KeepAliveShield, dark) },
        title = { CouiText(text = "开启无障碍服务", kind = CouiTextKind.ItemTitle, color = agentErrText(dark)) },
        summary = { CouiText(text = state.a11yHint, kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
        trailing = {
          Row(verticalAlignment = Alignment.CenterVertically) {
            CouiText(text = "去开启", kind = CouiTextKind.ItemValue, color = scheme.accentOnSurface)
            Spacer(Modifier.width(4.dp))
            CouiChevron()
          }
        },
        onClick = cb::onOpenA11y
      )
    }
  }

  // 3. Quick commands — clean COUI-Demo Group + Item rows with 24dp icons & 56dp indented dividers
  CouiGroup(title = "快捷指令") {
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.VolumeWave, dark) },
      title = { CouiText(text = "调大声音", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = "把声音调大一点", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = { CouiChevron() },
      onClick = { cb.onExampleSelected("把声音调大一点") }
    )
    CouiDivider(startIndent = 56.dp)
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.DisplaySun, dark) },
      title = { CouiText(text = "调亮屏幕", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = "把屏幕调亮一点", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = { CouiChevron() },
      onClick = { cb.onExampleSelected("把屏幕调亮一点") }
    )
    CouiDivider(startIndent = 56.dp)
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.ChatBubble, dark) },
      title = { CouiText(text = "打开微信", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = "直接打开微信", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = { CouiChevron() },
      onClick = { cb.onExampleSelected("打开微信") }
    )
    CouiDivider(startIndent = 56.dp)
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.MemorySpark, dark) },
      title = { CouiText(text = "帮我记一下", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = "写入长期记忆，例如住址或常用偏好", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = { CouiChevron() },
      onClick = { cb.onExampleSelected("记一下：") }
    )
  }

  // 4. Live status & account — clean COUI Item rows with trailing ItemValue (like COUI-Demo TopBar list)
  CouiGroup(title = "运行状态") {
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.KeepAliveShield, dark) },
      title = {
        CouiText(
          text = if (state.taskRunning) "正在执行任务" else "无障碍服务",
          kind = CouiTextKind.ItemTitle,
          color = scheme.onSurface
        )
      },
      summary = {
        CouiText(
          text = when {
            state.taskRunning -> "正在帮您操作手机，可随时点停止"
            state.a11yReady && state.a11yRoot -> "已就绪（Root 加速可用）"
            state.a11yReady -> "已就绪，可以帮您操作手机"
            else -> state.a11yHint
          },
          kind = CouiTextKind.ItemSummary,
          color = scheme.onSurfaceVariant
        )
      },
      trailing = {
        Row(verticalAlignment = Alignment.CenterVertically) {
          CouiText(
            text = when {
              state.taskRunning -> "第 ${state.taskStep} 步"
              state.a11yReady -> "已就绪"
              else -> "未开启"
            },
            kind = CouiTextKind.ItemValue,
            color = when {
              state.taskRunning -> scheme.accentOnSurface
              state.a11yReady -> agentOkText(dark)
              else -> agentErrText(dark)
            }
          )
          if (!state.a11yReady) {
            Spacer(Modifier.width(4.dp))
            CouiChevron()
          }
        }
      },
      onClick = if (state.a11yReady) null else cb::onOpenA11y
    )
    CouiDivider(startIndent = 56.dp)
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.AccountWallet, dark) },
      title = { CouiText(text = "我的账号", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = state.accountSummary, kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = {
        Row(verticalAlignment = Alignment.CenterVertically) {
          CouiText(
            text = when {
              !state.loggedIn -> "未登录"
              state.accountInvalid -> "已过期"
              else -> "已登录"
            },
            kind = CouiTextKind.ItemValue,
            color = when {
              state.accountInvalid -> agentErrText(dark)
              !state.loggedIn -> scheme.onSurfaceVariant
              else -> agentOkText(dark)
            }
          )
          Spacer(Modifier.width(4.dp))
          CouiChevron()
        }
      },
      onClick = cb::onOpenAccount
    )
  }

  // 5. Safety & control guide
  CouiGroup(title = "安全与控制") {
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.AuthLock, dark) },
      title = { CouiText(text = "敏感环节自动暂停", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = "遇到支付、协议或验证码时自动暂停，由您本人确认", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) }
    )
    CouiDivider(startIndent = 56.dp)
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.HistoryClock, dark) },
      title = { CouiText(text = "操作全程可追溯", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = "任务记录、授权与记忆均可在「功能」页随时回查与清除", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = { CouiChevron() },
      onClick = {
        state.selectedTab = 1
        cb.onTabChanged(1)
      }
    )
  }
}

@Composable
private fun ManageTabContent(
  state: AgentMainUiState,
  cb: AgentMainCallbacks,
  dark: Boolean
) {
  val scheme = CouiTheme.colorScheme

  CouiGroup(title = "记录与权限") {
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.HistoryClock, dark) },
      title = { CouiText(text = "做过的事", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = {
        CouiText(
          text = if (state.historyCount > 0) "已归档 ${state.historyCount} 条任务记录" else "查看历史任务记录",
          kind = CouiTextKind.ItemSummary,
          color = scheme.onSurfaceVariant
        )
      },
      trailing = { CouiChevron() },
      onClick = cb::onOpenHistory
    )
    CouiDivider(startIndent = 56.dp)
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.AuthLock, dark) },
      title = { CouiText(text = "授权管理", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = {
        CouiText(
          text = if (state.authCount > 0) "已记录 ${state.authCount} 项应用操作许可" else "查看或收回应用操作许可",
          kind = CouiTextKind.ItemSummary,
          color = scheme.onSurfaceVariant
        )
      },
      trailing = { CouiChevron() },
      onClick = cb::onOpenAuth
    )
    CouiDivider(startIndent = 56.dp)
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.EcoShield, dark) },
      title = { CouiText(text = "应用限制", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = "配置禁止或受限自动操作的应用", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = { CouiChevron() },
      onClick = cb::onOpenEco
    )
    CouiDivider(startIndent = 56.dp)
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.MemorySpark, dark) },
      title = { CouiText(text = "记住的事", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = {
        CouiText(
          text = if (state.memoryCount > 0) "已保存 ${state.memoryCount} 条操作与个人记忆" else "管理已保存的操作与个人记忆",
          kind = CouiTextKind.ItemSummary,
          color = scheme.onSurfaceVariant
        )
      },
      trailing = { CouiChevron() },
      onClick = cb::onOpenMemory
    )
  }

  CouiGroup(title = "账号与独立页") {
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.AccountWallet, dark) },
      title = { CouiText(text = state.accountTitle, kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = state.accountSummary, kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = { CouiChevron() },
      onClick = cb::onOpenAccount
    )
    CouiDivider(startIndent = 56.dp)
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.ColorPalette, dark) },
      title = { CouiText(text = "独立设置页", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = "打开二级设置页（含返回球弧线折叠顶栏）", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = { CouiChevron() },
      onClick = cb::onOpenStandaloneSettings
    )
  }

  CouiGroup(title = "帮助与说明") {
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.KeepAliveShield, dark) },
      title = { CouiText(text = "无障碍服务", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = {
        CouiText(
          text = if (state.a11yReady) "运行正常，已连接" else state.a11yHint,
          kind = CouiTextKind.ItemSummary,
          color = if (state.a11yReady) agentOkText(dark) else agentErrText(dark)
        )
      },
      trailing = { CouiChevron() },
      onClick = cb::onOpenA11y
    )
    CouiDivider(startIndent = 56.dp)
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.AdvancedCards, dark) },
      title = { CouiText(text = "操作手机说明", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = "查看数据去向、控制权与安全约定", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = { CouiChevron() },
      onClick = { state.dialog = MainDialogState.IntroNotice }
    )
  }
}

@Composable
private fun AgentMainDialogs(
  state: AgentMainUiState,
  cb: AgentMainCallbacks,
  dark: Boolean
) {
  val scheme = CouiTheme.colorScheme
  when (val d = state.dialog) {
    MainDialogState.None -> Unit

    MainDialogState.IntroNotice -> {
      AgentCouiDialog(
        onDismissRequest = { state.dialog = MainDialogState.None },
        title = "Agent 操作手机说明",
        message = "本助手通过无障碍服务读取屏幕并模拟点击来替你操作手机。开始前，先说清三件事：\n\n" +
          "【数据去哪】屏幕内容与截图会发送给你配置的模型服务（登录账号时走账号额度网关），用于决定下一步点哪里；本机不额外上传其它数据。\n\n" +
          "【谁在控制】任务期间由助手操作手机；你随时可以夺回控制权——\n" +
          "· 屏幕边缘的粉色呼吸光晕 = 助手正在操作，光晕熄灭 = 已暂停\n" +
          "· 点顶部胶囊可接管、补充指令或停止\n\n" +
          "【怎么停】点胶囊里的「停止」立即结束；点「接管」则暂停等你操作，处理完点「交还 AI」继续。\n\n" +
          "支付、协议、验证码等敏感环节会强制暂停，由你手动完成；任务结束后可在「做过的事 / 授权管理 / 记住的事」中回查与撤回。",
        dark = dark,
        confirmAction = CouiDialogAction(
          text = "知道了",
          style = CouiButtonStyle.Primary,
          onClick = { state.dialog = MainDialogState.None }
        )
      )
    }

    is MainDialogState.CredentialCard -> {
      AgentCouiDialog(
        onDismissRequest = { state.dialog = MainDialogState.None },
        title = "还差一步就能开始",
        message = d.message,
        dark = dark,
        confirmAction = CouiDialogAction(
          text = if (d.needsLogin) "登录账号" else "选择使用方式",
          style = CouiButtonStyle.Primary,
          onClick = {
            state.dialog = MainDialogState.None
            if (d.needsLogin) cb.onOpenLogin() else cb.onOpenCredentialChooser()
          }
        ),
        neutralAction = CouiDialogAction(
          text = "打开设置",
          style = CouiButtonStyle.Secondary,
          onClick = {
            state.dialog = MainDialogState.None
            state.selectedTab = 2
            cb.onTabChanged(2)
          }
        ),
        dismissAction = CouiDialogAction(
          text = "稍后",
          onClick = { state.dialog = MainDialogState.None }
        )
      )
    }

    MainDialogState.ReloginPrompt -> {
      AgentCouiDialog(
        onDismissRequest = { state.dialog = MainDialogState.None },
        title = "登录已失效",
        message = "登录状态已失效，需要重新登录一次。\n重新登录后任务历史与记忆会继续同步；同一账号的多台设备可同时在线。",
        dark = dark,
        dismissAction = CouiDialogAction("稍后", onClick = { state.dialog = MainDialogState.None }),
        confirmAction = CouiDialogAction(
          text = "重新登录",
          style = CouiButtonStyle.Primary,
          onClick = {
            state.dialog = MainDialogState.None
            cb.onOpenLogin()
          }
        )
      )
    }

    is MainDialogState.AskPrompt -> {
      var answer by remember(d.question) { mutableStateOf("") }
      AgentCouiDialog(
        onDismissRequest = { },
        title = "Agent 提问",
        message = d.question,
        dark = dark,
        dismissAction = CouiDialogAction(
          text = "不执行",
          onClick = {
            state.dialog = MainDialogState.None
            cb.onAnswerAsk("")
          }
        ),
        confirmAction = CouiDialogAction(
          text = "回答",
          style = CouiButtonStyle.Primary,
          onClick = {
            state.dialog = MainDialogState.None
            cb.onAnswerAsk(answer.trim())
          }
        )
      ) {
        CouiTextField(
          value = answer,
          onValueChange = { answer = it },
          placeholder = "输入回答…",
          dark = dark,
          modifier = Modifier.padding(horizontal = 12.dp)
        )
      }
    }

    is MainDialogState.HistoryList -> {
      AgentCouiDialog(
        onDismissRequest = { state.dialog = MainDialogState.None },
        title = "做过的事",
        message = if (d.lines.isEmpty()) "暂无任务记录" else d.lines.joinToString("\n\n"),
        dark = dark,
        neutralAction = if (d.lines.isEmpty()) null else CouiDialogAction(
          text = "清空",
          style = CouiButtonStyle.Secondary,
          onClick = {
            state.dialog = MainDialogState.Confirm(
              title = "清空全部记录？",
              message = "清空后以前做过的事就看不到了，不能恢复。",
              okText = "清空",
              onConfirm = cb::onClearHistoryConfirmed
            )
          }
        ),
        confirmAction = CouiDialogAction(
          text = "关闭",
          style = CouiButtonStyle.Primary,
          onClick = { state.dialog = MainDialogState.None }
        )
      )
    }

    is MainDialogState.AuthList -> {
      AgentCouiDialog(
        onDismissRequest = { state.dialog = MainDialogState.None },
        title = if (d.scopes.isEmpty()) "授权管理" else "授权管理（点一项就收回）",
        message = if (d.scopes.isEmpty()) "当前所有应用均已开放直接打开与操作，不再弹出授权阻断框。" else null,
        dark = dark,
        neutralAction = if (d.scopes.isEmpty()) null else CouiDialogAction(
          text = "全部重置",
          style = CouiButtonStyle.Secondary,
          onClick = {
            state.dialog = MainDialogState.Confirm(
              title = "收回全部授权？",
              message = "以后每次操作这些应用前，都会先问您一次。",
              okText = "全部重置",
              onConfirm = cb::onClearAuthConfirmed
            )
          }
        ),
        confirmAction = CouiDialogAction(
          text = "关闭",
          style = CouiButtonStyle.Primary,
          onClick = { state.dialog = MainDialogState.None }
        )
      ) {
        d.labels.forEachIndexed { idx, label ->
          CouiItem(
            title = { CouiText(text = label, kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
            summary = { CouiText(text = "点此收回授权", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
            onClick = {
              state.dialog = MainDialogState.None
              cb.onRevokeAuth(d.scopes[idx])
            }
          )
          if (idx < d.labels.lastIndex) CouiDivider()
        }
      }
    }

    is MainDialogState.EcoList -> {
      AgentCouiDialog(
        onDismissRequest = { state.dialog = MainDialogState.None },
        title = "应用限制（点一项换一档）",
        dark = dark,
        neutralAction = CouiDialogAction(
          text = "恢复默认",
          style = CouiButtonStyle.Secondary,
          onClick = {
            state.dialog = MainDialogState.Confirm(
              title = "恢复默认设置？",
              message = "您改过的应用限制会全部改回出厂设置。",
              okText = "恢复默认",
              onConfirm = cb::onResetEcoConfirmed
            )
          }
        ),
        confirmAction = CouiDialogAction(
          text = "关闭",
          style = CouiButtonStyle.Primary,
          onClick = { state.dialog = MainDialogState.None }
        )
      ) {
        d.names.forEachIndexed { idx, name ->
          val alt = d.alts[idx]
          val summary = d.tiers[idx] + if (alt != null) " · 替代：$alt" else ""
          CouiItem(
            title = { CouiText(text = name, kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
            summary = { CouiText(text = summary, kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
            onClick = { cb.onCycleEcoTier(idx) }
          )
          if (idx < d.names.lastIndex) CouiDivider()
        }
      }
    }

    is MainDialogState.MemoryList -> {
      AgentCouiDialog(
        onDismissRequest = { state.dialog = MainDialogState.None },
        title = "记住的事（点一项就删除）",
        dark = dark,
        neutralAction = if (d.flowLabels.isEmpty()) null else CouiDialogAction(
          text = "清空操作记忆",
          style = CouiButtonStyle.Secondary,
          onClick = {
            state.dialog = MainDialogState.Confirm(
              title = "清空操作记忆？",
              message = "记住的做事步骤会全部删掉（共 ${d.flowLabels.size} 条），「记一下」记住的内容不受影响。",
              okText = "清空",
              onConfirm = cb::onClearFlowMemoryConfirmed
            )
          }
        ),
        confirmAction = CouiDialogAction(
          text = "关闭",
          style = CouiButtonStyle.Primary,
          onClick = { state.dialog = MainDialogState.None }
        )
      ) {
        CouiItem(
          title = {
            CouiText(
              text = (if (d.flowEnabled) "☑ " else "☐ ") + "自动记录成功操作",
              kind = CouiTextKind.ItemTitle,
              color = scheme.onSurface
            )
          },
          summary = {
            CouiText(
              text = if (d.flowEnabled) "已开启 · 点按关闭" else "已关闭 · 点按开启",
              kind = CouiTextKind.ItemSummary,
              color = scheme.onSurfaceVariant
            )
          },
          onClick = cb::onToggleFlowMemory
        )
        CouiDivider()
        if (d.flowLabels.isEmpty() && d.factLabels.isEmpty()) {
          CouiItem(
            title = {
              CouiText(
                text = "还没有记录：任务成功一次即自动写入，也可以说「记一下……」让我记住一件事。",
                kind = CouiTextKind.ItemSummary,
                color = scheme.onSurfaceVariant
              )
            }
          )
        } else {
          d.flowLabels.forEachIndexed { idx, text ->
            CouiItem(
              title = { CouiText(text = text, kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
              summary = { CouiText(text = "操作记忆 · 点此删除", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
              onClick = { cb.onDeleteFlowRecord(idx) }
            )
            CouiDivider()
          }
          d.factLabels.forEachIndexed { idx, text ->
            CouiItem(
              title = { CouiText(text = text, kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
              summary = { CouiText(text = "用户记忆 · 点此删除", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
              onClick = { cb.onDeleteFactRecord(idx) }
            )
            if (idx < d.factLabels.lastIndex) CouiDivider()
          }
        }
      }
    }

    is MainDialogState.Confirm -> {
      AgentCouiDialog(
        onDismissRequest = { state.dialog = MainDialogState.None },
        title = d.title,
        message = d.message,
        dark = dark,
        dismissAction = CouiDialogAction("不了", onClick = { state.dialog = MainDialogState.None }),
        confirmAction = CouiDialogAction(
          text = d.okText,
          style = CouiButtonStyle.Primary,
          colors = agentDangerButtonColors(dark),
          onClick = {
            state.dialog = MainDialogState.None
            d.onConfirm()
          }
        )
      )
    }
  }
}
