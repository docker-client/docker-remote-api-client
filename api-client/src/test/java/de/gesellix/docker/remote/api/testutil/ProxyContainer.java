package de.gesellix.docker.remote.api.testutil;

import static de.gesellix.docker.remote.api.testutil.Constants.LABEL_KEY;
import static de.gesellix.docker.remote.api.testutil.Constants.LABEL_VALUE;
import static java.util.Collections.emptyMap;
import static java.util.Collections.singletonList;
import static java.util.Collections.singletonMap;

import de.gesellix.docker.engine.DockerClientConfig;
import de.gesellix.docker.remote.api.ContainerCreateRequest;
import de.gesellix.docker.remote.api.ContainerCreateResponse;
import de.gesellix.docker.remote.api.ContainerInspectResponse;
import de.gesellix.docker.remote.api.EngineApiClient;
import de.gesellix.docker.remote.api.EngineApiClientImpl;
import de.gesellix.docker.remote.api.HostConfig;

public class ProxyContainer {

  private final EngineApiClient engineApiClient;
  private final String repository;
  private final String tag;

  public ProxyContainer(EngineApiClient engineApiClient) {
    this.engineApiClient = engineApiClient;
    this.repository = TestImage.REPOSITORY;
    this.tag = TestImage.TAG;
  }

  public EngineApiClient getEngineApiClient() {
    return engineApiClient;
  }

  public void stopProxyContainer() {
    engineApiClient.getContainerApi().containerStop("proxy", null);
  }

  public EngineApiClient startProxyContainer() {
    if (!EnabledIfSupportsWebSocket.WebSocketCondition.isUnixSocket()) {
      return engineApiClient;
    }
    // use a "tcp proxy" to test the websocket communication
    engineApiClient.getImageApi().imageCreate(getImageName(), null, null, getImageTag(), null, null, null, null, null);
    HostConfig hostConfig = new HostConfig();
    hostConfig.setAutoRemove(true);
    hostConfig.setPublishAllPorts(true);
    hostConfig.setBinds(singletonList("/var/run/docker.sock:/var/run/docker.sock"));
    ContainerCreateRequest proxyContainerConfig = new ContainerCreateRequest();
    proxyContainerConfig.setAttachStdin(true);
    proxyContainerConfig.setAttachStdout(true);
    proxyContainerConfig.setAttachStderr(true);
    proxyContainerConfig.setTty(true);
    proxyContainerConfig.setOpenStdin(true);
    proxyContainerConfig.setImage(getImageWithTag());
    proxyContainerConfig.setEntrypoint(singletonList("/proxy"));
    // the default user has no access to the Docker socket
    proxyContainerConfig.setUser("root");
    proxyContainerConfig.setExposedPorts(singletonMap("2375/tcp", emptyMap()));
    proxyContainerConfig.setLabels(singletonMap(LABEL_KEY, LABEL_VALUE));
    proxyContainerConfig.setHostConfig(hostConfig);
    ContainerCreateResponse proxyContainer = engineApiClient.getContainerApi().containerCreate(proxyContainerConfig, "proxy");
    engineApiClient.getContainerApi().containerStart("proxy", null);
    String proxyId = proxyContainer.getId();
    ContainerInspectResponse proxyDetails = engineApiClient.getContainerApi().containerInspect(proxyId, false);
    String proxyContainerPort = proxyDetails.getNetworkSettings().getPorts().get("2375/tcp").get(0).getHostPort();
    EngineApiClientImpl tcpClient = new EngineApiClientImpl(new DockerClientConfig("tcp://localhost:" + proxyContainerPort));
    if (!tcpClient.getSystemApi().systemPing().equals("OK")) {
      engineApiClient.getContainerApi().containerStop("proxy", null);
      throw new IllegalStateException("ping failed via proxy");
    }
    return tcpClient;
  }

  public String getImageWithTag() {
    return getImageName() + ":" + getImageTag();
  }

  public String getImageName() {
    return repository;
  }

  public String getImageTag() {
    return tag;
  }
}
