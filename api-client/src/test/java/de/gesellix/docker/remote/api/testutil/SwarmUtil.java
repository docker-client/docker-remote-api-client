package de.gesellix.docker.remote.api.testutil;

import de.gesellix.docker.remote.api.EngineApiClient;
import de.gesellix.docker.remote.api.LocalNodeState;
import de.gesellix.docker.remote.api.SwarmInitRequest;
import de.gesellix.docker.remote.api.client.DistributionApi;
import de.gesellix.docker.remote.api.client.SwarmApi;
import de.gesellix.docker.remote.api.client.SystemApi;
import de.gesellix.docker.remote.api.core.LoggingExtensionsKt;
import org.slf4j.Logger;

import java.time.Duration;
import java.time.Instant;

public class SwarmUtil {

  private static final Logger log = LoggingExtensionsKt.logger(SwarmUtil.class.getName()).getValue();

  /**
   * Upper bound for waiting until the registry is reachable again after a swarm mode change.
   */
  static final Duration REGISTRY_WAIT_TIMEOUT = Duration.ofSeconds(60);

  /**
   * Number of consecutive successful registry requests required, so that a network drop
   * that only starts a few seconds after the swarm mode change is noticed as well.
   */
  static final int REGISTRY_REQUIRED_SUCCESSES = 3;

  SwarmApi swarmApi;
  SystemApi systemApi;
  DistributionApi distributionApi;
  private Boolean windowsEngine = null;

  public SwarmUtil(EngineApiClient engineApiClient) {
    this.swarmApi = engineApiClient.getSwarmApi();
    this.systemApi = engineApiClient.getSystemApi();
    this.distributionApi = engineApiClient.getDistributionApi();
  }

  public void runWithInactiveSwarm(Runnable action) {
    LocalNodeState previousState = ensureInactiveSwarm();
    try {
      action.run();
    }
    finally {
      if (previousState != LocalNodeState.Inactive) {
        ensureActiveSwarm();
      }
    }
  }

  public void runWithActiveSwarm(Runnable action) {
    LocalNodeState previousState = ensureActiveSwarm();
    try {
      action.run();
    }
    finally {
      if (previousState != LocalNodeState.Active) {
        ensureInactiveSwarm();
      }
    }
  }

  LocalNodeState ensureInactiveSwarm() {
    LocalNodeState currentState = null;
    try {
      currentState = systemApi.systemInfo().getSwarm().getLocalNodeState();
      if (currentState != LocalNodeState.Inactive) {
        swarmApi.swarmLeave(true);
        awaitRegistryReachable("swarm leave");
      }
    }
    catch (Exception ignored) {
      //
    }
    return currentState;
  }

  LocalNodeState ensureActiveSwarm() {
    LocalNodeState currentState = null;
    try {
      currentState = systemApi.systemInfo().getSwarm().getLocalNodeState();
      if (currentState != LocalNodeState.Active) {
        swarmApi.swarmInit(new SwarmInitRequest("0.0.0.0:2377", "127.0.0.1", null, null, null, false, null, null));
        awaitRegistryReachable("swarm init");
      }
    }
    catch (Exception ignored) {
      //
    }
    return currentState;
  }

  /**
   * On Windows, changing the swarm mode reconfigures the host's networking (HNS),
   * which can make DNS lookups and connections fail for a while.
   * Waits until the engine can reach the registry again, so that the following tests can pull images.
   * Only logs a warning when the registry is still unreachable after {@link #REGISTRY_WAIT_TIMEOUT}.
   */
  void awaitRegistryReachable(String afterAction) {
    if (!isWindowsEngine()) {
      return;
    }
    String reference = TestImage.REPOSITORY + ":" + TestImage.TAG;
    Instant start = Instant.now();
    Instant deadline = start.plus(REGISTRY_WAIT_TIMEOUT);
    int successes = 0;
    int failures = 0;
    Exception lastFailure = null;
    while (Instant.now().isBefore(deadline)) {
      try {
        distributionApi.distributionInspect(reference);
        successes++;
        if (successes >= REGISTRY_REQUIRED_SUCCESSES) {
          log.info("Registry reachable after {} ({} failed checks), waited {}", afterAction, failures, Duration.between(start, Instant.now()));
          return;
        }
      }
      catch (Exception e) {
        successes = 0;
        failures++;
        lastFailure = e;
        log.info("Registry not reachable after {} ({}): {}", afterAction, Duration.between(start, Instant.now()), e.getMessage());
      }
      sleep(Duration.ofSeconds(1));
    }
    log.warn("Registry still not reachable after {}, giving up after {} ({} failed checks)", afterAction, REGISTRY_WAIT_TIMEOUT, failures, lastFailure);
  }

  private boolean isWindowsEngine() {
    if (windowsEngine == null) {
      windowsEngine = "windows".equalsIgnoreCase(systemApi.systemVersion().getOs());
    }
    return windowsEngine;
  }

  private static void sleep(Duration duration) {
    try {
      Thread.sleep(duration.toMillis());
    }
    catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
