package com.hebeu.jw.power

/** The public live client records user-entered readings only. */
internal fun powerProvider(): PowerProvider = ManualPowerProvider()
