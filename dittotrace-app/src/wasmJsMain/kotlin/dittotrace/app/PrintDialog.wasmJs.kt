@file:Suppress("UnusedParameter") // What JavaScript takes is not seen as used.

package dittotrace.app

import kotlinx.coroutines.CompletableDeferred
import org.khronos.webgl.Int8Array
import org.khronos.webgl.toInt8Array
import toolkit.files.FilePath
import kotlin.js.js

internal actual val openOutside: ((file: FilePath, onFailure: (String) -> Unit) -> Unit)? get() = null

internal actual val HANDED_ON: String get() = "Handed to the browser to print"

/** Shows the pages in a frame that is out of sight, which is the way to have a browser print them and not itself. */
private fun printInFrame(content: Int8Array, done: () -> Unit, fail: (String) -> Unit): Unit = js(
    """{
    const id = 'dittotrace-print';
    document.getElementById(id)?.remove();
    const address = URL.createObjectURL(new Blob([content], { type: 'application/pdf' }));
    const frame = document.createElement('iframe');
    frame.id = id;
    frame.style.cssText = 'position:fixed;width:1px;height:1px;right:0;bottom:0;border:0;opacity:0';
    frame.onload = () => {
        URL.revokeObjectURL(address);
        try { done(); frame.contentWindow.focus(); frame.contentWindow.print(); } catch (error) { fail(String(error)); }
    };
    frame.src = address;
    document.body.append(frame);
}""",
)

internal actual suspend fun printPdf(name: String, content: ByteArray, onFailure: (String) -> Unit) {
    val shown = CompletableDeferred<Unit>()
    printInFrame(content.toInt8Array(), { shown.complete(Unit) }, onFailure)
    shown.await()
}

/** A page writes no files for that. */
internal actual fun clearPrinted() = Unit
