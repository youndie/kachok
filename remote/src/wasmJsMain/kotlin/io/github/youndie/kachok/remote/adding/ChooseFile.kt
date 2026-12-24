@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package io.github.youndie.kachok.remote.adding

import io.github.youndie.kachok.wire.Request
import kotlin.io.encoding.Base64

/** The browser's own window for choosing a file. Closed without one, it says nothing. */
internal fun chooseFile(chosen: (TorrentFile) -> Unit): Unit =
    openFile(Request.AddTorrent.MAX_BYTES + 1) { name, size, base64 ->
        chosen(TorrentFile(name, base64?.let(Base64.Default::decode), size.toLong()))
    }

/** Every kind of file, as on the phone. No more of it than [most] bytes is read, in the one form that crosses to Kotlin whole. */
@JsFun(
    """(most, chosen) => {
        const input = document.createElement('input');
        input.type = 'file';
        input.style.display = 'none';
        input.onchange = () => {
            const file = input.files[0];
            input.remove();
            if (!file) return;
            const reader = new FileReader();
            reader.onload = () => {
                const comma = reader.result.indexOf(',');
                chosen(file.name, file.size, comma < 0 ? '' : reader.result.substring(comma + 1));
            };
            reader.onerror = () => chosen(file.name, file.size, null);
            reader.readAsDataURL(file.slice(0, most));
        };
        input.oncancel = () => input.remove();
        document.body.appendChild(input);
        input.click();
    }""",
)
private external fun openFile(
    most: Int,
    chosen: (name: String, size: Double, base64: String?) -> Unit,
)
