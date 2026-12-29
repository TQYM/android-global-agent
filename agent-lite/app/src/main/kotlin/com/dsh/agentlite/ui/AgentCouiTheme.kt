package com.dsh.agentlite.ui

import android.app.Activity
import android.content.res.Configuration
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dsh.agentlite.coui.CouiSpecs
import com.dsh.agentlite.coui.CouiThemeEngine
import com.itos.coui.button.CouiButtonColors
import com.itos.coui.button.CouiButtonDefaults
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiDialogDefaults
import com.itos.coui.dialog.CouiDialogPlacement
import com.itos.coui.dialog.Dialog as CouiDialog
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.icon.Icon as CouiIcon
import com.itos.coui.layout.Scaffold as CouiScaffold
import com.itos.coui.menu.ProvideCouiMenuBackdrop
import com.itos.coui.menu.rememberCouiWindowBackdrop
import com.itos.coui.search.CouiSearchBarState
import com.itos.coui.shape.CouiCapsuleShape
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.itos.coui.theme.CouiColorScheme
import com.itos.coui.theme.CouiPresets
import com.itos.coui.theme.CouiTheme
import com.itos.coui.theme.LocalCouiTextStyle
import com.itos.coui.topappbar.CollapsingTopAppBar as CouiCollapsingTopAppBar
import com.itos.coui.topappbar.CouiTopAppBarDefaults
import com.itos.coui.topappbar.CouiTopAppBarScrollBehavior
import com.itos.coui.topappbar.LargeTopAppBar as CouiLargeTopAppBar
import com.itos.coui.topappbar.TopAppBarButton as CouiTopAppBarButton

/**
 * Resolves dark mode & curated ColorOS 17 palette and wraps content in authentic
 * `com.itos.coui.theme.CouiTheme` + `ProvideCouiMenuBackdrop` so `Dialog` and `BottomSheet`
 * receive real Fast Kawase backdrop blur on API 33+.
 */
@Composable
internal fun AgentCouiTheme(
  themeMode: String,
  paletteId: String,
  content: @Composable (dark: Boolean, palette: CouiSpecs.PaletteSpec, scheme: CouiColorScheme) -> Unit
) {
  val ctx = LocalContext.current
  val dark = remember(themeMode, ctx.resources.configuration.uiMode) {
    when (CouiSpecs.normalizeThemeMode(themeMode)) {
      CouiSpecs.MODE_DARK -> true
      CouiSpecs.MODE_LIGHT -> false
      else -> (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    }
  }
  val palette = remember(paletteId) { CouiSpecs.resolvePalette(paletteId) }
  val scheme = remember(dark, palette) {
    val base = if (dark) CouiPresets.Dark else CouiPresets.Light
    val accent = Color(palette.primary(dark))
    val onSurfaceAccent = Color(palette.accentText(dark))
    base.copy(
      accent = accent,
      accentOnSurface = onSurfaceAccent,
      checkboxAccent = accent
    )
  }

  val view = LocalView.current
  SideEffect {
    val act = ctx as? Activity
    if (act != null) {
      val win = act.window
      if (win != null) {
        val ctrl = WindowCompat.getInsetsController(win, view)
        ctrl.isAppearanceLightStatusBars = !dark
        ctrl.isAppearanceLightNavigationBars = !dark
      }
      CouiThemeEngine.applySystemBars(act, dark)
    }
  }

  CouiTheme(darkTheme = dark, colorScheme = scheme) {
    content(dark, palette, scheme)
  }
}

/**
 * Authentic COUI-Demo page scaffold powered directly by `com.itos.coui`:
 * - Wraps content in `ProvideCouiMenuBackdrop(isolateContent = false)` for Kawase dialog blur.
 * - Uses `com.itos.coui.layout.Scaffold` (`ProvideCouiBackdrop` live background sampling).
 * - Uses `com.itos.coui.topappbar.LargeTopAppBar` with `exitUntilCollapsedScrollBehavior` +
 *   `behavior.state.contentPadding(innerPadding, density)` + `useCouiBlur = true`:
 *   scrolling up smoothly shrinks & translates the expanded `40.sp` title along COUI 17's
 *   curved arc into the pinned compact header (`18.sp` beside back orb, `24.sp` top-level),
 *   backed by real AGSL progressive Gaussian blur (`CouiGradientBlur`).
 * - [overlayDialogs] are composed outside the captured scaffold backdrop so Kawase dialogs
 *   never capture themselves.
 */
@Composable
internal fun AgentCouiPage(
  title: String,
  scrollState: ScrollState,
  dark: Boolean,
  scrollBehavior: CouiTopAppBarScrollBehavior? = null,
  onBack: (() -> Unit)? = null,
  hasActions: Boolean = false,
  actions: @Composable RowScope.() -> Unit = {},
  searchState: CouiSearchBarState? = null,
  searchBar: (@Composable () -> Unit)? = null,
  bottomBar: @Composable () -> Unit = {},
  overlayDialogs: @Composable () -> Unit = {},
  content: @Composable (PaddingValues) -> Unit
) {
  val scheme = CouiTheme.colorScheme
  val density = LocalDensity.current
  val behavior = scrollBehavior ?: CouiTopAppBarDefaults.exitUntilCollapsedScrollBehavior(scrollState)
  val expandedTitleStyle = remember(title) {
    if (title.length > 10) TextStyle(fontSize = 32.sp) else TextStyle.Default
  }

  ProvideCouiMenuBackdrop(isolateContent = false) { backdropModifier ->
    Box(Modifier.fillMaxSize().then(backdropModifier)) {
      CouiScaffold(
        modifier = Modifier
          .fillMaxSize()
          .background(scheme.background)
          .imePadding()
          .nestedScroll(behavior.nestedScrollConnection),
        containerColor = scheme.background,
        windowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
        topBar = {
          if (onBack == null && !hasActions) {
            if (searchBar != null && searchState != null) {
              // Home root page (identical to COUI-Demo Home & ColorOS 17 Settings Home):
              // CollapsingTopAppBar + SearchBar -> big 40sp title smoothly fades out and disappears
              // completely on scroll up, leaving only the pinned frosted SearchBar under status bar.
              CouiCollapsingTopAppBar(
                state = behavior.state,
                searchState = searchState,
                title = title,
                color = scheme.onSurface,
                backgroundColor = scheme.background,
                dark = dark,
                useCouiBlur = true,
                searchBar = searchBar
              )
            } else {
              // Root sibling tab without search bar (identical to COUI-Demo Effects/Settings tabs).
              CouiCollapsingTopAppBar(
                state = behavior.state,
                title = title,
                color = scheme.onSurface,
                backgroundColor = scheme.background,
                dark = dark,
                useCouiBlur = true
              )
            }
          } else {
            // Secondary page with back orb (identical to COUI-Demo's secondary pages):
            // LargeTopAppBar shrinks 40sp -> 18sp along COUI 17's curved arc beside the back orb.
            CouiLargeTopAppBar(
              title = {
                BasicText(
                  text = title,
                  style = LocalCouiTextStyle.current.copy(color = scheme.onSurface),
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis
                )
              },
              navigationIcon = {
                if (onBack != null) {
                  CouiOrbActionButton(
                    icon = AgentCouiVectors.BackArrow,
                    contentDescription = "返回",
                    dark = dark,
                    onClick = onBack
                  )
                }
              },
              actions = actions,
              scrollBehavior = behavior,
              dark = dark,
              colors = CouiTopAppBarDefaults.colors(
                backgroundColor = scheme.background,
                titleColor = scheme.onSurface,
                dark = dark
              ),
              expandedTitleStyle = expandedTitleStyle,
              useCouiBlur = true
            )
          }
        },
        bottomBar = bottomBar
      ) { innerPadding ->
        val barPadding = remember(behavior.state, innerPadding, density) {
          behavior.state.contentPadding(innerPadding, density)
        }
        Box(Modifier.fillMaxSize().consumeWindowInsets(innerPadding)) {
          content(barPadding)
        }
      }
    }
    overlayDialogs()
  }
}

/**
 * Floating circular COUI TopAppBar button (`TopAppBarButton` on API 34+, clean circle fallback API 31-33).
 */
@Composable
internal fun CouiOrbActionButton(
  icon: ImageVector,
  contentDescription: String,
  dark: Boolean,
  onClick: () -> Unit
) {
  if (Build.VERSION.SDK_INT >= 34) {
    CouiTopAppBarButton(onClick = onClick) {
      CouiIcon(
        imageVector = icon,
        contentDescription = contentDescription,
        modifier = Modifier.size(20.dp),
        tint = CouiTheme.colorScheme.onSurface
      )
    }
  } else {
    val src = remember { MutableInteractionSource() }
    Box(
      modifier = Modifier
        .size(40.dp)
        .clip(CouiCapsuleShape)
        .background(if (dark) Color(0xFF262628) else Color.White)
        .couiButtonFeedback(dark, src, enabled = true)
        .clickable(src, null, role = Role.Button, onClick = onClick),
      contentAlignment = Alignment.Center
    ) {
      CouiIcon(
        imageVector = icon,
        contentDescription = contentDescription,
        modifier = Modifier.size(20.dp),
        tint = CouiTheme.colorScheme.onSurface
      )
    }
  }
}

@Composable
internal fun CouiChevron() {
  CouiIcon(
    imageVector = AgentCouiVectors.ChevronRight,
    contentDescription = null,
    modifier = Modifier.size(18.dp),
    tint = if (CouiTheme.isDark) Color(0x4DFFFFFF) else Color(0x42000000)
  )
}

/** Authentic COUI bottom 45dp squircle Dialog with Fast Kawase frosted glass on API 33+. */
@Composable
internal fun AgentCouiDialog(
  onDismissRequest: () -> Unit,
  confirmAction: CouiDialogAction,
  dark: Boolean,
  title: String? = null,
  message: String? = null,
  dismissAction: CouiDialogAction? = null,
  neutralAction: CouiDialogAction? = null,
  content: @Composable ColumnScope.() -> Unit = {}
) {
  val windowBackdrop = rememberCouiWindowBackdrop()
  val material = remember(dark, windowBackdrop) {
    if (CouiDialogDefaults.isMaterialSupported() && windowBackdrop != null) {
      CouiDialogDefaults.material(dark)
    } else null
  }
  CouiDialog(
    onDismissRequest = onDismissRequest,
    confirmAction = confirmAction,
    dismissAction = dismissAction,
    neutralAction = neutralAction,
    title = title,
    message = message,
    dark = dark,
    placement = CouiDialogPlacement.Bottom,
    material = material,
    content = content
  )
}

internal fun agentDangerButtonColors(dark: Boolean): CouiButtonColors =
  CouiButtonDefaults.primaryColors(Color(if (dark) 0xFFEB493D else 0xFFEB3B2F))

internal fun agentOkBg(dark: Boolean) = Color(if (dark) CouiSpecs.DARK_OK_BG else CouiSpecs.LIGHT_OK_BG)
internal fun agentOkText(dark: Boolean) = Color(if (dark) CouiSpecs.DARK_OK_TEXT else CouiSpecs.LIGHT_OK_TEXT)
internal fun agentWarnBg(dark: Boolean) = Color(if (dark) CouiSpecs.DARK_WARN_BG else CouiSpecs.LIGHT_WARN_BG)
internal fun agentWarnText(dark: Boolean) = Color(if (dark) CouiSpecs.DARK_WARN_TEXT else CouiSpecs.LIGHT_WARN_TEXT)
internal fun agentErrBg(dark: Boolean) = Color(if (dark) CouiSpecs.DARK_ERR_BG else CouiSpecs.LIGHT_ERR_BG)
internal fun agentErrText(dark: Boolean) = Color(if (dark) CouiSpecs.DARK_ERR_TEXT else CouiSpecs.LIGHT_ERR_TEXT)

/** Soft squircle status pill inside a COUI card. */
@Composable
internal fun AgentStatusPill(
  text: String,
  bg: Color,
  fg: Color,
  modifier: Modifier = Modifier,
  onClick: (() -> Unit)? = null
) {
  val shape = remember { CouiShape(16.dp, 3f) }
  val dark = CouiTheme.isDark
  val clickMod = if (onClick != null) {
    val src = remember { MutableInteractionSource() }
    Modifier
      .couiButtonFeedback(dark, src, enabled = true)
      .clickable(src, null, role = Role.Button, onClick = onClick)
  } else Modifier
  Row(
    modifier = modifier
      .fillMaxWidth()
      .clip(shape)
      .background(bg)
      .then(clickMod)
      .padding(horizontal = 14.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp)
  ) {
    CouiText(
      text = text,
      kind = CouiTextKind.ItemSummary,
      color = fg,
      modifier = Modifier.weight(1f)
    )
    if (onClick != null) {
      CouiIcon(
        imageVector = AgentCouiVectors.ChevronRight,
        contentDescription = null,
        modifier = Modifier.size(16.dp),
        tint = fg
      )
    }
  }
}

/**
 * ColorOS 17「个性化 → 颜色」4×2 four-dot overlapping squircle palette picker.
 */
@Composable
internal fun AgentPaletteGrid(
  selectedId: String,
  dark: Boolean,
  onSelect: (CouiSpecs.PaletteSpec) -> Unit,
  modifier: Modifier = Modifier
) {
  val all = CouiSpecs.CURATED_PALETTES
  val tileShape = remember { CouiShape(16.dp, 3f) }
  val tileBg = if (dark) Color(0xFF262628) else Color(0xFFF5F6F7)
  val textCol = CouiTheme.colorScheme.onSurface

  Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    for (rowStart in all.indices step 4) {
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (col in 0 until 4) {
          val idx = rowStart + col
          if (idx < all.size) {
            val spec = all[idx]
            val selected = spec.id == selectedId
            val primary = Color(spec.primary(dark))
            val accentSoft = Color(spec.primarySoft(dark))
            val src = remember(spec.id) { MutableInteractionSource() }
            Column(
              modifier = Modifier
                .weight(1f)
                .clip(tileShape)
                .background(if (selected) accentSoft else tileBg)
                .then(
                  if (selected) Modifier.border(1.5.dp, primary, tileShape)
                  else Modifier
                )
                .couiButtonFeedback(dark, src, enabled = true)
                .clickable(src, null, role = Role.RadioButton) { onSelect(spec) }
                .padding(horizontal = 6.dp, vertical = 10.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.Center
            ) {
              Canvas(Modifier.size(30.dp)) {
                val r = size.minDimension * 0.25f
                val cx = size.width / 2f
                val cy = size.height / 2f
                val off = size.minDimension * 0.16f
                val sw = spec.previewDots
                drawCircle(Color(sw[0]), r, Offset(cx - off, cy - off))
                drawCircle(Color(sw[1]), r, Offset(cx + off, cy - off))
                drawCircle(Color(sw[2]), r, Offset(cx - off, cy + off))
                drawCircle(Color(sw[3]), r, Offset(cx + off, cy + off))
              }
              Spacer(Modifier.height(6.dp))
              BasicText(
                text = spec.labelZh,
                style = TextStyle(
                  fontSize = 12.sp,
                  fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                  color = if (selected) Color(spec.accentText(dark)) else textCol
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
            }
          } else {
            Spacer(Modifier.weight(1f))
          }
        }
      }
    }
  }
}
