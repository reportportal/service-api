/*
 * Copyright 2019 EPAM Systems
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.epam.reportportal.base.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.epam.reportportal.base.core.integration.impl.util.IntegrationTestUtil;
import com.epam.reportportal.base.core.integration.plugin.PluginLoader;
import com.epam.reportportal.base.core.plugin.Plugin;
import com.epam.reportportal.base.core.plugin.PluginInfo;
import com.epam.reportportal.extension.bugtracking.BtsExtension;
import com.epam.reportportal.base.infrastructure.persistence.dao.IntegrationTypeRepository;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.IntegrationType;
import com.epam.reportportal.base.infrastructure.persistence.entity.integration.IntegrationTypeDetails;
import com.epam.reportportal.base.infrastructure.rules.exception.ReportPortalException;
import com.google.common.collect.Lists;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.Optional;
import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.pf4j.PluginManager;
import org.pf4j.PluginRuntimeException;
import org.pf4j.PluginState;
import org.pf4j.PluginWrapper;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.beans.factory.support.AbstractAutowireCapableBeanFactory;
import org.springframework.context.ApplicationEventPublisher;

/**
 * @author <a href="mailto:ivan_budayeu@epam.com">Ivan Budayeu</a>
 */
class Pf4jPluginManagerTest {

  public static final String PLUGINS_PATH = "plugins";
  public static final String RESOURCES_PATH = "resources";
  public static final String PLUGINS_TEMP_PATH = "plugins/temp";
  public static final String NEW_PLUGIN_FILE_NAME = "plugin.jar";

  public static final String NEW_JIRA_PLUGIN_ID = "new_jira";
  public static final String NEW_JIRA_PLUGIN_VERSION = "1.0";

  private final PluginLoader pluginLoader = mock(PluginLoader.class);
  private final IntegrationTypeRepository integrationTypeRepository = mock(
      IntegrationTypeRepository.class);
  private final AutowireCapableBeanFactory beanFactory = mock(
      AbstractAutowireCapableBeanFactory.class);
  private final PluginManager pluginManager = mock(PluginManager.class);
  private final PluginWrapper previousPlugin = mock(PluginWrapper.class);
  private final PluginWrapper newPlugin = mock(PluginWrapper.class);
  private final ApplicationEventPublisher applicationEventPublisher = mock(
      ApplicationEventPublisher.class);

  private final Pf4jPluginManager pluginBox = new Pf4jPluginManager(PLUGINS_PATH,
      PLUGINS_TEMP_PATH,
      RESOURCES_PATH,
      pluginLoader,
      integrationTypeRepository,
      pluginManager,
      beanFactory,
      applicationEventPublisher
  );

  private final InputStream fileStream = mock(InputStream.class);

  Pf4jPluginManagerTest() throws IOException {
  }

  @AfterEach
  void cleanUp() throws IOException {
    File directory = new File("plugins");
    if (directory.exists()) {
      FileUtils.deleteDirectory(directory);
    }
  }

  @Test
  void uploadPlugin() throws PluginRuntimeException, IOException {
    PluginInfo pluginInfo = getPluginInfo();

    when(pluginLoader.extractPluginInfo(
        Paths.get(PLUGINS_TEMP_PATH, NEW_PLUGIN_FILE_NAME))).thenReturn(pluginInfo);
    IntegrationType jiraIntegrationType = IntegrationTestUtil.getJiraIntegrationType();
    IntegrationTypeDetails jiraDetails = jiraIntegrationType.getDetails();
    when(pluginLoader.resolvePluginDetails(pluginInfo)).thenReturn(jiraDetails);
    when(pluginManager.getPlugin("old_jira")).then((i) -> {
      pluginInfo.setId(NEW_JIRA_PLUGIN_ID);
      return null;
    });
    when(pluginManager.loadPlugin(Paths.get(PLUGINS_TEMP_PATH, NEW_PLUGIN_FILE_NAME))).thenReturn(
        NEW_JIRA_PLUGIN_ID);
    when(pluginManager.getPlugin(NEW_JIRA_PLUGIN_ID)).thenReturn(newPlugin);
    when(pluginManager.getPluginsRoot()).thenReturn(FileSystems.getDefault().getPath(PLUGINS_PATH));
    when(pluginLoader.validatePluginExtensionClasses(newPlugin)).thenReturn(true);
    when(pluginManager.unloadPlugin(NEW_JIRA_PLUGIN_ID)).thenReturn(true);
    doNothing().when(pluginLoader)
        .savePlugin(Paths.get(PLUGINS_PATH, NEW_PLUGIN_FILE_NAME), fileStream);

    String pluginFileName = NEW_JIRA_PLUGIN_ID + "-" + NEW_JIRA_PLUGIN_VERSION + ".jar";
    when(pluginLoader.saveToDataStore(pluginFileName, fileStream)).thenReturn(pluginFileName);
    when(pluginManager.loadPlugin(Paths.get(PLUGINS_PATH, pluginFileName))).thenReturn(
        NEW_JIRA_PLUGIN_ID);
    when(integrationTypeRepository.save(any(IntegrationType.class))).thenReturn(
        jiraIntegrationType);
    Files.createFile(Paths.get(PLUGINS_TEMP_PATH, "plugin.jar"));
    IntegrationType newIntegrationType = pluginBox.uploadPlugin(NEW_PLUGIN_FILE_NAME, fileStream);
    assertEquals(1L, newIntegrationType.getId().longValue());
  }

  @Test
  void uploadPluginWithExistingFile() throws PluginRuntimeException, IOException {
    File tempFile = File.createTempFile(NEW_PLUGIN_FILE_NAME, ".jar", new File(PLUGINS_TEMP_PATH));
    tempFile.deleteOnExit();
    PluginInfo pluginInfo = getPluginInfo();
    when(pluginLoader.extractPluginInfo(
        Paths.get(PLUGINS_TEMP_PATH, tempFile.getName()))).thenReturn(pluginInfo);
    IntegrationType jiraIntegrationType = IntegrationTestUtil.getJiraIntegrationType();
    IntegrationTypeDetails jiraDetails = jiraIntegrationType.getDetails();
    when(pluginLoader.resolvePluginDetails(pluginInfo)).thenReturn(jiraDetails);
    when(pluginManager.getPlugin("old_jira")).then((i) -> {
      pluginInfo.setId(NEW_JIRA_PLUGIN_ID);
      return null;
    });
    when(pluginManager.loadPlugin(Paths.get(PLUGINS_TEMP_PATH, tempFile.getName()))).thenReturn(
        NEW_JIRA_PLUGIN_ID);
    when(pluginManager.getPlugin(NEW_JIRA_PLUGIN_ID)).thenReturn(newPlugin);
    when(pluginManager.getPluginsRoot()).thenReturn(FileSystems.getDefault().getPath(PLUGINS_PATH));
    when(pluginLoader.validatePluginExtensionClasses(newPlugin)).thenReturn(true);
    when(pluginManager.unloadPlugin(NEW_JIRA_PLUGIN_ID)).thenReturn(true);
    String pluginFileName = NEW_JIRA_PLUGIN_ID + "-" + NEW_JIRA_PLUGIN_VERSION + ".jar";
    when(pluginManager.loadPlugin(Paths.get(PLUGINS_PATH, pluginFileName))).thenReturn(
        NEW_JIRA_PLUGIN_ID);
    when(integrationTypeRepository.save(any(IntegrationType.class))).thenReturn(
        jiraIntegrationType);
    IntegrationType newIntegrationType = pluginBox.uploadPlugin(tempFile.getName(), fileStream);
    assertEquals(1L, newIntegrationType.getId().longValue());
  }

  @Test
  void uploadPluginWithLoadingError() throws PluginRuntimeException {

    PluginInfo pluginInfo = getPluginInfo();
    when(pluginLoader.extractPluginInfo(
        Paths.get(PLUGINS_TEMP_PATH, NEW_PLUGIN_FILE_NAME))).thenReturn(pluginInfo);
    IntegrationType jiraIntegrationType = IntegrationTestUtil.getJiraIntegrationType();
    IntegrationTypeDetails jiraDetails = jiraIntegrationType.getDetails();
    when(pluginLoader.resolvePluginDetails(pluginInfo)).thenReturn(jiraDetails);
    when(pluginManager.getPlugin("old_jira")).then((i) -> {
      pluginInfo.setId(NEW_JIRA_PLUGIN_ID);
      return null;
    });
    when(previousPlugin.getPluginState()).thenReturn(PluginState.STARTED);
    when(pluginManager.getPluginsRoot()).thenReturn(FileSystems.getDefault().getPath(PLUGINS_PATH));
    when(pluginManager.loadPlugin(Paths.get(PLUGINS_TEMP_PATH, NEW_PLUGIN_FILE_NAME))).thenReturn(
        null);
    final ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> pluginBox.uploadPlugin(NEW_PLUGIN_FILE_NAME, fileStream)
    );
    assertEquals(
        "Error during plugin uploading: 'Failed to load new plugin from file = 'plugin.jar''",
        exception.getMessage());
  }

  @Test
  void uploadPluginWithoutExtensionClasses() throws PluginRuntimeException {

    PluginInfo pluginInfo = getPluginInfo();
    when(pluginLoader.extractPluginInfo(
        Paths.get(PLUGINS_TEMP_PATH, NEW_PLUGIN_FILE_NAME))).thenReturn(pluginInfo);
    IntegrationType jiraIntegrationType = IntegrationTestUtil.getJiraIntegrationType();
    IntegrationTypeDetails jiraDetails = jiraIntegrationType.getDetails();
    when(pluginLoader.resolvePluginDetails(pluginInfo)).thenReturn(jiraDetails);
    when(pluginManager.getPlugin("old_jira")).then((i) -> {
      pluginInfo.setId(NEW_JIRA_PLUGIN_ID);
      return null;
    });
    when(pluginManager.loadPlugin(Paths.get(PLUGINS_TEMP_PATH, NEW_PLUGIN_FILE_NAME))).thenReturn(
        NEW_JIRA_PLUGIN_ID);
    when(pluginManager.getPlugin(NEW_JIRA_PLUGIN_ID)).thenReturn(newPlugin);
    when(pluginManager.getPluginsRoot()).thenReturn(FileSystems.getDefault().getPath(PLUGINS_PATH));
    when(pluginManager.unloadPlugin(NEW_JIRA_PLUGIN_ID)).thenReturn(true);

    final ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> pluginBox.uploadPlugin(NEW_PLUGIN_FILE_NAME, fileStream)
    );
    assertEquals(
        "Error during plugin uploading: 'New plugin with id = 'new_jira' doesn't have mandatory extension classes.'",
        exception.getMessage()
    );
  }

  @Test
  void uploadPluginWithFailedUnloadAfterValidation() throws PluginRuntimeException {

    PluginInfo pluginInfo = getPluginInfo();
    when(pluginLoader.extractPluginInfo(
        Paths.get(PLUGINS_TEMP_PATH, NEW_PLUGIN_FILE_NAME))).thenReturn(pluginInfo);
    IntegrationType jiraIntegrationType = IntegrationTestUtil.getJiraIntegrationType();
    IntegrationTypeDetails jiraDetails = jiraIntegrationType.getDetails();
    when(pluginLoader.resolvePluginDetails(pluginInfo)).thenReturn(jiraDetails);
    when(pluginManager.getPlugin("old_jira")).then((i) -> {
      pluginInfo.setId(NEW_JIRA_PLUGIN_ID);
      return null;
    });
    when(pluginManager.loadPlugin(Paths.get(PLUGINS_TEMP_PATH, NEW_PLUGIN_FILE_NAME))).thenReturn(
        NEW_JIRA_PLUGIN_ID);
    when(pluginManager.getPlugin(NEW_JIRA_PLUGIN_ID)).thenReturn(newPlugin);
    when(pluginManager.getPluginsRoot()).thenReturn(FileSystems.getDefault().getPath(PLUGINS_PATH));
    when(pluginLoader.validatePluginExtensionClasses(newPlugin)).thenReturn(true);
    // simulate PF4J refusing to unload the freshly-validated plugin
    when(pluginManager.unloadPlugin(NEW_JIRA_PLUGIN_ID)).thenReturn(false);

    final ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> pluginBox.uploadPlugin(NEW_PLUGIN_FILE_NAME, fileStream)
    );
    assertEquals(
        "Error during plugin uploading: 'Failed to unload plugin with id = 'new_jira' before replacing it'",
        exception.getMessage()
    );
    // the operation must stop before touching plugin artifacts
    verify(pluginLoader, never()).saveToDataStore(any(), any());
    verify(integrationTypeRepository, never()).save(any(IntegrationType.class));
  }

  @Test
  void uploadPluginWithFailedUnloadDuringValidation()
      throws PluginRuntimeException, IOException {

    PluginInfo pluginInfo = getPluginInfo();
    when(pluginLoader.extractPluginInfo(
        Paths.get(PLUGINS_TEMP_PATH, NEW_PLUGIN_FILE_NAME))).thenReturn(pluginInfo);
    IntegrationType jiraIntegrationType = IntegrationTestUtil.getJiraIntegrationType();
    IntegrationTypeDetails jiraDetails = jiraIntegrationType.getDetails();
    when(pluginLoader.resolvePluginDetails(pluginInfo)).thenReturn(jiraDetails);
    when(pluginManager.getPlugin("old_jira")).then((i) -> {
      pluginInfo.setId(NEW_JIRA_PLUGIN_ID);
      return null;
    });
    when(pluginManager.loadPlugin(Paths.get(PLUGINS_TEMP_PATH, NEW_PLUGIN_FILE_NAME))).thenReturn(
        NEW_JIRA_PLUGIN_ID);
    when(pluginManager.getPlugin(NEW_JIRA_PLUGIN_ID)).thenReturn(newPlugin);
    when(pluginManager.getPluginsRoot()).thenReturn(FileSystems.getDefault().getPath(PLUGINS_PATH));
    // extension classes invalid AND PF4J refuses to unload the rejected plugin
    when(pluginLoader.validatePluginExtensionClasses(newPlugin)).thenReturn(false);
    when(pluginManager.unloadPlugin(NEW_JIRA_PLUGIN_ID)).thenReturn(false);

    final ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> pluginBox.uploadPlugin(NEW_PLUGIN_FILE_NAME, fileStream)
    );
    assertEquals(
        "Error during plugin uploading: 'Failed to unload the invalid plugin with id = 'new_jira''",
        exception.getMessage()
    );
    // temp plugin artifact must be preserved since the unload never completed
    verify(pluginLoader, never()).deleteTempPlugin(any(), any());
  }

  @Test
  void uploadPluginWithPluginException() throws PluginRuntimeException {

    when(pluginLoader.extractPluginInfo(
        Paths.get(PLUGINS_TEMP_PATH, NEW_PLUGIN_FILE_NAME))).thenThrow(new PluginRuntimeException(
        "Manifest not found"));

    final ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> pluginBox.uploadPlugin(NEW_PLUGIN_FILE_NAME, fileStream)
    );
    assertEquals("Error during plugin uploading: 'Manifest not found'", exception.getMessage());
  }

  @Test
  void uploadPluginWithoutVersion() throws PluginRuntimeException {

    when(pluginLoader.extractPluginInfo(
        Paths.get(PLUGINS_TEMP_PATH, NEW_PLUGIN_FILE_NAME))).thenReturn(
        getPluginInfoWithoutVersion());

    final ReportPortalException exception = assertThrows(ReportPortalException.class,
        () -> pluginBox.uploadPlugin(NEW_PLUGIN_FILE_NAME, fileStream)
    );
    assertEquals("Error during plugin uploading: 'Plugin version should be specified.'",
        exception.getMessage()
    );
  }

  @Test
  void uploadPluginWithPathTraversalInFileName() throws IOException {
    for (String name : List.of("../evil.jar", "..\\evil.jar", "/etc/evil.jar", "a/b/evil.jar")) {
      assertThrows(ReportPortalException.class, () -> pluginBox.uploadPlugin(name, fileStream));
    }
    verify(pluginLoader, never()).savePlugin(any(), any());
  }

  @Test
  void uploadPluginWithUnsafeManifestIdOrVersion() throws IOException {
    List<PluginInfo> unsafe = List.of(
        new PluginInfo("../../etc", "1.0"),
        new PluginInfo("a/b", "1.0"),
        new PluginInfo("..", "1.0"),
        new PluginInfo("a\\b", "1.0"),
        new PluginInfo("", "1.0"),
        new PluginInfo("jira", "../1.0"),
        new PluginInfo("jira", "1.0/x"));
    for (PluginInfo info : unsafe) {
      when(pluginLoader.extractPluginInfo(Paths.get(PLUGINS_TEMP_PATH, NEW_PLUGIN_FILE_NAME)))
          .thenReturn(info);
      ReportPortalException ex = assertThrows(ReportPortalException.class,
          () -> pluginBox.uploadPlugin(NEW_PLUGIN_FILE_NAME, fileStream));
      assertTrue(ex.getMessage().contains("not valid"), ex.getMessage());
    }
    verify(pluginLoader, never()).resolvePluginDetails(any());
    verify(pluginLoader, never()).copyPluginResource(any(), any());
    verify(pluginLoader, times(unsafe.size())).deleteTempPlugin(PLUGINS_TEMP_PATH,
        NEW_PLUGIN_FILE_NAME);
  }

  @Test
  void getPlugins() {
    when(pluginManager.getPlugins()).thenReturn(Lists.newArrayList(newPlugin));
    when(newPlugin.getPluginId()).thenReturn(NEW_JIRA_PLUGIN_ID);
    when(pluginManager.getExtensionClasses(NEW_JIRA_PLUGIN_ID)).thenReturn(
        Lists.newArrayList(BtsExtension.class));
    List<Plugin> plugins = pluginBox.getPlugins();
    assertNotNull(plugins);
    assertEquals(1L, plugins.size());
  }

  @Test
  void uploadOverDisabledPluginKeepsTheReplacementUnloaded() throws IOException {
    IntegrationType disabled = IntegrationTestUtil.getJiraIntegrationType();
    disabled.setEnabled(false);
    when(integrationTypeRepository.findByName(NEW_JIRA_PLUGIN_ID)).thenReturn(
        Optional.of(disabled));

    uploadNewJira();

    ArgumentCaptor<IntegrationType> saved = ArgumentCaptor.forClass(IntegrationType.class);
    InOrder order = inOrder(pluginManager, integrationTypeRepository);
    // the validation unload in copyPlugin, then the start that reads the extension params
    order.verify(pluginManager).unloadPlugin(NEW_JIRA_PLUGIN_ID);
    order.verify(pluginManager).startPlugin(NEW_JIRA_PLUGIN_ID);
    order.verify(integrationTypeRepository).save(saved.capture());
    order.verify(pluginManager).unloadPlugin(NEW_JIRA_PLUGIN_ID);
    verify(pluginManager, times(2)).unloadPlugin(NEW_JIRA_PLUGIN_ID);
    assertFalse(saved.getValue().isEnabled());
  }

  @Test
  void uploadOverEnabledPluginLeavesTheReplacementRunning() throws IOException {
    IntegrationType enabled = IntegrationTestUtil.getJiraIntegrationType();
    enabled.setEnabled(true);
    when(integrationTypeRepository.findByName(NEW_JIRA_PLUGIN_ID)).thenReturn(
        Optional.of(enabled));

    uploadNewJira();

    ArgumentCaptor<IntegrationType> saved = ArgumentCaptor.forClass(IntegrationType.class);
    verify(integrationTypeRepository).save(saved.capture());
    assertTrue(saved.getValue().isEnabled());
    verify(pluginManager, times(1)).unloadPlugin(NEW_JIRA_PLUGIN_ID);
  }

  @Test
  void uploadOfNewPluginLeavesItRunning() throws IOException {
    when(integrationTypeRepository.findByName(NEW_JIRA_PLUGIN_ID)).thenReturn(Optional.empty());

    uploadNewJira();

    ArgumentCaptor<IntegrationType> saved = ArgumentCaptor.forClass(IntegrationType.class);
    verify(integrationTypeRepository).save(saved.capture());
    assertTrue(saved.getValue().isEnabled());
    verify(pluginManager, times(1)).unloadPlugin(NEW_JIRA_PLUGIN_ID);
  }

  /**
   * The happy-path upload of {@code plugin.jar} carrying {@code new_jira:1.0}, as in
   * {@link #uploadPlugin()}.
   */
  private void uploadNewJira() throws IOException {
    PluginInfo pluginInfo = new PluginInfo(NEW_JIRA_PLUGIN_ID, NEW_JIRA_PLUGIN_VERSION);
    when(pluginLoader.extractPluginInfo(
        Paths.get(PLUGINS_TEMP_PATH, NEW_PLUGIN_FILE_NAME))).thenReturn(pluginInfo);
    when(pluginLoader.resolvePluginDetails(pluginInfo)).thenReturn(
        IntegrationTestUtil.getJiraIntegrationType().getDetails());
    when(pluginManager.loadPlugin(Paths.get(PLUGINS_TEMP_PATH, NEW_PLUGIN_FILE_NAME))).thenReturn(
        NEW_JIRA_PLUGIN_ID);
    // nothing of that id is loaded before the upload (a disabled plugin is not), the new one after
    when(pluginManager.getPlugin(NEW_JIRA_PLUGIN_ID)).thenReturn(null, newPlugin);
    when(newPlugin.getPluginId()).thenReturn(NEW_JIRA_PLUGIN_ID);
    when(pluginLoader.validatePluginExtensionClasses(newPlugin)).thenReturn(true);
    when(pluginManager.unloadPlugin(NEW_JIRA_PLUGIN_ID)).thenReturn(true);
    String pluginFileName = NEW_JIRA_PLUGIN_ID + "-" + NEW_JIRA_PLUGIN_VERSION + ".jar";
    when(pluginLoader.saveToDataStore(any(), any())).thenReturn(pluginFileName);
    when(pluginManager.loadPlugin(Paths.get(PLUGINS_PATH, pluginFileName))).thenReturn(
        NEW_JIRA_PLUGIN_ID);
    when(integrationTypeRepository.save(any(IntegrationType.class))).then(i -> i.getArgument(0));
    Files.createFile(Paths.get(PLUGINS_TEMP_PATH, NEW_PLUGIN_FILE_NAME));

    pluginBox.uploadPlugin(NEW_PLUGIN_FILE_NAME, fileStream);
  }

  private PluginInfo getPluginInfo() {
    return new PluginInfo("old_jira", NEW_JIRA_PLUGIN_VERSION);
  }

  private PluginInfo getPluginInfoWithoutVersion() {
    return new PluginInfo("jira", null);
  }
}
