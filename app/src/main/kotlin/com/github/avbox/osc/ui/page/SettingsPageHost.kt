package com.github.avbox.osc.ui.page

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.github.avbox.osc.update.AppUpdater
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.avbox.osc.R
import com.github.avbox.osc.ui.ConfigManageActivity
import com.github.avbox.osc.ui.PageRoute
import com.github.avbox.osc.ui.platform.DohOptions
import com.github.avbox.osc.ui.platform.PlatformNavigator
import com.github.avbox.osc.ui.platform.PlatformToast
import com.github.avbox.osc.ui.settings.SettingsLinks
import com.github.avbox.osc.util.DefaultConfig
import com.github.avbox.osc.util.HistoryHelper
import com.github.avbox.osc.util.SpiderStorageNotice
import com.github.avbox.shared.ui.resources.Res
import com.github.avbox.shared.ui.resources.common_off
import com.github.avbox.shared.ui.resources.settings_history_limit_value
import com.github.avbox.shared.ui.resources.update_available
import com.github.avbox.shared.ui.resources.update_check_failed
import com.github.avbox.shared.ui.resources.update_checking
import com.github.avbox.shared.ui.resources.update_dialog_title
import com.github.avbox.shared.ui.resources.update_download
import com.github.avbox.shared.ui.resources.update_download_failed
import com.github.avbox.shared.ui.resources.update_downloaded
import com.github.avbox.shared.ui.resources.update_install
import com.github.avbox.shared.ui.resources.update_install_permission
import com.github.avbox.shared.ui.resources.update_later
import com.github.avbox.shared.ui.resources.update_no_updates
import com.github.avbox.shared.ui.resources.update_ok
import com.github.avbox.shared.ui.resources.update_release_notes
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.launch

@Composable
fun SettingsPageHost(contentPadding: PaddingValues = PaddingValues(0.dp)) {
    val vm: SettingsViewModel = viewModel()
    val state by vm.state
    val searchSettings by vm.searchSettings.collectAsStateWithLifecycle()
    val ui by vm.uiSettings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val versionName = remember { DefaultConfig.appVersionName(context) ?: "" }
    val scope = rememberCoroutineScope()
    var showUpdateDialog by remember { mutableStateOf(false) }
    var updateBusy by remember { mutableStateOf(false) }
    var updateDownloaded by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<AppUpdater.UpdateInfo?>(null) }
    var updateMessage by remember { mutableStateOf("") }

    val updateCheckingText = stringResource(Res.string.update_checking)
    val updateNoUpdatesText = stringResource(Res.string.update_no_updates)
    val updateCheckFailedTemplate = stringResource(Res.string.update_check_failed)
    val updateDownloadFailedTemplate = stringResource(Res.string.update_download_failed)
    val updateDownloadedText = stringResource(Res.string.update_downloaded)
    val updateInstallPermissionText = stringResource(Res.string.update_install_permission)
    val updateTitle = stringResource(Res.string.update_dialog_title)
    val updateDownloadText = stringResource(Res.string.update_download)
    val updateInstallText = stringResource(Res.string.update_install)
    val updateLaterText = stringResource(Res.string.update_later)
    val updateOkText = stringResource(Res.string.update_ok)

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        vm.refreshState()
        vm.refreshCacheSizeIfStale()
    }

    val offLabel = stringResource(Res.string.common_off)
    val dohOptions = remember(offLabel) {
        DohOptions.provider().mapIndexed { index, name -> if (index == 0) offLabel else name }
    }
    val noAppForLink = context.getString(R.string.toast_no_app_for_link)
    val historyLimitOptions = listOf(0, 1, 2).map {
        stringResource(Res.string.settings_history_limit_value, HistoryHelper.getHisNum(it))
    }
    val historyLimitLabel = stringResource(
        Res.string.settings_history_limit_value,
        HistoryHelper.getHisNum(searchSettings.historyNumIndex),
    )

    SettingsPage(
        ui = SettingsPageUi(
            versionName = versionName,
            appIcon = painterResource(R.drawable.ic_launcher_foreground),
            cacheSizeText = state.cacheSizeText,
            defaultLoadLive = ui.defaultLoadLive,
            historyLimitLabel = historyLimitLabel,
            historyLimitOptions = historyLimitOptions,
            historyNumIndex = searchSettings.historyNumIndex,
            dohOptions = dohOptions,
            dohIndex = ui.dohIndex,
        ),
        actions = SettingsPageActions(
            openConfigManage = { ConfigManageActivity.start(context) },
            openTheme = { PageRoute.THEME_SETTINGS.start(context) },
            openPlaySettings = { PageRoute.PLAY_SETTINGS.start(context) },
            openPreference = { PageRoute.PREFERENCE_SETTINGS.start(context) },
            openGithub = {
                SpiderStorageNotice.suppress()
                if (!PlatformNavigator.openUrl(SettingsLinks.GITHUB_REPO)) {
                    PlatformToast.show(noAppForLink)
                }
            },
            setDefaultLoadLive = vm.uiActions.setDefaultLoadLive,
            setHistoryLimit = vm::setHistoryNumIndex,
            setDohIndex = vm.uiActions.setDohIndex,
            clearCache = { onCleared -> vm.clearCache(onCleared) },
            checkUpdates = {
                if (!updateBusy) {
                    showUpdateDialog = true
                    updateBusy = true
                    updateDownloaded = false
                    updateInfo = null
                    updateMessage = updateCheckingText
                    scope.launch {
                        try {
                            updateInfo = AppUpdater.check(context)
                            updateMessage = if (updateInfo == null) updateNoUpdatesText else ""
                        } catch (error: Throwable) {
                            updateMessage = String.format(
                                updateCheckFailedTemplate,
                                error.message ?: error.javaClass.simpleName,
                            )
                        } finally {
                            updateBusy = false
                        }
                    }
                }
            },
        ),
        contentPadding = contentPadding,
    )

    if (showUpdateDialog) {
        val info = updateInfo
        AlertDialog(
            onDismissRequest = { if (!updateBusy) showUpdateDialog = false },
            title = { Text(updateTitle) },
            text = {
                Column {
                    if (updateMessage.isNotBlank()) Text(updateMessage)
                    if (info != null) {
                        Text(stringResource(Res.string.update_available, info.versionName))
                        if (info.notes.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(stringResource(Res.string.update_release_notes, info.notes))
                        }
                    }
                    if (updateBusy) {
                        Spacer(Modifier.height(12.dp))
                        CircularProgressIndicator()
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !updateBusy,
                    onClick = {
                        if (info == null) {
                            showUpdateDialog = false
                        } else if (!updateDownloaded) {
                            updateBusy = true
                            scope.launch {
                                try {
                                    AppUpdater.download(context, info)
                                    updateDownloaded = true
                                    updateMessage = updateDownloadedText
                                } catch (error: Throwable) {
                                    updateMessage = String.format(
                                        updateDownloadFailedTemplate,
                                        error.message ?: error.javaClass.simpleName,
                                    )
                                } finally {
                                    updateBusy = false
                                }
                            }
                        } else {
                            try {
                                if (AppUpdater.installDownloaded(context)) {
                                    showUpdateDialog = false
                                } else {
                                    updateMessage = updateInstallPermissionText
                                }
                            } catch (error: Throwable) {
                                updateMessage = error.message ?: error.javaClass.simpleName
                            }
                        }
                    },
                ) {
                    Text(if (info == null) updateOkText else if (updateDownloaded) updateInstallText else updateDownloadText)
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !updateBusy,
                    onClick = { showUpdateDialog = false },
                ) { Text(updateLaterText) }
            },
        )
    }
}
