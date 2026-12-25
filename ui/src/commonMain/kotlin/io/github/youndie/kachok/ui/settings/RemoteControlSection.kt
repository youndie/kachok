package io.github.youndie.kachok.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.LayoutBoundsHolder
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.youndie.kachok.ui.icons.Glyph
import io.github.youndie.kachok.ui.icons.Icons
import io.github.youndie.kachok.ui.theme.JetBrainsMono
import io.github.youndie.kachok.ui.theme.KachokTheme
import io.github.youndie.kachok.ui.theme.MonoSmall
import io.github.youndie.kachok.ui.theme.RowName
import io.github.youndie.kachok.ui.theme.Text
import kotlin.math.roundToInt

/** What REMOTE CONTROL has under its switch. */
internal class RemoteSettings(
    val body: RemoteBody = RemoteBody.Nothing,
    /** The device a person is being asked about. */
    val revoking: RemoteDeviceRow? = null,
    /** Whether this build has the page that a browser is given; null until somebody has looked. */
    val hasPage: Boolean? = null,
)

internal sealed interface RemoteBody {
    /** The switch alone: it is off and nobody is paired, or it was turned on a moment ago. */
    data object Nothing : RemoteBody

    /** The switch is off, and these would be let in if it were not. */
    class Off(
        val devices: List<RemoteDeviceRow>,
    ) : RemoteBody

    class BindFailed(
        val port: Int,
        /** The operating system's own words, never rewritten. */
        val why: String,
    ) : RemoteBody

    /** [addresses] with their port, the first to try at the top; none when this computer is on no network. */
    sealed interface Listening : RemoteBody {
        val addresses: List<String>
        val devices: List<RemoteDeviceRow>
    }

    class Pairing(
        override val addresses: List<String>,
        /** Null until the row has been seen: a code lives while somebody can see it. */
        val code: RemoteCode?,
        override val devices: List<RemoteDeviceRow>,
    ) : Listening

    class Devices(
        override val addresses: List<String>,
        override val devices: List<RemoteDeviceRow>,
    ) : Listening
}

internal class RemoteCode(
    /** `K7Q2-M4XD`. */
    val text: String,
    /** `1 min 40 s left`. */
    val left: String,
    val picture: QrModules,
    /** What the picture says when it is a page's address: a browser that opens it is let in. */
    val link: String? = null,
)

/** A QR code without the light border around it. */
internal class QrModules(
    val size: Int,
    val isDark: (column: Int, row: Int) -> Boolean,
)

internal class RemoteDeviceRow(
    val id: String,
    /** The phone's own text. */
    val name: String,
    val paired: String,
    val lastConnected: String,
    val isConnected: Boolean = false,
    /** Why the device is still here after it was revoked. */
    val problem: String? = null,
)

internal sealed interface RemoteAction {
    /** The code's place on the screen came into sight or left it. */
    class CodeSeen(
        val isSeen: Boolean,
    ) : RemoteAction

    data object NewCode : RemoteAction

    data object PairAnother : RemoteAction

    class CopyLink(
        val link: String,
    ) : RemoteAction

    /** In this computer's own browser. */
    class OpenLink(
        val link: String,
    ) : RemoteAction

    class AskToRevoke(
        val id: String,
    ) : RemoteAction

    data object KeepDevice : RemoteAction

    class Revoke(
        val id: String,
    ) : RemoteAction
}

/**
 * Everything under the switch
 * ([B-202](../../../../../../../../../../docs/backlog/B-202-the-window-s-section-remote-control.md)).
 */
@Composable
internal fun RemoteControlRows(
    state: RemoteSettings,
    /** What scrolls: a row out of its bounds is still inside the window's, and nobody can see it. */
    inSight: LayoutBoundsHolder,
    onAction: (RemoteAction) -> Unit,
) {
    when (val body = state.body) {
        RemoteBody.Nothing -> {}

        is RemoteBody.Off -> {
            PairedDevicesRow("They cannot connect while this is off.") {}
            body.devices.forEach { DeviceRow(it, onAction) }
        }

        is RemoteBody.BindFailed -> {
            BindFailedRow(body)
        }

        is RemoteBody.Pairing -> {
            AddressRow(body.addresses)
            if (body.addresses.isEmpty()) NoNetworkRow() else CodeRow(body.code, inSight, onAction)
            PairedDevicesRow("A phone appears here as soon as it is paired.") {
                if (body.devices.isEmpty()) Text("none yet", style = DEFAULT, color = KachokTheme.colors.textFaint)
            }
            body.devices.forEach { DeviceRow(it, onAction) }
        }

        is RemoteBody.Devices -> {
            AddressRow(body.addresses)
            PairedDevicesRow("Each phone has its own key, so revoking one leaves the others paired.") {
                KachokTheme.kit.SettingButton("Pair another device", "Pair another device") {
                    onAction(RemoteAction.PairAnother)
                }
            }
            body.devices.forEach { DeviceRow(it, onAction) }
        }
    }
}

@Composable
private fun RemoteRow(
    ground: Color = Color.Unspecified,
    alignment: Alignment.Vertical = Alignment.CenterVertically,
    content: @Composable RowScope.() -> Unit,
) {
    Column(Modifier.background(ground)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = alignment,
            content = content,
        )
        Box(Modifier.fillMaxWidth().height(HAIRLINE).background(KachokTheme.colors.rowHairline))
    }
}

@Composable
private fun RowScope.LabelAndNote(
    label: String,
    note: String,
) {
    Column(Modifier.weight(1f)) {
        Text(label, style = LABEL, color = KachokTheme.colors.text)
        Text(note, style = NOTE, color = KachokTheme.colors.textFaint, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun AddressRow(addresses: List<String>) {
    RemoteRow {
        LabelAndNote("Address", "The phone has to be on the same network as this computer.")
        Column(horizontalAlignment = Alignment.End) {
            addresses.forEach { Text(it, style = ADDRESS, color = KachokTheme.colors.text, maxLines = 1) }
            if (addresses.isEmpty()) Text("no network", style = DEFAULT, color = KachokTheme.colors.textFaint)
        }
    }
}

@Composable
private fun NoNetworkRow() {
    RemoteRow {
        LabelAndNote(
            "Pair a phone",
            "This computer is on no network a phone could reach it by, so there is no code to show. " +
                "Connect it to the phone's network, and the code appears here.",
        )
    }
}

@Composable
private fun PairedDevicesRow(
    note: String,
    trailing: @Composable () -> Unit,
) {
    RemoteRow {
        LabelAndNote("Paired devices", note)
        trailing()
    }
}

@Composable
private fun CodeRow(
    code: RemoteCode?,
    inSight: LayoutBoundsHolder,
    onAction: (RemoteAction) -> Unit,
) {
    val scheme = KachokTheme.colors
    Column(
        // Half of it, because the row is taller than a small window has room for.
        Modifier.onVisibilityChanged(minFractionVisible = 0.5f, viewportBounds = inSight) {
            onAction(RemoteAction.CodeSeen(it))
        },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 12.dp).height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column(Modifier.weight(1f).fillMaxHeight()) {
                val link = code?.link
                Text(
                    if (link == null) "Pair a phone" else "Pair a phone or a browser",
                    style = LABEL,
                    color = scheme.text,
                )
                Text(
                    if (link == null) {
                        "Scan this with kachok on the phone, or type the address and this code there."
                    } else {
                        "Scan this with the phone's camera to open the remote in its browser, or with kachok " +
                            "on the phone. In another browser, open the address and type this code."
                    },
                    style = NOTE,
                    color = scheme.textFaint,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Text(
                    code?.text.orEmpty(),
                    style = CODE,
                    color = scheme.text,
                    modifier = Modifier.padding(top = 20.dp),
                    maxLines = 1,
                )
                Text(
                    code?.left.orEmpty(),
                    style = MonoSmall,
                    color = scheme.textMuted,
                    modifier = Modifier.padding(top = 4.dp),
                    maxLines = 1,
                )
                Box(Modifier.padding(top = 14.dp)) {
                    KachokTheme.kit.SettingButton("Show a new code", "Show a new code") {
                        onAction(RemoteAction.NewCode)
                    }
                }
                link?.let {
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KachokTheme.kit.SettingButton("Copy the link", "Copy the link") {
                            onAction(RemoteAction.CopyLink(it))
                        }
                        KachokTheme.kit.SettingButton("Open it here", "Open the link in this computer's browser") {
                            onAction(RemoteAction.OpenLink(it))
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    "If the phone gets no answer, allow kachok through this computer's firewall.",
                    style = NOTE,
                    color = scheme.textFaint,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
            QrPicture(code?.picture)
        }
        Box(Modifier.fillMaxWidth().height(HAIRLINE).background(scheme.rowHairline))
    }
}

/**
 * Dark on light whatever the skin is, because a reader looks for that and an inverted code is one
 * many of them do not see: of the window's text and its ground, the lighter is the paper.
 */
@Composable
private fun QrPicture(picture: QrModules?) {
    val scheme = KachokTheme.colors
    val isTextLighter = scheme.text.luminance() > scheme.surface.luminance()
    val paper = if (isTextLighter) scheme.text else scheme.surface
    val ink = if (isTextLighter) scheme.surface else scheme.text
    Box(
        Modifier
            .size(QR)
            .background(paper, RoundedCornerShape(4.dp))
            .semantics {
                role = Role.Image
                contentDescription = "QR code that pairs a phone with this client"
            }.drawBehind { picture?.let { draw(it, ink) } },
    )
}

/** On whole pixels: a module's edge between two of them is a grey a reader has to guess about. */
private fun DrawScope.draw(
    picture: QrModules,
    ink: Color,
) {
    val module = size.width / (picture.size + QR_BORDER * 2)

    fun edge(at: Int) = ((at + QR_BORDER) * module).roundToInt().toFloat()
    for (row in 0 until picture.size) {
        var column = 0
        while (column < picture.size) {
            val start = column
            while (column < picture.size && picture.isDark(column, row)) column++
            if (column > start) {
                val corner = Offset(edge(start), edge(row))
                drawRect(ink, corner, Size(edge(column) - corner.x, edge(row + 1) - corner.y))
            }
            column++
        }
    }
}

@Composable
private fun DeviceRow(
    device: RemoteDeviceRow,
    onAction: (RemoteAction) -> Unit,
) {
    val scheme = KachokTheme.colors
    RemoteRow {
        Glyph(Icons.MOBILE, size = DEVICE_GLYPH, tint = scheme.textFaint)
        Column(Modifier.weight(1f)) {
            Text(device.name, style = RowName, color = scheme.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                buildAnnotatedString {
                    val date = SpanStyle(color = scheme.textMuted, fontFamily = JetBrainsMono)
                    append("Paired ")
                    withStyle(date) { append(device.paired) }
                    if (device.isConnected) {
                        append(", connected now")
                    } else {
                        append(", last connected ")
                        withStyle(date) { append(device.lastConnected) }
                    }
                },
                style = NOTE,
                color = scheme.textFaint,
                modifier = Modifier.padding(top = 3.dp),
            )
            device.problem?.let {
                Text(it, style = NOTE, color = scheme.error, modifier = Modifier.padding(top = 3.dp))
            }
        }
        KachokTheme.kit.SettingButton("Revoke", "Revoke ${device.name}") {
            onAction(RemoteAction.AskToRevoke(device.id))
        }
    }
}

@Composable
private fun BindFailedRow(failed: RemoteBody.BindFailed) {
    val scheme = KachokTheme.colors
    RemoteRow(ground = scheme.errorRowTint, alignment = Alignment.Top) {
        Glyph(Icons.ERROR, size = DEVICE_GLYPH, tint = scheme.error)
        Column(Modifier.weight(1f)) {
            Text(
                buildAnnotatedString {
                    append("Port ")
                    withStyle(ADDRESS.toSpanStyle()) { append("${failed.port}") }
                    append(" could not be opened")
                },
                style = LABEL,
                color = scheme.error,
            )
            Text(failed.why, style = MonoSmall, color = scheme.error, modifier = Modifier.padding(top = 5.dp))
            Text(
                "No phone can connect. Free the port, then turn the switch off and on to try again.",
                style = NOTE,
                color = scheme.textMuted,
                modifier = Modifier.padding(top = 7.dp),
            )
        }
    }
}

private val QR = 205.dp

/** The light modules around a code that a reader needs to find it by. */
private const val QR_BORDER = 4

private val CODE = MonoSmall.copy(fontSize = 28.sp, fontWeight = FontWeight.Medium)

private val ADDRESS = MonoSmall.copy(fontSize = 12.sp)

private val DEVICE_GLYPH = 17.sp
