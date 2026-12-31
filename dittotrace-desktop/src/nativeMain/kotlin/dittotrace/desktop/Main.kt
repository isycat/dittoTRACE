package dittotrace.desktop

import com.isycat.editormodule.frame.runEditor
import dittotrace.app.TraceProgram
import toolkit.files.Product
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi

/** Below so many bytes garbage is left alone: it would be collected all the time while a board is opened, which takes longer. */
private const val LITTLE = 150L shl 20

@OptIn(NativeRuntimeApi::class)
fun main(args: Array<String>) {
    GC.minHeapBytes = LITTLE
    Product.start(PRODUCT, COMPANY)
    runEditor(trace, args, traceModules(), icon = TraceProgram.icon, titleBarIcon = TraceProgram.mark)
}
