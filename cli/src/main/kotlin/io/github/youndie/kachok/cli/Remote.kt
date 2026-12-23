package io.github.youndie.kachok.cli

import io.github.youndie.kachok.cli.serve.PairingPrint
import io.github.youndie.kachok.control.SingleInstance
import io.github.youndie.kachok.control.configDirectory
import io.github.youndie.kachok.control.remote.RemoteAccess
import io.github.youndie.kachok.control.remote.RemoteAnswer
import io.github.youndie.kachok.control.remote.RemoteDesk
import io.github.youndie.kachok.control.remote.RemoteQuestion
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * `kachok remote`: the phones the running client lets in, whoever that client is
 * ([B-218](../../../../../../../docs/backlog/B-218-kachok-remote-lists-revokes-and-shows-a-code.md)).
 *
 * A second process, because `serve` runs where nobody sits at its terminal. While a client runs it
 * changes nothing by itself: a record deleted from the disk would leave the phone connected.
 */
internal object Remote {
    const val EXIT_OK: Int = 0
    const val EXIT_FAILED: Int = 1

    fun run(
        question: RemoteQuestion,
        out: Appendable,
        err: Appendable,
        config: Path = configDirectory(),
        isTerminal: Boolean = System.console()?.isTerminal == true,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Int {
        val dates = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(zone)
        val answer = ask(config, question)
        when (answer) {
            is RemoteAnswer.Devices -> {
                list(answer.devices, dates, out)
            }

            is RemoteAnswer.Code -> {
                PairingPrint.into(out).append(PairingPrint.text(answer, inColour = isTerminal))
            }

            is RemoteAnswer.Revoked -> {
                out.appendLine("kachok: ${answer.device.name} is not let in any more")
            }

            is RemoteAnswer.Refused, null -> {
                // Who is paired is on the disk, and is worth knowing before anything is started.
                if (question is RemoteQuestion.Devices) list(onTheDisk(config), dates, out)
                err.appendLine("kachok: ${answer?.why ?: NOBODY}")
                return EXIT_FAILED
            }
        }
        return EXIT_OK
    }

    private fun ask(
        config: Path,
        question: RemoteQuestion,
    ): RemoteAnswer? {
        val answer = SingleInstance.askAboutRemotes(config, question)
        if (answer != null || question !is RemoteQuestion.Revoke) return answer
        // Nobody runs, so no phone is connected and its record is all there is of it.
        val here = RemoteDesk(RemoteAccess.devicesIn(config)).answer(question)
        // Whoever started meanwhile may have read the record before it was deleted.
        if (here is RemoteAnswer.Revoked) {
            val _ = SingleInstance.askAboutRemotes(config, RemoteQuestion.Revoke(here.device.id))
        }
        return here
    }

    private fun onTheDisk(config: Path) =
        RemoteAccess.devicesIn(config).devices.value.map {
            RemoteAnswer.Device(it.id, it.name, it.pairedAtMillis, it.lastConnectedAtMillis, isConnected = false)
        }

    private fun list(
        devices: List<RemoteAnswer.Device>,
        dates: DateTimeFormatter,
        out: Appendable,
    ) {
        if (devices.isEmpty()) out.appendLine("kachok: no device is paired with this computer")
        val shown = shortest(devices.map { it.id })
        devices.forEach { device ->
            val paired = dates.format(Instant.ofEpochMilli(device.pairedAtMillis))
            val seen = dates.format(Instant.ofEpochMilli(device.lastConnectedAtMillis))
            out.appendLine(
                "${device.id.take(shown)}  ${device.name}, paired $paired, " +
                    if (device.isConnected) "connected now" else "last connected $seen",
            )
        }
    }

    /** As much of an id as tells these apart, and never so little that the next phone breaks it. */
    private fun shortest(ids: List<String>): Int =
        (SHOWN..ids.maxOfOrNull { it.length }.let { it ?: SHOWN })
            .first { length -> ids.distinctBy { it.take(length) }.size == ids.size }

    private const val SHOWN = 8
    private const val NOBODY =
        "no kachok is running; start its window, or kachok serve --remote, and ask again"
}
