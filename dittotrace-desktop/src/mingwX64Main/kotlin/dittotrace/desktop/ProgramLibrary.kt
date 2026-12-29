@file:OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)

package dittotrace.desktop

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.get
import kotlinx.cinterop.toKString
import kotlin.experimental.ExperimentalNativeApi

/** Runs dittoTRACE for the launcher of the single file, which calls this by its name, with its [count] arguments in [given]. */
@CName("toolkit_program_main")
fun programMain(count: Int, given: CPointer<CPointerVar<ByteVar>>?): Int {
    main(Array(count) { given?.get(it)?.toKString().orEmpty() })
    return 0
}
