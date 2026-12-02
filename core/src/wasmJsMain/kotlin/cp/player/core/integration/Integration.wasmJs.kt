package cp.player.core.integration

private object NoopIntegrationDescriptorWriter : IntegrationDescriptorWriter {
    override fun publish(baseUrl: String, token: String) {}
    override fun clear() {}
}

private object NoopIntegrationRouteMount : IntegrationRouteMount

actual fun createIntegrationDescriptorWriter(): IntegrationDescriptorWriter = NoopIntegrationDescriptorWriter

actual fun createIntegrationRoutes(service: IntegrationService): IntegrationRouteMount = NoopIntegrationRouteMount
