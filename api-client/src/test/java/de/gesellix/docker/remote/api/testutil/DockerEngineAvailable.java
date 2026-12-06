package de.gesellix.docker.remote.api.testutil;

import de.gesellix.docker.remote.api.EngineApiClient;
import de.gesellix.docker.remote.api.EngineApiClientImpl;
import de.gesellix.docker.remote.api.LocalNodeState;
import de.gesellix.docker.remote.api.core.LoggingExtensionsKt;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionConfigurationException;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.TestInstancePostProcessor;
import org.junit.platform.commons.support.HierarchyTraversalMode;
import org.junit.platform.commons.support.ReflectionSupport;
import org.slf4j.Logger;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Field;
import java.util.List;

import static org.junit.jupiter.api.extension.ConditionEvaluationResult.disabled;
import static org.junit.jupiter.api.extension.ConditionEvaluationResult.enabled;

@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
@ExtendWith(DockerEngineAvailable.DockerEngineAvailableCondition.class)
public @interface DockerEngineAvailable {

  Logger log = LoggingExtensionsKt.logger(DockerEngineAvailable.class.getName()).getValue();

  LocalNodeState requiredSwarmMode() default LocalNodeState.EMPTY;

  /**
   * Ensures the required swarm mode before each test, and restores the previous mode after the test class.
   * <p>
   * Tests of a class share the swarm, so that the swarm mode doesn't change for every single test.
   * That matters on Windows, where each change reconfigures the host's networking.
   * Tests still clean up their own swarm resources. After a failed test, the swarm is left,
   * so that the next test starts with a fresh one, without leftovers of the failed test.
   * Tests that change the swarm mode themselves don't affect the following tests,
   * because the required mode is ensured again before each test.
   */
  class DockerEngineAvailableCondition implements ExecutionCondition, TestInstancePostProcessor, AfterEachCallback, AfterAllCallback {

    private static final ExtensionContext.Namespace NAMESPACE = ExtensionContext.Namespace.create(DockerEngineAvailableCondition.class);
    private static final String PREVIOUS_NODE_STATE = "previousNodeState";

    private final EngineApiClient engineApiClient;
    private final SwarmUtil swarmUtil;

    public DockerEngineAvailableCondition() {
      engineApiClient = new EngineApiClientImpl();
      swarmUtil = new SwarmUtil(engineApiClient);
    }

    @Override
    public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
      return available()
             ? enabled("Docker Engine is available")
             : disabled("Docker Engine is not available");
    }

    boolean available() {
      try {
        engineApiClient.getSystemApi().systemPing();
        return true;
      }
      catch (Exception e) {
        log.warn("Docker not available");
        return false;
      }
    }

    @Override
    public void postProcessTestInstance(Object testInstance, ExtensionContext context) throws Exception {
      initDockerClientField(testInstance);

      LocalNodeState previousNodeState;
      LocalNodeState requiredSwarmMode = requiredSwarmMode(context);
      switch (requiredSwarmMode) {
        case Active:
          previousNodeState = swarmUtil.ensureActiveSwarm();
          break;
        case Inactive:
          previousNodeState = swarmUtil.ensureInactiveSwarm();
          break;
        case EMPTY:
          // don't change anything
          return;
        default:
          throw new ExtensionConfigurationException("Not supported: " + requiredSwarmMode);
      }
      // remember the state from before the first test of the class
      ExtensionContext.Store store = classContext(context).getStore(NAMESPACE);
      if (store.get(PREVIOUS_NODE_STATE) == null && previousNodeState != null) {
        store.put(PREVIOUS_NODE_STATE, previousNodeState);
      }
    }

    private void initDockerClientField(Object testInstance) throws IllegalAccessException {
      List<Field> fields = ReflectionSupport.findFields(testInstance.getClass(), (Field f) -> f.getAnnotation(InjectDockerClient.class) != null, HierarchyTraversalMode.TOP_DOWN);
      if (fields.isEmpty()) {
        throw new ExtensionConfigurationException(String.format("No %1$s annotated field found in %2$s.", InjectDockerClient.class, testInstance.getClass()));
      }
      if (fields.size() > 1) {
        throw new ExtensionConfigurationException(String.format("Multiple fields annotated with %1$s found in %2$s.", InjectDockerClient.class, testInstance.getClass()));
      }
      Field dockerClientField = fields.get(0);
      dockerClientField.setAccessible(true);
      dockerClientField.set(testInstance, engineApiClient);
    }

    @Override
    public void afterEach(ExtensionContext context) {
      if (requiredSwarmMode(context) == LocalNodeState.Active && context.getExecutionException().isPresent()) {
        log.info("Leaving the swarm after the failed test {}, so that the next test starts with a fresh one", context.getDisplayName());
        swarmUtil.ensureInactiveSwarm();
      }
    }

    @Override
    public void afterAll(ExtensionContext context) {
      LocalNodeState requiredSwarmMode = requiredSwarmMode(context);
      LocalNodeState previousNodeState = context.getStore(NAMESPACE).get(PREVIOUS_NODE_STATE, LocalNodeState.class);
      if (previousNodeState == null || previousNodeState == requiredSwarmMode) {
        return;
      }
      switch (previousNodeState) {
        case Active:
          swarmUtil.ensureActiveSwarm();
          break;
        case Inactive:
          swarmUtil.ensureInactiveSwarm();
          break;
        default:
          log.warn("Won't revert LocalNodeState back to {}", previousNodeState);
      }
    }

    private static LocalNodeState requiredSwarmMode(ExtensionContext context) {
      DockerEngineAvailable annotation = context.getRequiredTestClass().getAnnotation(DockerEngineAvailable.class);
      return annotation == null ? LocalNodeState.EMPTY : annotation.requiredSwarmMode();
    }

    private static ExtensionContext classContext(ExtensionContext context) {
      ExtensionContext classContext = context;
      while (classContext.getTestMethod().isPresent() && classContext.getParent().isPresent()) {
        classContext = classContext.getParent().get();
      }
      return classContext;
    }
  }
}
