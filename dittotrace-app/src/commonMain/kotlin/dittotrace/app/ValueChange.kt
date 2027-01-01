package dittotrace.app

/** A value that differs between two versions of a file, each as the person reads it; null on the side that doesn't have it. */
internal data class ValueChange(val name: String, val before: String?, val after: String?)
