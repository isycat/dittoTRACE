package dittotrace.suppliers

/** A call for the host to make with GET. */
data class SupplierCall(val address: String, val headers: Map<String, String>)
