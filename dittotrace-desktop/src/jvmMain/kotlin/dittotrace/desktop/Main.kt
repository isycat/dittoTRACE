package dittotrace.desktop

import com.isycat.editormodule.frame.runEditor
import toolkit.files.Product

fun main(args: Array<String>) {
    Product.start(PRODUCT, COMPANY)
    runEditor(trace, args, traceModules())
}
