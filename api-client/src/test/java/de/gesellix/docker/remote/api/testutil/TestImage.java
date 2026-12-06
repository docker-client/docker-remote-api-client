package de.gesellix.docker.remote.api.testutil;

import de.gesellix.docker.remote.api.EngineApiClient;

import java.util.Objects;

public class TestImage {

  public static final String REPOSITORY = "gesellix/echo-server";
  public static final String TAG = "2.0.0-202606131519";

  private final EngineApiClient engineApiClient;
  private final String repository;
  private final String tag;
  private final boolean useWindowsContainer;

  public TestImage(EngineApiClient engineApiClient) {
    this.engineApiClient = engineApiClient;

    this.useWindowsContainer = Objects.requireNonNull(engineApiClient.getSystemApi().systemVersion().getOs()).equalsIgnoreCase("windows");
    this.repository = REPOSITORY;
    this.tag = TAG;

    // TODO consider NOT calling prepare inside the constructor
    prepare();
  }

  public void prepare() {
    engineApiClient.getImageApi().imageCreate(getImageName(), null, null, getImageTag(), null, null, null, null, null);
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

  public boolean isWindowsContainer() {
    return useWindowsContainer;
  }
}
