package io.github.youndie.kachok.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import io.github.youndie.kachok.ui.main.SCRIM
import io.github.youndie.kachok.ui.remove.RevokeDeviceDialog
import io.github.youndie.kachok.ui.session.Preferences
import io.github.youndie.kachok.ui.session.modulesOf
import io.github.youndie.kachok.ui.session.remoteSectionOf
import io.github.youndie.kachok.ui.session.settingsOf
import io.github.youndie.kachok.ui.theme.KachokKit
import io.github.youndie.kachok.ui.theme.KachokTheme
import io.github.youndie.kachok.ui.theme.material.MaterialKit
import io.github.youndie.kachok.ui.theme.oldge.OldgeKit
import io.github.youndie.oldge.theme.OldgeSkin
import io.github.youndie.viddik.annotations.ViddikScreenshot

/**
 * The section REMOTE CONTROL, one picture for each state of `screen-remote-settings`, with its sample
 * data and nothing of the settings around it but the footnote, as the canvas has it.
 */
@ViddikScreenshot(name = "Off", group = "RemoteSettings", width = 744, height = 912)
@Composable
internal fun RemoteSettingsOff(): Unit = Sheet(RemoteSample.off)

@ViddikScreenshot(name = "Pairing", group = "RemoteSettings", width = 744, height = 912)
@Composable
internal fun RemoteSettingsPairing(): Unit = Sheet(RemoteSample.pairing)

@ViddikScreenshot(name = "Devices", group = "RemoteSettings", width = 744, height = 912)
@Composable
internal fun RemoteSettingsDevices(): Unit = Sheet(RemoteSample.devices)

@ViddikScreenshot(name = "RevokeDialog", group = "RemoteSettings", width = 744, height = 912)
@Composable
internal fun RemoteSettingsRevokeDialog(): Unit = Sheet(RemoteSample.revoking)

@ViddikScreenshot(name = "BindFailed", group = "RemoteSettings", width = 744, height = 912)
@Composable
internal fun RemoteSettingsBindFailed(): Unit = Sheet(RemoteSample.bindFailed)

/** With both switches on, which no artboard has (B-254). */
@ViddikScreenshot(name = "PairingBrowser", group = "RemoteSettings", width = 744, height = 912)
@Composable
internal fun RemoteSettingsPairingBrowser(): Unit = Sheet(RemoteSample.pairingBrowser)

@ViddikScreenshot(name = "PairingBrowser-oldge", group = "RemoteSettings", width = 744, height = 912)
@Composable
internal fun RemoteSettingsPairingBrowserOldge(): Unit = Sheet(RemoteSample.pairingBrowser, OldgeKit.Default)

/** Built by somebody without the page: the row says so and cannot be pressed. */
@ViddikScreenshot(name = "NoPage", group = "RemoteSettings", width = 744, height = 912)
@Composable
internal fun RemoteSettingsNoPage(): Unit = Sheet(RemoteSample.noPage)

/** What the canvas describes and does not draw: several addresses, phones there already, a record that stayed. */
@ViddikScreenshot(name = "PairingAnother", group = "RemoteSettings", width = 744, height = 912)
@Composable
internal fun RemoteSettingsPairingAnother(): Unit = Sheet(RemoteSample.pairingAnother)

@ViddikScreenshot(name = "NoNetwork", group = "RemoteSettings", width = 744, height = 912)
@Composable
internal fun RemoteSettingsNoNetwork(): Unit = Sheet(RemoteSample.noNetwork)

/** Which the canvas does not have: a phone that was lost is thrown out from here (B-227). */
@ViddikScreenshot(name = "OffWithPhones", group = "RemoteSettings", width = 744, height = 912)
@Composable
internal fun RemoteSettingsOffWithPhones(): Unit = Sheet(RemoteSample.offWithPhones)

@ViddikScreenshot(name = "OffWithPhones-oldge", group = "RemoteSettings", width = 744, height = 912)
@Composable
internal fun RemoteSettingsOffWithPhonesOldge(): Unit = Sheet(RemoteSample.offWithPhones, OldgeKit.Default)

@ViddikScreenshot(name = "Off-oldge", group = "RemoteSettings", width = 744, height = 912)
@Composable
internal fun RemoteSettingsOffOldge(): Unit = Sheet(RemoteSample.off, OldgeKit.Default)

@ViddikScreenshot(name = "Pairing-oldge", group = "RemoteSettings", width = 744, height = 912)
@Composable
internal fun RemoteSettingsPairingOldge(): Unit = Sheet(RemoteSample.pairing, OldgeKit.Default)

/** The light skin, where the window's ground is the code's paper. */
@ViddikScreenshot(name = "Pairing-crystal", group = "RemoteSettings", width = 744, height = 912)
@Composable
internal fun RemoteSettingsPairingCrystal(): Unit = Sheet(RemoteSample.pairing, OldgeKit.of(OldgeSkin.Crystal))

@ViddikScreenshot(name = "Devices-oldge", group = "RemoteSettings", width = 744, height = 912)
@Composable
internal fun RemoteSettingsDevicesOldge(): Unit = Sheet(RemoteSample.devices, OldgeKit.Default)

@ViddikScreenshot(name = "RevokeDialog-oldge", group = "RemoteSettings", width = 744, height = 912)
@Composable
internal fun RemoteSettingsRevokeDialogOldge(): Unit = Sheet(RemoteSample.revoking, OldgeKit.Default)

@ViddikScreenshot(name = "BindFailed-oldge", group = "RemoteSettings", width = 744, height = 912)
@Composable
internal fun RemoteSettingsBindFailedOldge(): Unit = Sheet(RemoteSample.bindFailed, OldgeKit.Default)

/** The document's §4. */
internal object RemoteSample {
    const val LINK = "kachok://pair?host=192.168.0.20&port=6890&code=K7Q2M4XD"

    const val PAGE = "http://192.168.0.20:6890/#code=K7Q2M4XD"

    private val pixel =
        RemoteDeviceRow("1", "Pixel 8", paired = "2026-12-20", lastConnected = "2026-12-23 09:14", isConnected = true)
    private val iPhone = RemoteDeviceRow("2", "iPhone 15", paired = "2026-12-22", lastConnected = "2026-12-22 21:40")
    private val address = listOf("192.168.0.20:6890")
    private val code = RemoteCode("K7Q2-M4XD", "1 min 40 s left", modulesOf(LINK))

    /** Null for a switch that is off and nobody paired. */
    val off: RemoteSettings? = null
    val offWithPhones =
        RemoteSettings(
            RemoteBody.Off(
                listOf(
                    RemoteDeviceRow("1", "Pixel 8", paired = "2026-12-20", lastConnected = "2026-12-23 09:14"),
                    iPhone,
                ),
            ),
        )
    val pairing = RemoteSettings(RemoteBody.Pairing(address, code, emptyList()))
    val noPage = RemoteSettings(pairing.body, hasPage = false)
    val pairingBrowser =
        RemoteSettings(
            RemoteBody.Pairing(address, RemoteCode("K7Q2-M4XD", "1 min 40 s left", modulesOf(PAGE), PAGE), emptyList()),
            hasPage = true,
        )
    val devices = RemoteSettings(RemoteBody.Devices(address, listOf(pixel, iPhone)))
    val revoking = RemoteSettings(devices.body, revoking = iPhone)
    val bindFailed = RemoteSettings(RemoteBody.BindFailed(6890, "Address already in use: bind"))
    val pairingAnother =
        RemoteSettings(
            RemoteBody.Pairing(
                listOf("192.168.0.20:6890", "10.8.0.2:6890", "172.17.0.1:6890"),
                RemoteCode("K7Q2-M4XD", "9 s left", modulesOf("$LINK&host=10.8.0.2&host=172.17.0.1")),
                listOf(
                    pixel,
                    RemoteDeviceRow(
                        "3",
                        "The phone of somebody who gave it a name as long as sixty-four letters",
                        paired = "2026-12-22",
                        lastConnected = "2026-12-22 21:40",
                        problem =
                            "Its record could not be deleted, so a restart will let it in again. " +
                                "Revoke it once more to try again.",
                    ),
                ),
            ),
        )
    val noNetwork = RemoteSettings(RemoteBody.Pairing(emptyList(), null, emptyList()))
}

@Composable
internal fun Sheet(
    remote: RemoteSettings?,
    kit: KachokKit = MaterialKit.Default,
) {
    val preferences =
        Preferences(
            directory = "~/Downloads",
            remoteControl = remote != null && remote.body !is RemoteBody.Off,
            remotePage = remote?.hasPage == true,
        )
    KachokTheme(kit) {
        Box(Modifier.fillMaxSize()) {
            SettingsScreen(
                SettingsState(
                    listOf(remoteSectionOf(preferences, remote ?: RemoteSettings())),
                    footnote = settingsOf(preferences).footnote,
                    footnotePlanned = false,
                ),
            )
            remote?.revoking?.let {
                Box(Modifier.fillMaxSize().background(SCRIM), contentAlignment = Alignment.Center) {
                    RevokeDeviceDialog(it)
                }
            }
        }
    }
}
