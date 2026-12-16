package co.nilin.opex.eventlog.ports.postgres.impl

/** An empty filter set means "no restriction", which the repository queries express as NULL. */
internal fun Collection<String>.toArrayOrNull(): Array<String>? = if (isEmpty()) null else toTypedArray()
