package dittotrace.desktop

import com.isycat.editormodule.frame.runEditor
import dittotrace.app.TraceProgram
import toolkit.files.Product
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi

/**
 * How much of the memory is in use at least, before garbage is collected. Usually it is half, so an auto trace of a large board would take
 * another gigabyte. This is no slower: most of what is in use then are large arrays, which are quick to go through.
 */
private const val LEAST_USE = 0.75

/** Below so many bytes garbage is left alone: it would be collected all the time while a board is opened, which takes longer. */
private const val LITTLE = 150L shl 20

@OptIn(NativeRuntimeApi::class)
fun main(args: Array<String>) {
    GC.targetHeapUtilization = LEAST_USE
    GC.minHeapBytes = LITTLE
    Product.start(PRODUCT, COMPANY)
    runEditor(trace, args, traceModules(), icon = TraceProgram.mark)
}
