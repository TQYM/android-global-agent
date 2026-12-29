package com.dsh.agentlite.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.graphics.graphicsLayer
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
import com.itos.coui.search.SearchBar as CouiSearchBar
import com.itos.coui.search.rememberCouiSearchBarState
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
  data class CredentialChooser(val message: String) : MainDialogState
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
  fun onOpenPurchase()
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
  fun onSelectCredentialChannel(useOwnKey: Boolean)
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

  var searchQuery by remember { mutableStateOf("") }
  var searchExpanded by remember { mutableStateOf(false) }
  val homeSearchState = rememberCouiSearchBarState(expanded = searchExpanded && activeTab == 0)
  val searchResultsScroll = rememberScrollState()

  LaunchedEffect(activeTab) {
    if (activeTab != 0 && searchExpanded) {
      searchExpanded = false
      searchQuery = ""
    }
  }
  BackHandler(enabled = activeTab == 0 && searchExpanded) {
    searchExpanded = false
    searchQuery = ""
  }

  AgentCouiTheme(themeMode = state.themeMode, paletteId = state.paletteId) { dark, _, scheme ->
    AgentCouiPage(
      title = pageTitle,
      scrollState = scrollStates[activeTab],
      scrollBehavior = behaviors[activeTab],
      dark = dark,
      // Home tab (Tab 0) matches COUI-Demo Home & ColorOS 17 Settings Home:
      // CollapsingTopAppBar + persistent SearchBar -> "Agent Lite" fades out and disappears
      // completely on scroll up, leaving only the pinned frosted SearchBar below the status bar.
      searchState = if (activeTab == 0) homeSearchState else null,
      searchBar = if (activeTab == 0) {
        {
          CouiSearchBar(
            state = homeSearchState,
            query = searchQuery,
            onQueryChange = { searchQuery = it },
            onExpandedChange = { expanded ->
              searchExpanded = expanded
              if (!expanded) searchQuery = ""
            },
            placeholder = "搜功能，或直接打字告诉我做什么",
            cancelText = "取消",
            clearDescription = "清空搜索内容",
            dark = dark,
            shadowProgress = behaviors[0].state.collapsedFraction,
            onSearch = {
              val q = searchQuery.trim()
              if (q.isNotEmpty()) {
                state.taskText = q
                searchExpanded = false
                searchQuery = ""
                cb.onRunOrStop()
              }
            }
          )
        }
      } else null,
      bottomBar = {
        AgentFloatingBottomNav(
          selectedTab = activeTab,
          visible = !imeOpen && !(activeTab == 0 && homeSearchState.active),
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
      Box(Modifier.fillMaxSize()) {
        HorizontalPager(
          state = pagerState,
          modifier = Modifier.fillMaxSize(),
          userScrollEnabled = !(activeTab == 0 && homeSearchState.active),
          beyondViewportPageCount = 1
        ) { page ->
          val pageAlpha = if (page == 0) homeSearchState.contentAlpha else 1f
          val scrollEnabled = !(page == 0 && homeSearchState.active)
          Column(
            modifier = Modifier
              .fillMaxSize()
              .graphicsLayer { alpha = pageAlpha }
              .couiVerticalScroll(scrollStates[page], enabled = scrollEnabled)
              .padding(innerPadding)
              .padding(bottom = 24.dp)
          ) {
            when (page) {
              0 -> HomeTabContent(
                state = state,
                cb = cb,
                dark = dark,
                onScrollToTop = { scope.launch { scrollStates[0].animateScrollTo(0) } }
              )
              1 -> ManageTabContent(state = state, cb = cb, dark = dark)
              else -> AgentSettingsBody(state = state.settings, cb = settingsCb, dark = dark)
            }
          }
        }

        // Instant Search results overlay when Home SearchBar is active
        if (activeTab == 0 && homeSearchState.active) {
          HomeSearchOverlay(
            query = searchQuery,
            innerPadding = innerPadding,
            scrollState = searchResultsScroll,
            alpha = homeSearchState.resultsAlpha,
            bgColor = scheme.background,
            dark = dark,
            onRunDirectTask = { task ->
              state.taskText = task
              searchExpanded = false
              searchQuery = ""
              cb.onRunOrStop()
            },
            onFillExample = { text ->
              searchExpanded = false
              searchQuery = ""
              cb.onExampleSelected(text)
              scope.launch { scrollStates[0].animateScrollTo(0) }
            },
            onOpenAction = { act ->
              searchExpanded = false
              searchQuery = ""
              act()
            },
            cb = cb
          )
        }
      }
    }
  }
}

private data class HomeSearchEntry(
  val title: String,
  val summary: String,
  val glyph: AgentGlyph,
  val keywords: String,
  val onClick: () -> Unit
)

@Composable
private fun HomeSearchOverlay(
  query: String,
  innerPadding: PaddingValues,
  scrollState: androidx.compose.foundation.ScrollState,
  alpha: Float,
  bgColor: Color,
  dark: Boolean,
  onRunDirectTask: (String) -> Unit,
  onFillExample: (String) -> Unit,
  onOpenAction: (() -> Unit) -> Unit,
  cb: AgentMainCallbacks
) {
  val scheme = CouiTheme.colorScheme
  val allEntries = remember(cb) {
    listOf(
      HomeSearchEntry("调大声音", "把声音调大一点", AgentGlyph.VolumeWave, "声音 音量 调大", { onFillExample("把声音调大一点") }),
      HomeSearchEntry("调亮屏幕", "把屏幕调亮一点", AgentGlyph.DisplaySun, "屏幕 亮度 调亮", { onFillExample("把屏幕调亮一点") }),
      HomeSearchEntry("打开微信", "直接打开微信", AgentGlyph.ChatBubble, "微信 wechat 打开", { onFillExample("打开微信") }),
      HomeSearchEntry("帮我记一下", "写入长期记忆", AgentGlyph.MemorySpark, "记忆 记一下 记住", { onFillExample("记一下：") }),
      HomeSearchEntry("做过的事", "查看历史任务记录", AgentGlyph.HistoryClock, "历史 记录 任务", { onOpenAction(cb::onOpenHistory) }),
      HomeSearchEntry("授权管理", "查看或收回应用操作许可", AgentGlyph.AuthLock, "授权 权限 许可", { onOpenAction(cb::onOpenAuth) }),
      HomeSearchEntry("应用限制", "配置禁止或受限自动操作的应用", AgentGlyph.EcoShield, "限制 生态 应用", { onOpenAction(cb::onOpenEco) }),
      HomeSearchEntry("记住的事", "管理已保存的操作与个人记忆", AgentGlyph.MemorySpark, "记忆 记住 操作记忆", { onOpenAction(cb::onOpenMemory) }),
      HomeSearchEntry("无障碍服务", "前往系统无障碍设置", AgentGlyph.KeepAliveShield, "无障碍 权限 保活", { onOpenAction(cb::onOpenA11y) }),
      HomeSearchEntry("我的账号", "登录、查看额度与同步状态", AgentGlyph.AccountWallet, "账号 登录 额度", { onOpenAction(cb::onOpenAccount) }),
      HomeSearchEntry("独立设置页", "模型配置、主题配色与保活设置", AgentGlyph.ColorPalette, "设置 主题 颜色 模型", { onOpenAction(cb::onOpenStandaloneSettings) })
    )
  }
  val q = query.trim()
  val matched = remember(q, allEntries) {
    if (q.isEmpty()) allEntries
    else allEntries.filter {
      it.title.contains(q, ignoreCase = true) ||
        it.summary.contains(q, ignoreCase = true) ||
        it.keywords.contains(q, ignoreCase = true)
    }
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .graphicsLayer { this.alpha = alpha }
      .background(bgColor)
      .couiVerticalScroll(scrollState)
      .padding(innerPadding)
      .padding(bottom = 24.dp)
  ) {
    if (q.isNotEmpty()) {
      CouiGroup(title = "直接下达任务") {
        CouiItem(
          icon = { AgentGlyphIcon(AgentGlyph.MemorySpark, dark) },
          title = { CouiText(text = "立即执行：「$q」", kind = CouiTextKind.ItemTitle, color = scheme.accentOnSurface) },
          summary = { CouiText(text = "按回车或点此交给助手执行", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
          trailing = { CouiChevron() },
          onClick = { onRunDirectTask(q) }
        )
      }
    }
    CouiGroup(title = if (q.isEmpty()) "常用指令与功能" else "匹配结果") {
      if (matched.isEmpty()) {
        CouiItem(
          title = {
            CouiText(
              text = "没有匹配的快捷项，可直接点上方「立即执行」让助手完成。",
              kind = CouiTextKind.ItemSummary,
              color = scheme.onSurfaceVariant
            )
          }
        )
      } else {
        matched.forEachIndexed { idx, entry ->
          CouiItem(
            icon = { AgentGlyphIcon(entry.glyph, dark) },
            title = { CouiText(text = entry.title, kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
            summary = { CouiText(text = entry.summary, kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
            trailing = { CouiChevron() },
            onClick = entry.onClick
          )
          if (idx < matched.lastIndex) CouiDivider(startIndent = 56.dp)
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
 * Clean ColorOS 17 / COUI-Demo Home tab tailored for crystal-clear elder usability:
 * - Action-required (a11y off) or live running stop control rises immediately to the top.
 * - Plain, warm Chinese copy (zero technical jargon); clear voice/run/clear affordances.
 * - Pure `Group` + `Item` + `Divider(startIndent = 56.dp)` + trailing `ItemValue` grammar.
 */
@Composable
private fun HomeTabContent(
  state: AgentMainUiState,
  cb: AgentMainCallbacks,
  dark: Boolean,
  onScrollToTop: () -> Unit
) {
  val scheme = CouiTheme.colorScheme

  // 0a. If a task is actively running, keep a vivid one-tap Stop card right at the top
  if (state.taskRunning) {
    CouiGroup {
      CouiItem(
        icon = { AgentGlyphIcon(AgentGlyph.KeepAliveShield, dark) },
        title = {
          CouiText(
            text = "正在帮您操作手机（第 ${state.taskStep} 步）",
            kind = CouiTextKind.ItemTitle,
            color = agentOkText(dark)
          )
        },
        summary = {
          CouiText(
            text = "屏幕边上亮起光圈就是我在点；想停下就点下面红色按钮",
            kind = CouiTextKind.ItemSummary,
            color = scheme.onSurfaceVariant
          )
        }
      )
      CouiDivider()
      Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        CouiButton(
          modifier = Modifier.fillMaxWidth(),
          style = CouiButtonStyle.Primary,
          colors = agentDangerButtonColors(dark),
          dark = dark,
          onClick = cb::onRunOrStop
        ) {
          CouiText(text = "立即停止", kind = CouiTextKind.Button)
        }
      }
    }
  }

  // 0b. If accessibility is off, place the one-step fix card at the very top so elders never get stuck
  if (!state.a11yReady) {
    CouiGroup {
      CouiItem(
        icon = { AgentGlyphIcon(AgentGlyph.KeepAliveShield, dark) },
        title = { CouiText(text = "第一步：先打开无障碍开关", kind = CouiTextKind.ItemTitle, color = agentErrText(dark)) },
        summary = { CouiText(text = "打开后，助手才能看懂屏幕并帮您点手机", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) }
      )
      CouiDivider()
      Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        CouiButton(
          modifier = Modifier.fillMaxWidth(),
          style = CouiButtonStyle.Primary,
          dark = dark,
          onClick = cb::onOpenA11y
        ) {
          CouiText(text = "去打开开关", kind = CouiTextKind.Button)
        }
      }
    }
  }

  // 1. Primary task input card (clear speech + text + instant visible feedback)
  CouiGroup {
    if (state.micState == AGENT_MIC_REC || state.micState == AGENT_MIC_BUSY) {
      val rec = state.micState == AGENT_MIC_REC
      Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
        AgentStatusPill(
          text = if (rec) "我在听您说话…说完请点下方红色「说完了」" else "正在听懂您刚才说的话，请稍等…",
          bg = if (rec) agentErrBg(dark) else agentOkBg(dark),
          fg = if (rec) agentErrText(dark) else agentOkText(dark)
        )
      }
    }
    CouiTextField(
      value = state.taskText,
      onValueChange = { state.taskText = it },
      placeholder = "点这里打字，或点下方「我要说话」告诉我要做什么",
      minLines = 2,
      maxLines = 4,
      dark = dark
    )
    if (state.taskText.isNotEmpty()) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.End
      ) {
        CouiText(
          text = "清空文字",
          kind = CouiTextKind.ItemSummary,
          color = scheme.accentOnSurface,
          modifier = Modifier
            .clickable { state.taskText = "" }
            .padding(horizontal = 6.dp, vertical = 4.dp)
        )
      }
    }
    if (state.lastMsg.isNotEmpty()) {
      Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) {
        AgentStatusPill(
          text = state.lastMsg,
          bg = if (dark) Color(0xFF1A2A3D) else Color(0xFFEBF3FF),
          fg = scheme.onSurface
        )
      }
    }
    CouiDivider()
    Row(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
      horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      val micLabel = when (state.micState) {
        AGENT_MIC_REC -> "说完了"
        AGENT_MIC_BUSY -> "听懂中…"
        else -> "我要说话"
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
        CouiText(text = if (state.taskRunning) "立即停止" else "开始帮忙", kind = CouiTextKind.Button)
      }
    }
  }

  // 2. Quick commands — tapping fills input AND scrolls smoothly to top so elders immediately see "开始帮忙"
  CouiGroup(title = "试试点一句") {
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.VolumeWave, dark) },
      title = { CouiText(text = "调大声音", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = "点一下填好「把声音调大一点」", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = { CouiChevron() },
      onClick = {
        cb.onExampleSelected("把声音调大一点")
        onScrollToTop()
      }
    )
    CouiDivider(startIndent = 56.dp)
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.DisplaySun, dark) },
      title = { CouiText(text = "调亮屏幕", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = "点一下填好「把屏幕调亮一点」", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = { CouiChevron() },
      onClick = {
        cb.onExampleSelected("把屏幕调亮一点")
        onScrollToTop()
      }
    )
    CouiDivider(startIndent = 56.dp)
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.ChatBubble, dark) },
      title = { CouiText(text = "打开微信", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = "帮我直接打开微信", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = { CouiChevron() },
      onClick = {
        cb.onExampleSelected("打开微信")
        onScrollToTop()
      }
    )
    CouiDivider(startIndent = 56.dp)
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.MemorySpark, dark) },
      title = { CouiText(text = "帮我记一下", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = "记住住址、习惯等常用信息，下次不用重复说", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = { CouiChevron() },
      onClick = {
        cb.onExampleSelected("记一下：")
        onScrollToTop()
      }
    )
  }

  // 3. Plain-Chinese live status & account (zero technical jargon on Home)
  CouiGroup(title = "助手状态") {
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.KeepAliveShield, dark) },
      title = {
        CouiText(
          text = if (state.taskRunning) "正在帮您操作" else "操作准备状态",
          kind = CouiTextKind.ItemTitle,
          color = scheme.onSurface
        )
      },
      summary = {
        CouiText(
          text = when {
            state.taskRunning -> "正在执行第 ${state.taskStep} 步，随时可点红色按钮停止"
            state.a11yReady -> "已准备好，可以直接帮您操作手机"
            else -> "还没打开无障碍开关，点这里去开启"
          },
          kind = CouiTextKind.ItemSummary,
          color = scheme.onSurfaceVariant
        )
      },
      trailing = {
        Row(verticalAlignment = Alignment.CenterVertically) {
          CouiText(
            text = when {
              state.taskRunning -> "运行中"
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

  // 4. Reassuring safety promise
  CouiGroup(title = "安全放心用") {
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.AuthLock, dark) },
      title = { CouiText(text = "付钱与验证码会自动停下", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = "遇到付款、密码或短信验证码一定交还给您亲自确认", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) }
    )
    CouiDivider(startIndent = 56.dp)
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.HistoryClock, dark) },
      title = { CouiText(text = "每一步都能回查和清除", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = "做过的事和记住的信息都在「功能」页里，随时可删", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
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

  CouiGroup(title = "记录与管理") {
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.HistoryClock, dark) },
      title = { CouiText(text = "做过的事", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = {
        CouiText(
          text = if (state.historyCount > 0) "已记录 ${state.historyCount} 次任务，点此查看或清空" else "查看以前帮您做过的事",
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
          text = if (state.authCount > 0) "已允许 ${state.authCount} 个软件，点此随时收回" else "管理允许助手操作的软件",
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
      summary = { CouiText(text = "设置哪些软件不让自动点击", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = { CouiChevron() },
      onClick = cb::onOpenEco
    )
    CouiDivider(startIndent = 56.dp)
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.MemorySpark, dark) },
      title = { CouiText(text = "记住的事", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = {
        CouiText(
          text = if (state.memoryCount > 0) "已记住 ${state.memoryCount} 条信息，点此查看或删除" else "查看和删除记住的习惯与信息",
          kind = CouiTextKind.ItemSummary,
          color = scheme.onSurfaceVariant
        )
      },
      trailing = { CouiChevron() },
      onClick = cb::onOpenMemory
    )
  }

  CouiGroup(title = "账号与额度") {
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.AccountWallet, dark) },
      title = { CouiText(text = state.accountTitle, kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = state.accountSummary, kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = { CouiChevron() },
      onClick = cb::onOpenAccount
    )
    CouiDivider(startIndent = 56.dp)
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.TokenBars, dark) },
      title = { CouiText(text = "额度充值", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = "前往官方充值或填写自己的密钥", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = { CouiChevron() },
      onClick = cb::onOpenPurchase
    )
    CouiDivider(startIndent = 56.dp)
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.ColorPalette, dark) },
      title = { CouiText(text = "完整设置", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = "查看外观主题、账号额度与防掉线完整选项", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
      trailing = { CouiChevron() },
      onClick = cb::onOpenStandaloneSettings
    )
  }

  CouiGroup(title = "检查与帮助") {
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.KeepAliveShield, dark) },
      title = { CouiText(text = "无障碍服务", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = {
        CouiText(
          text = if (state.a11yReady) "运行正常，助手可以帮您点手机" else "尚未开启，点此去系统设置打开",
          kind = CouiTextKind.ItemSummary,
          color = scheme.onSurfaceVariant
        )
      },
      trailing = {
        Row(verticalAlignment = Alignment.CenterVertically) {
          CouiText(
            text = if (state.a11yReady) "已开启" else "去开启",
            kind = CouiTextKind.ItemValue,
            color = if (state.a11yReady) agentOkText(dark) else agentErrText(dark)
          )
          Spacer(Modifier.width(4.dp))
          CouiChevron()
        }
      },
      onClick = cb::onOpenA11y
    )
    CouiDivider(startIndent = 56.dp)
    CouiItem(
      icon = { AgentGlyphIcon(AgentGlyph.AdvancedCards, dark) },
      title = { CouiText(text = "使用与安全说明", kind = CouiTextKind.ItemTitle, color = scheme.onSurface) },
      summary = { CouiText(text = "了解助手如何操作手机、怎么随时接管与停止", kind = CouiTextKind.ItemSummary, color = scheme.onSurfaceVariant) },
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

    is MainDialogState.CredentialChooser -> {
      AgentCouiDialog(
        onDismissRequest = { state.dialog = MainDialogState.None },
        title = "选择使用方式",
        message = d.message,
        dark = dark,
        confirmAction = CouiDialogAction(
          text = "使用账号额度",
          style = CouiButtonStyle.Primary,
          onClick = {
            state.dialog = MainDialogState.None
            cb.onSelectCredentialChannel(false)
          }
        ),
        neutralAction = CouiDialogAction(
          text = "使用自己的配置",
          style = CouiButtonStyle.Secondary,
          onClick = {
            state.dialog = MainDialogState.None
            cb.onSelectCredentialChannel(true)
          }
        ),
        dismissAction = CouiDialogAction(
          text = "暂不切换",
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
