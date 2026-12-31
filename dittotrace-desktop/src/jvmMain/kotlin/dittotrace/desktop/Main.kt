package dittotrace.desktop

import androidx.compose.runtime.CompositionLocalProvider
import com.isycat.editormodule.frame.runEditor
import dittotrace.app.TraceProgram
import toolkit.files.Product
import toolkit.ui.LocalAppIcon

fun main(args: Array<String>) {
    Product.start(PRODUCT, COMPANY)
    runEditor(trace, args, traceModules(), around = { CompositionLocalProvider(LocalAppIcon provides TraceProgram.mark) { it() } })
}
