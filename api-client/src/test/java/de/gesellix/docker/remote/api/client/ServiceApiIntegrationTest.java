package de.gesellix.docker.remote.api.client;

import com.squareup.moshi.Moshi;
import de.gesellix.docker.remote.api.EndpointPortConfig;
import de.gesellix.docker.remote.api.EndpointSpec;
import de.gesellix.docker.remote.api.EngineApiClient;
import de.gesellix.docker.remote.api.LocalNodeState;
import de.gesellix.docker.remote.api.Service;
import de.gesellix.docker.remote.api.ServiceCreateRequest;
import de.gesellix.docker.remote.api.ServiceServiceStatus;
import de.gesellix.docker.remote.api.ServiceSpecMode;
import de.gesellix.docker.remote.api.ServiceSpecModeReplicated;
import de.gesellix.docker.remote.api.ServiceSpecUpdateConfig;
import de.gesellix.docker.remote.api.ServiceUpdateRequest;
import de.gesellix.docker.remote.api.ServiceUpdateResponse;
import de.gesellix.docker.remote.api.ServiceUpdateStatus;
import de.gesellix.docker.remote.api.Task;
import de.gesellix.docker.remote.api.TaskSpec;
import de.gesellix.docker.remote.api.TaskSpecContainerSpec;
import de.gesellix.docker.remote.api.TaskState;
import de.gesellix.docker.remote.api.core.Cancellable;
import de.gesellix.docker.remote.api.core.Frame;
import de.gesellix.docker.remote.api.core.LoggingExtensionsKt;
import de.gesellix.docker.remote.api.core.StreamCallback;
import de.gesellix.docker.remote.api.testutil.AwaitUtil;
import de.gesellix.docker.remote.api.testutil.DisabledIfDaemonOnWindowsOs;
import de.gesellix.docker.remote.api.testutil.DockerEngineAvailable;
import de.gesellix.docker.remote.api.testutil.InjectDockerClient;
import de.gesellix.docker.remote.api.testutil.TestImage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static de.gesellix.docker.remote.api.EndpointPortConfig.Protocol.Tcp;
import static de.gesellix.docker.remote.api.EndpointPortConfig.PublishMode.Ingress;
import static de.gesellix.docker.remote.api.testutil.Constants.LABEL_KEY;
import static de.gesellix.docker.remote.api.testutil.Constants.LABEL_VALUE;
import static java.time.temporal.ChronoUnit.SECONDS;
import static java.util.Collections.singletonList;
import static java.util.Collections.singletonMap;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DockerEngineAvailable(requiredSwarmMode = LocalNodeState.Active)
class ServiceApiIntegrationTest {

  private static final Logger log = LoggingExtensionsKt.logger(ServiceApiIntegrationTest.class.getName()).getValue();

  @InjectDockerClient
  private EngineApiClient engineApiClient;

  private TestImage testImage;

  ServiceApi serviceApi;

  private final AwaitUtil awaitUtil = new AwaitUtil();

  @BeforeEach
  public void setup() {
    serviceApi = engineApiClient.getServiceApi();
    testImage = new TestImage(engineApiClient);
  }

  @Test
  public void serviceList() {
    List<Service> services = serviceApi.serviceList(null, null);
    assertNotNull(services);
  }

  @DisabledIfDaemonOnWindowsOs
  @Test
  public void serviceLogs() throws InterruptedException {
    // TODO fails on Windows
    // "failed during hnsCallRawResponse: hnsCall failed in Win32: The parameter is incorrect. (0x57)"
    // - https://github.com/moby/moby/issues/40621
    // - https://github.com/moby/moby/issues/41094

    TaskSpecContainerSpec taskSpecContainerSpec = new TaskSpecContainerSpec();
    taskSpecContainerSpec.setImage(testImage.getImageWithTag());
    taskSpecContainerSpec.setLabels(singletonMap(LABEL_KEY, LABEL_VALUE));
    serviceApi.serviceCreate(
        new ServiceCreateRequest("test-service", singletonMap(LABEL_KEY, LABEL_VALUE),
                                 new TaskSpec(null, taskSpecContainerSpec,
                                              null, null, null, null, null, null, null, null),
                                 new ServiceSpecMode(new ServiceSpecModeReplicated(1L), null, null, null),
                                 new ServiceSpecUpdateConfig(1L, null, null, null, null, null),
                                 null, null,
                                 new EndpointSpec(null, singletonList(new EndpointPortConfig(null, Tcp, 8080, 8080, Ingress)))),
        null);

    CountDownLatch wait1 = new CountDownLatch(1);
    Timer timer = new Timer();
    timer.schedule(new TimerTask() {
      @Override
      public void run() {
        Map<String, List<String>> filter = new HashMap<>();
        filter.put("name", singletonList("test-service"));
        String filterJson = new Moshi.Builder().build().adapter(Map.class).toJson(filter);
        ServiceServiceStatus serviceStatus = serviceApi.serviceList(filterJson, true).get(0).getServiceStatus();
        if (serviceStatus != null && serviceStatus.getRunningTasks() > 0) {
          wait1.countDown();
          timer.cancel();
        }
      }
    }, 500, 500);
    wait1.await(10, TimeUnit.SECONDS);
    timer.cancel();

    Duration timeout = Duration.of(5, SECONDS);
    LogStreamCallback callback = new LogStreamCallback();

    new Thread(() -> serviceApi.serviceLogs(
        "test-service",
        null, null, true, true, null, null, null,
        callback, timeout.toMillis())).start();

    CountDownLatch wait = new CountDownLatch(1);
    new Timer().schedule(new TimerTask() {
      @Override
      public void run() {
        callback.job.cancel();
        wait.countDown();
      }
    }, 5000);

    try {
      wait.await();
    }
    catch (InterruptedException e) {
      e.printStackTrace();
    }
    serviceApi.serviceDelete("test-service");
    assertSame(callback.frames.stream().findAny().get().getStreamType(), Frame.StreamType.STDOUT);
  }

  @Test
  public void serviceCreateInspectUpdateDelete() throws InterruptedException {
    TaskSpecContainerSpec taskSpecContainerSpec = new TaskSpecContainerSpec();
    taskSpecContainerSpec.setImage(testImage.getImageWithTag());
    taskSpecContainerSpec.setLabels(singletonMap(LABEL_KEY, LABEL_VALUE));
    serviceApi.serviceCreate(new ServiceCreateRequest("test-service", singletonMap(LABEL_KEY, LABEL_VALUE),
                                                      new TaskSpec(null, taskSpecContainerSpec,
                                                                   null, null, null, null, null, null, null, null),
                                                      new ServiceSpecMode(new ServiceSpecModeReplicated(1L), null, null, null),
                                                      new ServiceSpecUpdateConfig(1L, null, null, null, null, null),
                                                      null, null,
                                                      new EndpointSpec(null, singletonList(new EndpointPortConfig(null, Tcp, 8080, 8080, Ingress)))),
                             null);
    awaitUtil.await(() -> {
      List<Task> tasks = engineApiClient.getTaskApi().taskList(new Moshi.Builder().build().adapter(Map.class).toJson(singletonMap("service", Collections.singletonMap("test-service", true))));
      Optional<Task> runningTask = tasks.stream().filter(t -> t.getStatus() != null && t.getStatus().getState() == t.getDesiredState()).findAny();
      return runningTask.isPresent();
    }, Duration.of(20, SECONDS));

    Service serviceInspect = serviceApi.serviceInspect("test-service", false);
    Integer serviceVersion = serviceInspect.getVersion().getIndex();
    assertTrue(serviceVersion > 0);

    Map<String, String> labels = new HashMap<>();
    labels.putAll(serviceInspect.getSpec().getLabels());
    labels.put("another-label", "another-value");
    TaskSpecContainerSpec taskSpecContainerSpec1 = new TaskSpecContainerSpec();
    taskSpecContainerSpec1.setImage(testImage.getImageWithTag());
    taskSpecContainerSpec1.setLabels(labels);
    ServiceUpdateRequest spec = new ServiceUpdateRequest("test-service", labels,
                                                         new TaskSpec(null, taskSpecContainerSpec1,
                                                                      null, null, null, null, null, null, null, null),
                                                         new ServiceSpecMode(new ServiceSpecModeReplicated(1L), null, null, null),
                                                         new ServiceSpecUpdateConfig(1L, null, null, null, null, null),
                                                         null, null,
                                                         new EndpointSpec(null, singletonList(new EndpointPortConfig(null, Tcp, 8080, 8080, Ingress))));
    ServiceUpdateResponse updateResponse = serviceApi.serviceUpdate("test-service", serviceVersion, spec, null, null, null);
    assertTrue(updateResponse.getWarnings() == null || updateResponse.getWarnings().isEmpty());

    awaitUtil.await(() -> {
      ServiceUpdateStatus updateStatus = serviceApi.serviceInspect("test-service", false).getUpdateStatus();
      return updateStatus != null && updateStatus.getState() == ServiceUpdateStatus.State.Completed;
    }, Duration.of(20, SECONDS));

    serviceInspect = serviceApi.serviceInspect("test-service", false);
    assertEquals("another-value", serviceInspect.getSpec().getLabels().get("another-label"));
    serviceApi.serviceDelete("test-service");
  }

  @Test
  public void serviceInspectAfterRollback() throws InterruptedException {
    ServiceSpecUpdateConfig updateConfig = new ServiceSpecUpdateConfig(1L, null, ServiceSpecUpdateConfig.FailureAction.Rollback, Duration.ofSeconds(3).toNanos(), null, null);

    TaskSpecContainerSpec containerSpec = new TaskSpecContainerSpec();
    containerSpec.setImage(testImage.getImageWithTag());
    serviceApi.serviceCreate(new ServiceCreateRequest("test-service-rollback", singletonMap(LABEL_KEY, LABEL_VALUE),
                                                      new TaskSpec(null, containerSpec,
                                                                   null, null, null, null, null, null, null, null),
                                                      new ServiceSpecMode(new ServiceSpecModeReplicated(1L), null, null, null),
                                                      updateConfig,
                                                      null, null, null),
                             null);
    try {
      assertTrue(awaitUtil.await(() -> {
        List<Task> tasks = engineApiClient.getTaskApi().taskList(new Moshi.Builder().build().adapter(Map.class).toJson(singletonMap("service", singletonMap("test-service-rollback", true))));
        return tasks.stream().anyMatch(t -> t.getStatus() != null && t.getStatus().getState() == TaskState.Running);
      }, Duration.of(30, SECONDS)), "the service's task didn't start");

      // an update whose task can't start makes the engine roll back to the previous spec
      TaskSpecContainerSpec failingContainerSpec = new TaskSpecContainerSpec();
      failingContainerSpec.setImage(testImage.getImageWithTag());
      failingContainerSpec.setCommand(singletonList("command-does-not-exist"));
      Integer serviceVersion = serviceApi.serviceInspect("test-service-rollback", false).getVersion().getIndex();
      serviceApi.serviceUpdate("test-service-rollback", serviceVersion,
                               new ServiceUpdateRequest("test-service-rollback", singletonMap(LABEL_KEY, LABEL_VALUE),
                                                        new TaskSpec(null, failingContainerSpec,
                                                                     null, null, null, null, null, null, null, null),
                                                        new ServiceSpecMode(new ServiceSpecModeReplicated(1L), null, null, null),
                                                        updateConfig,
                                                        null, null, null),
                               null, null, null);

      // the engine reports "rollback_started" and "rollback_completed", which the upstream spec doesn't list
      assertTrue(awaitUtil.await(() -> {
        ServiceUpdateStatus updateStatus = serviceApi.serviceInspect("test-service-rollback", false).getUpdateStatus();
        return updateStatus != null && updateStatus.getState() == ServiceUpdateStatus.State.RollbackCompleted;
      }, Duration.of(60, SECONDS)), "the service wasn't rolled back");
    } finally {
      serviceApi.serviceDelete("test-service-rollback");
    }
  }

  static class LogStreamCallback implements StreamCallback<Frame> {

    List<Frame> frames = new ArrayList<>();
    Cancellable job = null;

    @Override
    public void onStarting(Cancellable cancellable) {
      job = cancellable;
    }

    @Override
    public void onNext(Frame frame) {
      frames.add(frame);
      log.info("next: {}", frame);
    }
  }
}
