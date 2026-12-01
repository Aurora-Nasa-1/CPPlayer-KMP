package cp.player.core.license

internal actual fun verifyFlickVipLicense(token: String): VipLicenseInfo? = null

internal actual suspend fun fetchFlickCloudLease(card: String): String? = null

internal actual fun flickCloudCardId(card: String): String = ""
