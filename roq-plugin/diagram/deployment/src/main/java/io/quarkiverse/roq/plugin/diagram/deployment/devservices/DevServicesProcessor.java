package io.quarkiverse.roq.plugin.diagram.deployment.devservices;

import java.util.Map;
import java.util.Optional;

import org.jboss.logging.Logger;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.utility.DockerImageName;

import io.quarkiverse.roq.plugin.diagram.deployment.RoqPluginDiagramProcessor;
import io.quarkus.deployment.IsNormal;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.DevServicesResultBuildItem;
import io.quarkus.deployment.builditem.DockerStatusBuildItem;
import io.quarkus.deployment.builditem.LaunchModeBuildItem;
import io.quarkus.deployment.builditem.Startable;
import io.quarkus.deployment.dev.devservices.DevServicesConfig;
import io.quarkus.devservices.common.ContainerAddress;
import io.quarkus.devservices.common.ContainerLocator;
import io.quarkus.runtime.configuration.ConfigUtils;

public class DevServicesProcessor {

    /**
     * Label to add to shared Dev Service for kroki running in containers.
     * This allows other applications to discover the running service and use it instead of starting a new instance.
     */
    static final String DEV_SERVICE_LABEL = "kroki-dev-service";
    static final int KROKI_PORT = 8000;
    private static final Logger LOGGER = Logger.getLogger(DevServicesProcessor.class);
    private static final String KROKI_URL_KEY = "quarkus.rest-client.kroki-api.url";
    private static final ContainerLocator krokiContainerLocator = new ContainerLocator(DEV_SERVICE_LABEL, KROKI_PORT);

    @BuildStep(onlyIfNot = IsNormal.class, onlyIf = DevServicesConfig.Enabled.class)
    public DevServicesResultBuildItem startEnvProviderDevService(
            DockerStatusBuildItem dockerStatusBuildItem,
            LaunchModeBuildItem launchMode,
            DevServiceConfig krokiDevserviceConfig,
            DevServicesConfig devServicesConfig) {
        if (!(devServicesConfig.enabled() && krokiDevserviceConfig.enabled())) {
            // explicitly disabled
            LOGGER.debug("Not starting dev services for Kroki, as it has been disabled in the config.");
            return null;
        }

        // Check if quarkus.kroki.url is set
        if (ConfigUtils.isPropertyPresent(KROKI_URL_KEY)) {
            LOGGER.debugf("Not starting dev services for Kroki, the %s is configured.", KROKI_URL_KEY);
            return null;
        }

        if (!dockerStatusBuildItem.isContainerRuntimeAvailable()) {
            LOGGER.warnf("Docker isn't working, please configure the Kroki Url property (%s).", KROKI_URL_KEY);
            return null;
        }

        final Optional<ContainerAddress> maybeContainerAddress = krokiContainerLocator.locateContainer(DEV_SERVICE_LABEL,
                true,
                launchMode.getLaunchMode());

        if (maybeContainerAddress.isPresent()) {
            final ContainerAddress containerAddress = maybeContainerAddress.get();
            return DevServicesResultBuildItem.discovered()
                    .name(DEV_SERVICE_LABEL)
                    .feature(RoqPluginDiagramProcessor.FEATURE)
                    .containerId(containerAddress.getId())
                    .config(Map.of(KROKI_URL_KEY,
                            "http://%s:%d".formatted(containerAddress.getHost(), containerAddress.getPort())))
                    .build();
        }

        // Starting the server (lifecycle is managed by Quarkus)
        return DevServicesResultBuildItem.<KrokiContainer> owned()
                .name(DEV_SERVICE_LABEL)
                .feature(RoqPluginDiagramProcessor.FEATURE)
                .serviceName(DEV_SERVICE_LABEL)
                .serviceConfig(krokiDevserviceConfig)
                .startable(() -> {
                    KrokiContainer container = new KrokiContainer(
                            DockerImageName.parse(krokiDevserviceConfig.imageName()));
                    container.withLabel(DEV_SERVICE_LABEL, DEV_SERVICE_LABEL);
                    container.addEnv("KROKI_SAFE_MODE", "UNSAFE");
                    devServicesConfig.timeout().ifPresent(container::withStartupTimeout);
                    return container;
                })
                .configProvider(Map.of(KROKI_URL_KEY, KrokiContainer::getConnectionInfo))
                .build();
    }

    /**
     * Container configuring and starting the kroki server.
     */
    private static final class KrokiContainer extends GenericContainer<KrokiContainer> implements Startable {

        private KrokiContainer(DockerImageName dockerImageName) {
            super(dockerImageName);
            withNetwork(Network.SHARED);
            withExposedPorts(KROKI_PORT);
        }

        public int getPort() {
            return getMappedPort(KROKI_PORT);
        }

        @Override
        public String getConnectionInfo() {
            return "http://%s:%d".formatted(getHost(), getPort());
        }

        @Override
        public void close() {
            super.close();
        }
    }
}
