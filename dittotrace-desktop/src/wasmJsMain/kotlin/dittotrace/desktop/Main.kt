package dittotrace.desktop

import com.isycat.editormodule.frame.runBrowserEditor
import dittotrace.app.TraceProgram
import dittotrace.app.isTraceWorker
import dittotrace.app.runTraceWorker

/** The page, or the worker that traces nets beside it. */
fun main() = if (isTraceWorker()) runTraceWorker() else runBrowserEditor(trace, traceModules(), titleBarIcon = TraceProgram.mark)
