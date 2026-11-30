package de.gesellix.docker.remote.api.client;

import com.squareup.moshi.Moshi;
import de.gesellix.docker.remote.api.ContainerCreateRequest;
import de.gesellix.docker.remote.api.EngineApiClient;
import de.gesellix.docker.remote.api.NetworkInspect;
import de.gesellix.docker.remote.api.NetworkSummary;
import de.gesellix.docker.remote.api.NetworkConnectRequest;
import de.gesellix.docker.remote.api.NetworkCreateRequest;
import de.gesellix.docker.remote.api.NetworkCreateResponse;
import de.gesellix.docker.remote.api.NetworkDisconnectRequest;
import de.gesellix.docker.remote.api.testutil.DockerEngineAvailable;
import de.gesellix.docker.remote.api.testutil.InjectDockerClient;
import de.gesellix.docker.remote.api.testutil.TestImage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static de.gesellix.docker.remote.api.testutil.Constants.LABEL_KEY;
import static de.gesellix.docker.remote.api.testutil.Constants.LABEL_VALUE;
import static de.gesellix.docker.remote.api.testutil.Failsafe.removeContainer;
import static java.util.Collections.singletonList;
import static java.util.Collections.singletonMap;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DockerEngineAvailable
class NetworkApiIntegrationTest {

  @InjectDockerClient
  private EngineApiClient engineApiClient;

  private TestImage testImage;

  NetworkApi networkApi;
  ContainerApi containerApi;
  ImageApi imageApi;

  @BeforeEach
  public void setup() {
    networkApi = engineApiClient.getNetworkApi();
    containerApi = engineApiClient.getContainerApi();
    imageApi = engineApiClient.getImageApi();
    testImage = new TestImage(engineApiClient);
  }

  @Test
  public void networkList() {
    List<NetworkSummary> networks = networkApi.networkList(null);
    assertFalse(networks.isEmpty());
    NetworkSummary firstNetwork = networks.get(0);
    // is "WSL (Hyper-V firewall)" when running with WCOW
    assertTrue(firstNetwork.getName().matches("\\w+") || firstNetwork.getName().startsWith("WSL "));
  }

  @Test
  public void networkInspect() {
    List<NetworkSummary> networks = networkApi.networkList(null);
    NetworkSummary firstNetwork = networks.get(0);
    NetworkInspect network = networkApi.networkInspect(firstNetwork.getId(), true, firstNetwork.getScope());
    assertEquals(firstNetwork.getScope(), network.getScope());
  }

  @Test
  public void networkCreateDelete() {
    NetworkCreateRequest networkConfig = new NetworkCreateRequest(
        "test-network",
        null, null, null, null,
        null, null, null, null, null, null, null,
        singletonMap(LABEL_KEY, LABEL_VALUE));
    NetworkCreateResponse response = networkApi.networkCreate(networkConfig);

    Map<String, List<String>> filter = new HashMap<>();
    filter.put("label", singletonList(LABEL_KEY));
    String filterJson = new Moshi.Builder().build().adapter(Map.class).toJson(filter);
    List<NetworkSummary> networks = networkApi.networkList(filterJson);
    Optional<NetworkSummary> testNetwork = networks.stream().filter((n) -> n.getName().equals("test-network")).findFirst();

    assertTrue(testNetwork.isPresent());
    assertEquals(response.getId(), testNetwork.get().getId());
    networkApi.networkDelete("test-network");
  }

  @Test
  public void networkPrune() {
    NetworkCreateRequest networkConfig = new NetworkCreateRequest(
        "test-network",
        null, null, null, null,
        null, null, null, null, null, null, null,
        singletonMap(LABEL_KEY, LABEL_VALUE));
    networkApi.networkCreate(networkConfig);

    Map<String, List<String>> filter = new HashMap<>();
    filter.put("label", singletonList(LABEL_KEY));
    String filterJson = new Moshi.Builder().build().adapter(Map.class).toJson(filter);

    networkApi.networkPrune(filterJson);

    List<NetworkSummary> networks = networkApi.networkList(filterJson);
    Optional<NetworkSummary> testNetwork = networks.stream().filter((n) -> n.getName().equals("test-network")).findAny();
    assertFalse(testNetwork.isPresent());

    assertDoesNotThrow(() -> networkApi.networkDelete("test-network"));
  }

  @Test
  public void networkConnectDisconnect() {
    imageApi.imageCreate(testImage.getImageName(), null, null, testImage.getImageTag(), null, null, null, null, null);

    ContainerCreateRequest containerCreateRequest = new ContainerCreateRequest();
    containerCreateRequest.setAttachStdin(false);
    containerCreateRequest.setAttachStdout(false);
    containerCreateRequest.setAttachStderr(false);
    containerCreateRequest.setTty(false);
    containerCreateRequest.setImage(testImage.getImageWithTag());
    containerCreateRequest.setLabels(singletonMap(LABEL_KEY, LABEL_VALUE));
    containerApi.containerCreate(containerCreateRequest, "container-network-test");

    NetworkCreateRequest networkConfig = new NetworkCreateRequest(
        "test-network",
        null, null, null, null,
        null, null, null, null, null, null, null,
        singletonMap(LABEL_KEY, LABEL_VALUE));
    networkApi.networkCreate(networkConfig);

    assertDoesNotThrow(() -> networkApi.networkConnect("test-network", new NetworkConnectRequest("container-network-test", null)));
    assertDoesNotThrow(() -> networkApi.networkDisconnect("test-network", new NetworkDisconnectRequest("container-network-test", null)));

    networkApi.networkDelete("test-network");
    removeContainer(engineApiClient, "container-network-test");
  }
}
