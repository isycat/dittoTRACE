package dittotrace.desktop

import com.isycat.editormodule.host.EditorProgram
import com.isycat.editormodule.host.ProgramAbout
import dittotrace.app.TraceModule
import dittotrace.app.TraceProgram
import toolkit.updates.UpdaterConfig

/** dittoTRACE as a program: the shared window with its own module. */
internal val trace: EditorProgram = EditorProgram(
    id = PRODUCT,
    name = "dittoTRACE",
    newMakesDocument = true,
    menuOrder = TraceProgram::menu,
    pages = TraceProgram::pages,
    barStart = { TraceProgram.KeepBars(it) },
    about = ProgramAbout(
        line = "",
        version = VERSION,
        mark = { TraceProgram.mark },
        wordmark = { TraceProgram.Name() },
        licences = { ThirdPartyLicences.all() },
    ),
    updates = UpdaterConfig("isycat/dittoTRACE", version = RELEASED_VERSION),
    actionBar = TraceProgram.actionBar,
    searchables = TraceProgram::searchables,
    searchFinds = "parts",
    noticeTop = TraceProgram::noticeTop,
    start = { TraceProgram.Start(it, trace) },
)

internal fun traceModules() = listOf(TraceModule()) + TraceProgram.extensions

/** Names the directory in the person's home where their choices are kept. */
internal const val PRODUCT = "dittotrace"
internal const val COMPANY = "isycat"
