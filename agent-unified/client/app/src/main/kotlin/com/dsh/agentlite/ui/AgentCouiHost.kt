package com.dsh.agentlite.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent

/**
 * Java-callable entry points that mount the authentic `com.itos.coui` Compose screens
 * onto phone Activities (leaving Wear/watch XML paths untouched).
 */
object AgentCouiHost {

  @JvmStatic
  fun mountMain(
    activity: ComponentActivity,
    state: AgentMainUiState,
    callbacks: AgentMainCallbacks,
    settingsCallbacks: AgentSettingsCallbacks
  ) {
    activity.setContent {
      AgentMainScreen(state = state, cb = callbacks, settingsCb = settingsCallbacks)
    }
  }

  @JvmStatic
  fun mountSettings(
    activity: ComponentActivity,
    state: AgentSettingsUiState,
    callbacks: AgentSettingsCallbacks,
    onBack: Runnable
  ) {
    activity.setContent {
      AgentSettingsScreen(state = state, cb = callbacks, onBack = { onBack.run() })
    }
  }

  @JvmStatic
  fun mountLogin(
    activity: ComponentActivity,
    state: AgentLoginUiState,
    callbacks: AgentLoginCallbacks
  ) {
    activity.setContent {
      AgentLoginScreen(state = state, cb = callbacks)
    }
  }

  @JvmStatic
  fun mountPurchase(
    activity: ComponentActivity,
    state: AgentPurchaseUiState,
    callbacks: AgentPurchaseCallbacks
  ) {
    activity.setContent {
      AgentPurchaseScreen(state = state, cb = callbacks)
    }
  }

  @JvmStatic
  fun mountAssist(
    activity: ComponentActivity,
    state: AgentAssistUiState,
    callbacks: AgentAssistCallbacks
  ) {
    activity.setContent {
      AgentAssistScreen(state = state, cb = callbacks)
    }
  }

  // ---- Java-friendly dialog helpers for MainActivity ----

  @JvmStatic
  fun showIntroDialog(state: AgentMainUiState) {
    state.dialog = MainDialogState.IntroNotice
  }

  @JvmStatic
  fun showCredentialDialog(state: AgentMainUiState, message: String, needsLogin: Boolean) {
    state.dialog = MainDialogState.CredentialCard(message, needsLogin)
  }

  @JvmStatic
  fun showCredentialChooserDialog(state: AgentMainUiState, message: String) {
    state.dialog = MainDialogState.CredentialChooser(message)
  }

  @JvmStatic
  fun showReloginDialog(state: AgentMainUiState) {
    state.dialog = MainDialogState.ReloginPrompt
  }

  @JvmStatic
  fun showAskDialog(state: AgentMainUiState, question: String) {
    state.dialog = MainDialogState.AskPrompt(question)
  }

  @JvmStatic
  fun showHistoryDialog(state: AgentMainUiState, lines: List<String>) {
    state.dialog = MainDialogState.HistoryList(lines)
  }

  @JvmStatic
  fun showAuthDialog(state: AgentMainUiState, scopes: List<String>, labels: List<String>) {
    state.dialog = MainDialogState.AuthList(scopes, labels)
  }

  @JvmStatic
  fun showEcoDialog(state: AgentMainUiState, names: List<String>, tiers: List<String>, alts: List<String?>) {
    state.dialog = MainDialogState.EcoList(names, tiers, alts)
  }

  @JvmStatic
  fun showMemoryDialog(
    state: AgentMainUiState,
    flowEnabled: Boolean,
    flowLabels: List<String>,
    factLabels: List<String>
  ) {
    state.dialog = MainDialogState.MemoryList(flowEnabled, flowLabels, factLabels)
  }
}
