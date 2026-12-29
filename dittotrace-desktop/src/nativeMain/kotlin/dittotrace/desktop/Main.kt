package dittotrace.desktop

import com.isycat.editormodule.frame.runEditor
import dittotrace.app.TraceProgram
import toolkit.files.Product

fun main(args: Array<String>) {
    Product.start(PRODUCT, COMPANY)
    runEditor(trace, args, traceModules(), icon = TraceProgram.mark)
}
