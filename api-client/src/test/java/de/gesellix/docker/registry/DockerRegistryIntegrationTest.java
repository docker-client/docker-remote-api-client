package de.gesellix.docker.registry;

import de.gesellix.docker.remote.api.EngineApiClient;
import de.gesellix.docker.remote.api.testutil.DockerEngineAvailable;
import de.gesellix.docker.remote.api.testutil.InjectDockerClient;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

@DockerEngineAvailable
class DockerRegistryIntegrationTest {

  @InjectDockerClient
  private EngineApiClient engineApiClient;

  @Test
  public void canDetermineRegistryUrl() {
    DockerRegistry registry = new DockerRegistry();
    registry.run();
    try {
      String registryUrl = registry.url();
      assertTrue(registryUrl.matches("^localhost:\\d{1,5}$"), registryUrl);
    } finally {
      registry.rm();
    }
  }
}
