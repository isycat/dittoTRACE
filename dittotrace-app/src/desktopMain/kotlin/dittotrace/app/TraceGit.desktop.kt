package dittotrace.app

import com.isycat.ditto.github.GitBackend
import com.isycat.ditto.github.LocalGit

internal actual fun gitHere(): GitBackend? = LocalGit()
